package com.poc.reconciliation.worker;

import com.netflix.conductor.sdk.workflow.task.InputParam;
import com.netflix.conductor.sdk.workflow.task.WorkerTask;
import com.poc.reconciliation.mock.MockInventoryStore;
import com.poc.reconciliation.model.InventoryItem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Conductor worker that fetches the current inventory snapshot from the mock ERP system.
 */
public class FetchErpWorker {

    private static final Logger log = LoggerFactory.getLogger(FetchErpWorker.class);

    @WorkerTask("fetch_erp_inventory")
    public Map<String, Object> fetchErpInventory(@InputParam("warehouseId") String warehouseId) {
        if (warehouseId == null || warehouseId.isBlank()) {
            throw new IllegalArgumentException("warehouseId is required");
        }
        List<InventoryItem> items = MockInventoryStore.getErpInventory(warehouseId);
        log.info("Fetched {} ERP inventory items for warehouse {}", items.size(), warehouseId);

        Map<String, Object> output = new LinkedHashMap<>();
        output.put("source", "ERP");
        output.put("warehouseId", warehouseId);
        output.put("items", items);
        return output;
    }
}

