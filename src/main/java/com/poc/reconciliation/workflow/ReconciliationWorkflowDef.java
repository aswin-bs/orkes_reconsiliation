package com.poc.reconciliation.workflow;

import com.netflix.conductor.common.metadata.tasks.TaskDef;
import com.netflix.conductor.common.metadata.tasks.TaskType;
import com.netflix.conductor.common.metadata.workflow.WorkflowDef;
import com.netflix.conductor.common.metadata.workflow.WorkflowTask;
import io.orkes.conductor.client.http.OrkesMetadataClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds and registers the {@code inventory_reconciliation_workflow} (v1) definition
 * and its backing worker {@link TaskDef} metadata on Orkes Conductor.
 */
public final class ReconciliationWorkflowDef {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationWorkflowDef.class);

    public static final String WORKFLOW_NAME = "inventory_reconciliation_workflow";
    public static final int WORKFLOW_VERSION = 1;
    public static final String OWNER_EMAIL = "ops@company.com";

    // Task names
    public static final String TASK_FETCH_ERP = "fetch_erp_inventory";
    public static final String TASK_FETCH_WMS = "fetch_wms_inventory";
    public static final String TASK_RECONCILE = "reconcile_inventory";
    public static final String TASK_INVESTIGATE = "investigate_discrepancies";
    public static final String TASK_HUMAN_WAIT = "human_approval_wait";
    public static final String TASK_UPDATE_STOCK = "update_stock";
    public static final String TASK_LOG_SUCCESS = "log_reconciliation_success";
    public static final String TASK_LOG_REJECTION = "log_rejection";

    // Task reference names
    public static final String REF_FORK = "fork_inventory_fetch_ref";
    public static final String REF_JOIN = "join_inventory_fetch_ref";
    public static final String REF_FETCH_ERP = "fetch_erp_inventory_ref";
    public static final String REF_FETCH_WMS = "fetch_wms_inventory_ref";
    public static final String REF_RECONCILE = "reconcile_inventory_ref";
    public static final String REF_SWITCH_DISCREPANCY = "has_discrepancies_switch_ref";
    public static final String REF_LOG_SUCCESS = "log_reconciliation_success_ref";
    public static final String REF_INVESTIGATE = "investigate_discrepancies_ref";
    public static final String REF_HUMAN_WAIT = "human_approval_wait_ref";
    public static final String REF_SWITCH_APPROVAL = "approval_decision_switch_ref";
    public static final String REF_UPDATE_STOCK = "update_stock_ref";
    public static final String REF_LOG_REJECTION = "log_rejection_ref";

    private ReconciliationWorkflowDef() {
    }

    /**
     * Constructs the {@link WorkflowDef} matching the architecture blueprint.
     */
    public static WorkflowDef buildWorkflowDef() {
        WorkflowTask fetchErpTask = simpleTask(
                TASK_FETCH_ERP,
                REF_FETCH_ERP,
                Map.of("warehouseId", "${workflow.input.warehouseId}")
        );

        WorkflowTask fetchWmsTask = simpleTask(
                TASK_FETCH_WMS,
                REF_FETCH_WMS,
                Map.of("warehouseId", "${workflow.input.warehouseId}")
        );

        WorkflowTask forkTask = new WorkflowTask();
        forkTask.setName("fork_inventory_fetch");
        forkTask.setTaskReferenceName(REF_FORK);
        forkTask.setWorkflowTaskType(TaskType.FORK_JOIN);
        forkTask.setForkTasks(List.of(List.of(fetchErpTask), List.of(fetchWmsTask)));

        WorkflowTask joinTask = new WorkflowTask();
        joinTask.setName("join_inventory_fetch");
        joinTask.setTaskReferenceName(REF_JOIN);
        joinTask.setWorkflowTaskType(TaskType.JOIN);
        joinTask.setJoinOn(List.of(REF_FETCH_ERP, REF_FETCH_WMS));

        WorkflowTask reconcileTask = simpleTask(
                TASK_RECONCILE,
                REF_RECONCILE,
                orderedMap(
                        "erpItems", "${" + REF_FETCH_ERP + ".output.items}",
                        "wmsItems", "${" + REF_FETCH_WMS + ".output.items}"
                )
        );

        WorkflowTask logSuccessTask = simpleTask(
                TASK_LOG_SUCCESS,
                REF_LOG_SUCCESS,
                orderedMap(
                        "warehouseId", "${workflow.input.warehouseId}",
                        "reconciliationDate", "${workflow.input.reconciliationDate}"
                )
        );

        WorkflowTask investigateTask = simpleTask(
                TASK_INVESTIGATE,
                REF_INVESTIGATE,
                orderedMap(
                        "warehouseId", "${workflow.input.warehouseId}",
                        "discrepancies", "${" + REF_RECONCILE + ".output.discrepancies}"
                )
        );

        // Infinite WAIT task: no duration, no until, timeoutSeconds=0, responseTimeoutSeconds=0
        WorkflowTask humanApprovalWait = buildInfiniteWaitTask();

        WorkflowTask updateStockTask = simpleTask(
                TASK_UPDATE_STOCK,
                REF_UPDATE_STOCK,
                orderedMap(
                        "warehouseId", "${workflow.input.warehouseId}",
                        "findings", "${" + REF_INVESTIGATE + ".output.findings}",
                        "reviewer", "${" + REF_HUMAN_WAIT + ".output.reviewer}"
                )
        );

        WorkflowTask logRejectionTask = simpleTask(
                TASK_LOG_REJECTION,
                REF_LOG_REJECTION,
                orderedMap(
                        "warehouseId", "${workflow.input.warehouseId}",
                        "investigationId", "${" + REF_INVESTIGATE + ".output.investigationId}",
                        "reviewer", "${" + REF_HUMAN_WAIT + ".output.reviewer}",
                        "comments", "${" + REF_HUMAN_WAIT + ".output.comments}"
                )
        );

        WorkflowTask approvalSwitch = valueParamSwitch(
                "check_approval_decision",
                REF_SWITCH_APPROVAL,
                "${" + REF_HUMAN_WAIT + ".output.decision}",
                orderedMap(
                        "APPROVED", List.of(updateStockTask),
                        "REJECTED", List.of(logRejectionTask)
                )
        );

        WorkflowTask discrepancySwitch = valueParamSwitch(
                "check_discrepancies",
                REF_SWITCH_DISCREPANCY,
                "${" + REF_RECONCILE + ".output.hasDiscrepancies}",
                orderedMap(
                        "false", List.of(logSuccessTask),
                        "true", List.of(investigateTask, humanApprovalWait, approvalSwitch)
                )
        );

        WorkflowDef workflowDef = new WorkflowDef();
        workflowDef.setName(WORKFLOW_NAME);
        workflowDef.setVersion(WORKFLOW_VERSION);
        workflowDef.setDescription(
                "Automated ERP vs. WMS Inventory Reconciliation with Investigation Layer and Infinite HITL Approval Wait");
        workflowDef.setSchemaVersion(2);
        workflowDef.setOwnerEmail(OWNER_EMAIL);
        workflowDef.setRestartable(true);
        workflowDef.setTimeoutSeconds(0);
        workflowDef.setInputParameters(List.of("warehouseId", "reconciliationDate"));
        workflowDef.setTasks(List.of(forkTask, joinTask, reconcileTask, discrepancySwitch));
        workflowDef.setOutputParameters(orderedMap(
                "warehouseId", "${workflow.input.warehouseId}",
                "reconciliationDate", "${workflow.input.reconciliationDate}",
                "hasDiscrepancies", "${" + REF_RECONCILE + ".output.hasDiscrepancies}",
                "discrepancyCount", "${" + REF_RECONCILE + ".output.discrepancyCount}",
                "investigationId", "${" + REF_INVESTIGATE + ".output.investigationId}",
                "decision", "${" + REF_HUMAN_WAIT + ".output.decision}",
                "reviewer", "${" + REF_HUMAN_WAIT + ".output.reviewer}",
                "stockUpdateStatus", "${" + REF_UPDATE_STOCK + ".output.status}",
                "auditId", "${" + REF_UPDATE_STOCK + ".output.auditId}",
                "cleanAuditId", "${" + REF_LOG_SUCCESS + ".output.auditId}",
                "rejectionAuditId", "${" + REF_LOG_REJECTION + ".output.auditId}"
        ));
        return workflowDef;
    }

    /**
     * Builds the {@link TaskDef} entries for all SIMPLE workers referenced by the workflow.
     */
    public static List<TaskDef> buildTaskDefs() {
        return List.of(
                workerTaskDef(TASK_FETCH_ERP, "Fetch ERP inventory snapshot for warehouse"),
                workerTaskDef(TASK_FETCH_WMS, "Fetch WMS physical inventory snapshot for warehouse"),
                workerTaskDef(TASK_RECONCILE, "Reconcile ERP and WMS SKU quantities"),
                workerTaskDef(TASK_INVESTIGATE, "Investigate root causes for discrepant SKUs"),
                workerTaskDef(TASK_UPDATE_STOCK, "Apply human-approved ERP stock adjustments"),
                workerTaskDef(TASK_LOG_SUCCESS, "Log clean inventory reconciliation run"),
                workerTaskDef(TASK_LOG_REJECTION, "Log rejected adjustment decision without mutating stock")
        );
    }

    /**
     * Registers all worker {@link TaskDef} definitions and the {@link WorkflowDef}
     * against Orkes Conductor ({@code overwrite = true}).
     */
    public static WorkflowDef register(OrkesMetadataClient metadataClient) {
        List<TaskDef> taskDefs = buildTaskDefs();
        metadataClient.registerTaskDefs(taskDefs);
        log.info("Registered {} worker TaskDefs", taskDefs.size());

        WorkflowDef workflowDef = buildWorkflowDef();
        metadataClient.registerWorkflowDef(workflowDef, true);
        log.info("Registered workflow '{}' (version {}, overwrite=true)",
                workflowDef.getName(), workflowDef.getVersion());
        return workflowDef;
    }

    private static WorkflowTask buildInfiniteWaitTask() {
        WorkflowTask waitTask = new WorkflowTask();
        waitTask.setName(TASK_HUMAN_WAIT);
        waitTask.setTaskReferenceName(REF_HUMAN_WAIT);
        waitTask.setWorkflowTaskType(TaskType.WAIT);
        waitTask.setDescription("Infinite HITL approval wait; resumes when signaled with decision APPROVED or REJECTED");
        // Intentionally omit 'duration' and 'until' to guarantee infinite wait
        waitTask.setInputParameters(orderedMap(
                "warehouseId", "${workflow.input.warehouseId}",
                "investigationId", "${" + REF_INVESTIGATE + ".output.investigationId}",
                "findings", "${" + REF_INVESTIGATE + ".output.findings}"
        ));

        TaskDef waitDef = new TaskDef(TASK_HUMAN_WAIT);
        waitDef.setOwnerEmail(OWNER_EMAIL);
        waitDef.setTimeoutSeconds(0);
        waitDef.setResponseTimeoutSeconds(0);
        waitTask.setTaskDefinition(waitDef);
        return waitTask;
    }

    private static WorkflowTask simpleTask(String name, String refName, Map<String, Object> inputs) {
        WorkflowTask task = new WorkflowTask();
        task.setName(name);
        task.setTaskReferenceName(refName);
        task.setWorkflowTaskType(TaskType.SIMPLE);
        task.setInputParameters(new LinkedHashMap<>(inputs));
        return task;
    }

    private static WorkflowTask valueParamSwitch(
            String name,
            String refName,
            String valueExpression,
            Map<String, List<WorkflowTask>> decisionCases) {
        WorkflowTask sw = new WorkflowTask();
        sw.setName(name);
        sw.setTaskReferenceName(refName);
        sw.setWorkflowTaskType(TaskType.SWITCH);
        sw.setEvaluatorType("value-param");
        sw.setExpression("switchCaseValue");
        sw.setInputParameters(orderedMap("switchCaseValue", valueExpression));
        sw.setDecisionCases(new LinkedHashMap<>(decisionCases));
        return sw;
    }

    private static TaskDef workerTaskDef(String name, String description) {
        TaskDef def = new TaskDef(name, description);
        def.setOwnerEmail(OWNER_EMAIL);
        def.setRetryCount(3);
        def.setRetryDelaySeconds(5);
        def.setTimeoutSeconds(120);
        def.setResponseTimeoutSeconds(60);
        return def;
    }

    @SuppressWarnings("unchecked")
    private static <V> Map<String, V> orderedMap(Object... keyValues) {
        Map<String, V> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put((String) keyValues[i], (V) keyValues[i + 1]);
        }
        return map;
    }
}

