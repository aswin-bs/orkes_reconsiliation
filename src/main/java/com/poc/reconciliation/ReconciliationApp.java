package com.poc.reconciliation;

import com.netflix.conductor.common.metadata.tasks.Task;
import com.netflix.conductor.common.metadata.tasks.TaskResult;
import com.netflix.conductor.common.metadata.workflow.StartWorkflowRequest;
import com.netflix.conductor.common.run.Workflow;
import com.netflix.conductor.sdk.workflow.executor.task.AnnotatedWorkerExecutor;
import com.poc.reconciliation.config.ConductorConfig;
import com.poc.reconciliation.mock.MockInventoryStore;
import com.poc.reconciliation.worker.AuditLogWorkers;
import com.poc.reconciliation.worker.FetchErpWorker;
import com.poc.reconciliation.worker.FetchWmsWorker;
import com.poc.reconciliation.worker.InvestigateWorker;
import com.poc.reconciliation.worker.ReconcileWorker;
import com.poc.reconciliation.worker.UpdateStockWorker;
import com.poc.reconciliation.workflow.ReconciliationWorkflowDef;
import io.orkes.conductor.client.ApiClient;
import io.orkes.conductor.client.OrkesClients;
import io.orkes.conductor.client.http.OrkesMetadataClient;
import io.orkes.conductor.client.http.OrkesTaskClient;
import io.orkes.conductor.client.http.OrkesWorkflowClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

/**
 * Main entry point for the Inventory Reconciliation POC.
 *
 * <p>Usage:
 * <ul>
 *   <li>Default (worker daemon): registers workflow &amp; task defs, starts @WorkerTask pollers.</li>
 *   <li>{@code --trigger=WH-ISSUE [--date=2026-12-15]}: registers, starts workers, triggers one workflow.</li>
 *   <li>{@code --verify-e2e}: runs WH-CLEAN, WH-ISSUE (approve), and WH-ISSUE (reject) end-to-end against Orkes and exits.</li>
 * </ul>
 */
