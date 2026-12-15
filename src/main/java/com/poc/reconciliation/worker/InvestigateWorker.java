package com.poc.reconciliation.worker;

import com.netflix.conductor.sdk.workflow.task.InputParam;
import com.netflix.conductor.sdk.workflow.task.WorkerTask;
import com.poc.reconciliation.mock.MockInventoryStore;
import com.poc.reconciliation.model.Discrepancy;
import com.poc.reconciliation.model.InvestigationFinding;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Conductor worker representing the automated investigation layer that queries
 * operational logs for discrepant SKUs and proposes corrective ERP adjustments.
 */
public class InvestigateWorker {

    private static final Logger log = LoggerFactory.getLogger(InvestigateWorker.class);

    @WorkerTask("investigate_discrepancies")
    public Map<String, Object> investigateDiscrepancies(
            @InputParam("warehouseId") String warehouseId,
            @InputParam("discrepancies") List<Discrepancy> discrepancies) {

        String investigationId = MockInventoryStore.nextInvestigationId();
        List<InvestigationFinding> findings = new ArrayList<>();

        if (discrepancies != null) {
            for (Discrepancy discrepancy : discrepancies) {
                if (discrepancy == null) {
                    continue;
                }
                String cause = MockInventoryStore.lookupOperationalCause(
                        warehouseId, discrepancy.getSku(), discrepancy.getVariance());
                findings.add(new InvestigationFinding(
                        discrepancy.getSku(),
                        discrepancy.getVariance(),
                        cause,
                        "ADJUST_ERP_TO_WMS",
                        discrepancy.getWmsQty()
                ));
            }
        }

        String summary = findings.size()
                + (findings.size() == 1 ? " SKU discrepancy" : " SKU discrepancies")
                + " investigated. Ready for human approval.";

        log.info("Completed investigation {} for warehouse {}: {}", investigationId, warehouseId, summary);

        Map<String, Object> output = new LinkedHashMap<>();
        output.put("investigationId", investigationId);
        output.put("findings", findings);
        output.put("summary", summary);
        return output;
    }
}

