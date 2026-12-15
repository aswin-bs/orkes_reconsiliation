package com.poc.reconciliation.worker;

import com.netflix.conductor.sdk.workflow.task.InputParam;
import com.netflix.conductor.sdk.workflow.task.WorkerTask;
import com.poc.reconciliation.mock.MockInventoryStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Conductor workers responsible for recording clean reconciliation runs and
 * human-rejected adjustment decisions without mutating stock.
 */
public class AuditLogWorkers {

    private static final Logger log = LoggerFactory.getLogger(AuditLogWorkers.class);

    @WorkerTask("log_reconciliation_success")
    public Map<String, Object> logReconciliationSuccess(
            @InputParam("warehouseId") String warehouseId,
            @InputParam("reconciliationDate") String reconciliationDate) {

        String auditId = MockInventoryStore.recordAudit(
                warehouseId,
                "RECONCILIATION_CLEAN",
                "system",
                "Zero variances detected for reconciliationDate=" + reconciliationDate
        );

        log.info("Clean reconciliation logged for warehouse {} (date={}, auditId={})",
                warehouseId, reconciliationDate, auditId);

        Map<String, Object> output = new LinkedHashMap<>();
        output.put("status", "RECONCILIATION_CLEAN");
        output.put("warehouseId", warehouseId);
        output.put("reconciliationDate", reconciliationDate);
        output.put("auditId", auditId);
        return output;
    }

    @WorkerTask("log_rejection")
    public Map<String, Object> logRejection(
            @InputParam("warehouseId") String warehouseId,
            @InputParam("investigationId") String investigationId,
            @InputParam("reviewer") String reviewer,
            @InputParam("comments") String comments) {

        String effectiveReviewer = (reviewer == null || reviewer.isBlank()) ? "unknown-reviewer" : reviewer;
        String effectiveComments = (comments == null || comments.isBlank()) ? "No comments provided" : comments;

        String auditId = MockInventoryStore.recordAudit(
                warehouseId,
                "ADJUSTMENT_REJECTED",
                effectiveReviewer,
                "Investigation " + investigationId + " rejected: " + effectiveComments
        );

        log.info("Adjustment rejection logged for warehouse {} (investigationId={}, reviewer={}, auditId={})",
                warehouseId, investigationId, effectiveReviewer, auditId);

        Map<String, Object> output = new LinkedHashMap<>();
        output.put("status", "ADJUSTMENT_REJECTED");
        output.put("warehouseId", warehouseId);
        output.put("investigationId", investigationId);
        output.put("reviewer", effectiveReviewer);
        output.put("comments", effectiveComments);
        output.put("auditId", auditId);
        return output;
    }
}