public class ReconciliationApp {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationApp.class);

    public static void main(String[] args) throws Exception {
        String triggerWarehouse = null;
        String reconciliationDate = LocalDate.now().toString();
        boolean verifyE2e = false;

        for (String arg : args) {
            if (arg.startsWith("--trigger=")) {
                triggerWarehouse = arg.substring("--trigger=".length()).trim();
            } else if (arg.startsWith("--date=")) {
                reconciliationDate = arg.substring("--date=".length()).trim();
            } else if ("--verify-e2e".equals(arg)) {
                verifyE2e = true;
            }
        }

        ConductorConfig config = ConductorConfig.fromEnvironment();
        ApiClient apiClient = config.createApiClient();
        OrkesClients clients = new OrkesClients(apiClient);
        OrkesMetadataClient metadataClient = clients.getMetadataClient();
        OrkesWorkflowClient workflowClient = clients.getWorkflowClient();
        OrkesTaskClient taskClient = clients.getTaskClient();

        ReconciliationWorkflowDef.register(metadataClient);

        AnnotatedWorkerExecutor workerExecutor = new AnnotatedWorkerExecutor(taskClient);
        workerExecutor.initWorkersFromInstances(List.of(
                new FetchErpWorker(),
                new FetchWmsWorker(),
                new ReconcileWorker(),
                new InvestigateWorker(),
                new UpdateStockWorker(),
                new AuditLogWorkers()
        ));
        log.info("Started AnnotatedWorkerExecutor polling for all 7 reconciliation workers");

        if (verifyE2e) {
            try {
                runEndToEndVerification(workflowClient, taskClient, reconciliationDate);
            } finally {
                workerExecutor.shutdown();
                workflowClient.close();
                apiClient.shutdown();
            }
            return;
        }

        CountDownLatch shutdownLatch = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            log.info("Shutting down reconciliation workers...");
            workerExecutor.shutdown();
            workflowClient.close();
            apiClient.shutdown();
            shutdownLatch.countDown();
        }, "reconciliation-shutdown"));

        if (triggerWarehouse != null && !triggerWarehouse.isBlank()) {
            String workflowId = startWorkflow(workflowClient, triggerWarehouse, reconciliationDate);
            log.info("Triggered workflow {} for warehouseId={}, reconciliationDate={}",
                    workflowId, triggerWarehouse, reconciliationDate);
        } else {
            log.info("Workers ready. Trigger '{}' with warehouseId 'WH-CLEAN' or 'WH-ISSUE' via Orkes UI, CLI, or --trigger=<warehouseId>.",
                    ReconciliationWorkflowDef.WORKFLOW_NAME);
        }

        shutdownLatch.await();
    }

    static String startWorkflow(OrkesWorkflowClient workflowClient, String warehouseId, String reconciliationDate) {
        StartWorkflowRequest request = new StartWorkflowRequest();
        request.setName(ReconciliationWorkflowDef.WORKFLOW_NAME);
        request.setVersion(ReconciliationWorkflowDef.WORKFLOW_VERSION);
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("warehouseId", warehouseId);
        input.put("reconciliationDate", reconciliationDate);
        request.setInput(input);
        return workflowClient.startWorkflow(request);
    }

    private static void runEndToEndVerification(
            OrkesWorkflowClient workflowClient,
            OrkesTaskClient taskClient,
            String reconciliationDate) throws InterruptedException {

        MockInventoryStore.reset();
        log.info("=== Scenario 1: WH-CLEAN (Happy Path) ===");
        String cleanWfId = startWorkflow(workflowClient, "WH-CLEAN", reconciliationDate);
        Workflow cleanWf = awaitStatus(workflowClient, cleanWfId, Workflow.WorkflowStatus.COMPLETED, Duration.ofSeconds(45));
        log.info("WH-CLEAN workflow {} reached {} with output: {}", cleanWfId, cleanWf.getStatus(), cleanWf.getOutput());
        assertTaskExecuted(cleanWf, ReconciliationWorkflowDef.REF_LOG_SUCCESS);

        MockInventoryStore.reset();
        log.info("=== Scenario 2: WH-ISSUE (Investigation + Infinite WAIT + APPROVED) ===");
        String issueWfId = startWorkflow(workflowClient, "WH-ISSUE", reconciliationDate);
        Workflow pausedWf = awaitTaskStatus(
                workflowClient,
                issueWfId,
                ReconciliationWorkflowDef.REF_HUMAN_WAIT,
                Task.Status.IN_PROGRESS,
                Duration.ofSeconds(45)
        );
        Task waitTask = findTaskByRef(pausedWf, ReconciliationWorkflowDef.REF_HUMAN_WAIT);
        if (pausedWf.getStatus() != Workflow.WorkflowStatus.RUNNING) {
            throw new IllegalStateException("Expected RUNNING while paused at WAIT, got " + pausedWf.getStatus());
        }
        log.info("WH-ISSUE workflow {} durably paused at '{}' (taskStatus={}, workflowStatus={})",
                issueWfId, waitTask.getReferenceTaskName(), waitTask.getStatus(), pausedWf.getStatus());

        Map<String, Object> approvalSignal = new LinkedHashMap<>();
        approvalSignal.put("decision", "APPROVED");
        approvalSignal.put("reviewer", "ops.lead@company.com");
        approvalSignal.put("comments", "Verified physical count, proceed with ERP stock update.");
        taskClient.updateTask(issueWfId, ReconciliationWorkflowDef.REF_HUMAN_WAIT, TaskResult.Status.COMPLETED, approvalSignal);
        log.info("Signaled {} with APPROVED", ReconciliationWorkflowDef.REF_HUMAN_WAIT);

        Workflow approvedWf = awaitStatus(workflowClient, issueWfId, Workflow.WorkflowStatus.COMPLETED, Duration.ofSeconds(45));
        log.info("WH-ISSUE (APPROVED) workflow {} reached {} with output: {}",
                issueWfId, approvedWf.getStatus(), approvedWf.getOutput());
        assertTaskExecuted(approvedWf, ReconciliationWorkflowDef.REF_UPDATE_STOCK);

        MockInventoryStore.reset();
        log.info("=== Scenario 3: WH-ISSUE (Investigation + Infinite WAIT + REJECTED) ===");
        String rejectWfId = startWorkflow(workflowClient, "WH-ISSUE", reconciliationDate);
        awaitTaskStatus(
                workflowClient,
                rejectWfId,
                ReconciliationWorkflowDef.REF_HUMAN_WAIT,
                Task.Status.IN_PROGRESS,
                Duration.ofSeconds(45)
        );

        Map<String, Object> rejectSignal = new LinkedHashMap<>();
        rejectSignal.put("decision", "REJECTED");
        rejectSignal.put("reviewer", "ops.lead@company.com");
        rejectSignal.put("comments", "Recount required before adjusting stock.");
        taskClient.updateTask(rejectWfId, ReconciliationWorkflowDef.REF_HUMAN_WAIT, TaskResult.Status.COMPLETED, rejectSignal);
        log.info("Signaled {} with REJECTED", ReconciliationWorkflowDef.REF_HUMAN_WAIT);

        Workflow rejectedWf = awaitStatus(workflowClient, rejectWfId, Workflow.WorkflowStatus.COMPLETED, Duration.ofSeconds(45));
        log.info("WH-ISSUE (REJECTED) workflow {} reached {} with output: {}",
                rejectWfId, rejectedWf.getStatus(), rejectedWf.getOutput());
        assertTaskExecuted(rejectedWf, ReconciliationWorkflowDef.REF_LOG_REJECTION);

        MockInventoryStore.reset();
        log.info("=== All E2E verification scenarios PASSED ===");
    }

    private static Workflow awaitStatus(
            OrkesWorkflowClient workflowClient,
            String workflowId,
            Workflow.WorkflowStatus expectedStatus,
            Duration timeout) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        Workflow latest = null;
        while (System.currentTimeMillis() < deadline) {
            latest = workflowClient.getWorkflow(workflowId, true);
            if (latest.getStatus() == expectedStatus) {
                return latest;
            }
            if (latest.getStatus().isTerminal() && latest.getStatus() != expectedStatus) {
                throw new IllegalStateException(
                        "Workflow " + workflowId + " terminated unexpectedly with status "
                                + latest.getStatus() + ": " + latest.getReasonForIncompletion());
            }
            Thread.sleep(500);
        }
        throw new IllegalStateException("Timed out waiting for workflow " + workflowId
                + " to reach " + expectedStatus + "; last status=" + (latest == null ? "null" : latest.getStatus()));
    }

    private static Workflow awaitTaskStatus(
            OrkesWorkflowClient workflowClient,
            String workflowId,
            String taskRefName,
            Task.Status expectedStatus,
            Duration timeout) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        while (System.currentTimeMillis() < deadline) {
            Workflow wf = workflowClient.getWorkflow(workflowId, true);
            Task task = findTaskByRef(wf, taskRefName);
            if (task != null && task.getStatus() == expectedStatus) {
                return wf;
            }
            if (wf.getStatus().isTerminal()) {
                throw new IllegalStateException(
                        "Workflow " + workflowId + " terminated before task " + taskRefName
                                + " reached " + expectedStatus + " (status=" + wf.getStatus() + ")");
            }
            Thread.sleep(500);
        }
        throw new IllegalStateException(
                "Timed out waiting for task " + taskRefName + " in workflow " + workflowId + " to reach " + expectedStatus);
    }

    private static Task findTaskByRef(Workflow workflow, String taskRefName) {
        if (workflow == null || workflow.getTasks() == null) {
            return null;
        }
        for (Task task : workflow.getTasks()) {
            if (taskRefName.equals(task.getReferenceTaskName())) {
                return task;
            }
        }
        return null;
    }

    private static void assertTaskExecuted(Workflow workflow, String taskRefName) {
        Task task = findTaskByRef(workflow, taskRefName);
        if (task == null || task.getStatus() != Task.Status.COMPLETED) {
            throw new IllegalStateException(
                    "Expected task '" + taskRefName + "' to be COMPLETED in workflow " + workflow.getWorkflowId()
                            + ", found: " + (task == null ? "missing" : task.getStatus()));
        }
    }
}

