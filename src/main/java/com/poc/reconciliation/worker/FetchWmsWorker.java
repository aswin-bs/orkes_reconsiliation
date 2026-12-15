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
 * Conductor worker that fetches physical stock counts from the mock WMS system.
 */
public class FetchWmsWorker {

    private static final Logger log = LoggerFactory.getLogger(FetchWmsWorker.class);

    @WorkerTask("fetch_wms_inventory")
    public Map<String, Object> fetchWmsInventory(@InputParam("warehouseId") String warehouseId) {
        if (warehouseId == null || warehouseId.isBlank()) {
            throw new IllegalArgumentException("warehouseId is required");
        }
        List<InventoryItem> items = MockInventoryStore.getWmsInventory(warehouseId);
        log.info("Fetched {} WMS inventory items for warehouse {}", items.size(), warehouseId);

        Map<String, Object> output = new LinkedHashMap<>();
        output.put("source", "WMS");
        output.put("warehouseId", warehouseId);
        output.put("items", items);
        return output;
    }
}

