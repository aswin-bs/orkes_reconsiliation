package com.poc.reconciliation;

import com.poc.reconciliation.mock.MockInventoryStore;
import com.poc.reconciliation.model.Discrepancy;
import com.poc.reconciliation.model.InventoryItem;
import com.poc.reconciliation.model.InvestigationFinding;
import com.poc.reconciliation.worker.AuditLogWorkers;
import com.poc.reconciliation.worker.FetchErpWorker;
import com.poc.reconciliation.worker.FetchWmsWorker;
import com.poc.reconciliation.worker.InvestigateWorker;
import com.poc.reconciliation.worker.ReconcileWorker;
import com.poc.reconciliation.worker.UpdateStockWorker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReconciliationWorkersTest {

    private final FetchErpWorker fetchErp = new FetchErpWorker();
    private final FetchWmsWorker fetchWms = new FetchWmsWorker();
    private final ReconcileWorker reconcile = new ReconcileWorker();
    private final InvestigateWorker investigate = new InvestigateWorker();
    private final UpdateStockWorker updateStock = new UpdateStockWorker();
    private final AuditLogWorkers auditWorkers = new AuditLogWorkers();

    @BeforeEach
    void setUp() {
        MockInventoryStore.reset();
    }

    @Test
    @SuppressWarnings("unchecked")
    void cleanWarehouseProducesZeroDiscrepanciesAndLogsCleanAudit() {
        Map<String, Object> erpOut = fetchErp.fetchErpInventory("WH-CLEAN");
        Map<String, Object> wmsOut = fetchWms.fetchWmsInventory("WH-CLEAN");

        Map<String, Object> recOut = reconcile.reconcileInventory(
                (List<InventoryItem>) erpOut.get("items"),
                (List<InventoryItem>) wmsOut.get("items")
        );

        assertFalse((Boolean) recOut.get("hasDiscrepancies"));
        assertEquals(0, recOut.get("discrepancyCount"));
        assertTrue(((List<?>) recOut.get("discrepancies")).isEmpty());

        Map<String, Object> cleanOut = auditWorkers.logReconciliationSuccess("WH-CLEAN", "2026-12-15");
        assertEquals("RECONCILIATION_CLEAN", cleanOut.get("status"));
        assertNotNull(cleanOut.get("auditId"));
        assertEquals(1, MockInventoryStore.getAuditLog().size());
    }

    @Test
    @SuppressWarnings("unchecked")
    void issueWarehouseDetectsDiscrepanciesInvestigatesAndAppliesApprovedUpdate() {
        Map<String, Object> erpOut = fetchErp.fetchErpInventory("WH-ISSUE");
        Map<String, Object> wmsOut = fetchWms.fetchWmsInventory("WH-ISSUE");

        Map<String, Object> recOut = reconcile.reconcileInventory(
                (List<InventoryItem>) erpOut.get("items"),
                (List<InventoryItem>) wmsOut.get("items")
        );

        assertTrue((Boolean) recOut.get("hasDiscrepancies"));
        assertEquals(2, recOut.get("discrepancyCount"));
        List<Discrepancy> discrepancies = (List<Discrepancy>) recOut.get("discrepancies");
        assertEquals("SKU-100", discrepancies.get(0).getSku());
        assertEquals(-5, discrepancies.get(0).getVariance());
        assertEquals("SKU-300", discrepancies.get(1).getSku());
        assertEquals(5, discrepancies.get(1).getVariance());

        Map<String, Object> invOut = investigate.investigateDiscrepancies("WH-ISSUE", discrepancies);
        assertEquals("INV-2026-001", invOut.get("investigationId"));
        List<InvestigationFinding> findings = (List<InvestigationFinding>) invOut.get("findings");
        assertEquals(2, findings.size());
        assertEquals(95, findings.get(0).getProposedErpQty());
        assertEquals(25, findings.get(1).getProposedErpQty());

        Map<String, Object> updateOut = updateStock.updateStock("WH-ISSUE", findings, "ops.lead@company.com");
        assertEquals("STOCK_UPDATED", updateOut.get("status"));
        assertEquals(List.of("SKU-100", "SKU-300"), updateOut.get("updatedSkus"));
        assertEquals("AUD-2026-001", updateOut.get("auditId"));

        // Verify ERP inventory now matches WMS
        List<InventoryItem> updatedErp = MockInventoryStore.getErpInventory("WH-ISSUE");
        List<InventoryItem> currentWms = MockInventoryStore.getWmsInventory("WH-ISSUE");
        assertEquals(currentWms, updatedErp);
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejectionLogsAuditWithoutMutatingErpInventory() {
        List<InventoryItem> initialErp = MockInventoryStore.getErpInventory("WH-ISSUE");
        Map<String, Object> recOut = reconcile.reconcileInventory(
                initialErp,
                MockInventoryStore.getWmsInventory("WH-ISSUE")
        );
        Map<String, Object> invOut = investigate.investigateDiscrepancies(
                "WH-ISSUE", (List<Discrepancy>) recOut.get("discrepancies"));

        Map<String, Object> rejectOut = auditWorkers.logRejection(
                "WH-ISSUE",
                (String) invOut.get("investigationId"),
                "ops.lead@company.com",
                "Recount required"
        );

        assertEquals("ADJUSTMENT_REJECTED", rejectOut.get("status"));
        assertEquals("AUD-2026-001", rejectOut.get("auditId"));
        assertEquals(initialErp, MockInventoryStore.getErpInventory("WH-ISSUE"));
    }

    @Test
    void unknownWarehouseThrowsIllegalArgumentException() {
        assertThrows(IllegalArgumentException.class, () -> fetchErp.fetchErpInventory("WH-UNKNOWN"));
    }
}

