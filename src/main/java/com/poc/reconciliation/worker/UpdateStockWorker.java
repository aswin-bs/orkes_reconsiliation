package com.poc.reconciliation.worker;

import com.netflix.conductor.sdk.workflow.task.InputParam;
import com.netflix.conductor.sdk.workflow.task.WorkerTask;
import com.poc.reconciliation.mock.MockInventoryStore;
import com.poc.reconciliation.model.InvestigationFinding;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Conductor worker that applies human-approved stock adjustments to the mock ERP datastore
 * and writes an immutable audit entry.
 */
public class UpdateStockWorker {

    private static final Logger log = LoggerFactory.getLogger(UpdateStockWorker.class);

    @WorkerTask("update_stock")
    public Map<String, Object> updateStock(
            @InputParam("warehouseId") String warehouseId,
            @InputParam("findings") List<InvestigationFinding> findings,
            @InputParam("reviewer") String reviewer) {

        if (warehouseId == null || warehouseId.isBlank()) {
            throw new IllegalArgumentException("warehouseId is required");
        }
        String effectiveReviewer = (reviewer == null || reviewer.isBlank()) ? "unknown-reviewer" : reviewer;

        List<String> updatedSkus = new ArrayList<>();
        if (findings != null) {
            for (InvestigationFinding finding : findings) {
                if (finding == null || finding.getSku() == null) {
                    continue;
                }
                MockInventoryStore.updateErpQuantity(warehouseId, finding.getSku(), finding.getProposedErpQty());
                updatedSkus.add(finding.getSku());
            }
        }

        String auditId = MockInventoryStore.recordAudit(
                warehouseId,
                "STOCK_UPDATED",
                effectiveReviewer,
                "Applied approved ERP adjustments for SKUs " + updatedSkus
        );

        log.info("Stock updated for warehouse {} by {}: SKUs={}, auditId={}",
                warehouseId, effectiveReviewer, updatedSkus, auditId);

        Map<String, Object> output = new LinkedHashMap<>();
        output.put("status", "STOCK_UPDATED");
        output.put("updatedSkus", updatedSkus);
        output.put("auditId", auditId);
        return output;
    }
}

