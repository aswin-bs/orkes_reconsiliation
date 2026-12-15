package com.poc.reconciliation.worker;

import com.netflix.conductor.sdk.workflow.task.InputParam;
import com.netflix.conductor.sdk.workflow.task.WorkerTask;
import com.poc.reconciliation.model.Discrepancy;
import com.poc.reconciliation.model.InventoryItem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Conductor worker that compares ERP and WMS inventory snapshots SKU-by-SKU
 * and identifies any non-zero variances ({@code wmsQty - erpQty}).
 */
public class ReconcileWorker {

    private static final Logger log = LoggerFactory.getLogger(ReconcileWorker.class);

    @WorkerTask("reconcile_inventory")
    public Map<String, Object> reconcileInventory(
            @InputParam("erpItems") List<InventoryItem> erpItems,
            @InputParam("wmsItems") List<InventoryItem> wmsItems) {

        Map<String, Integer> erpMap = toQuantityMap(erpItems);
        Map<String, Integer> wmsMap = toQuantityMap(wmsItems);

        Set<String> allSkus = new LinkedHashSet<>();
        allSkus.addAll(erpMap.keySet());
        allSkus.addAll(wmsMap.keySet());

        List<Discrepancy> discrepancies = new ArrayList<>();
        for (String sku : allSkus) {
            int erpQty = erpMap.getOrDefault(sku, 0);
            int wmsQty = wmsMap.getOrDefault(sku, 0);
            int variance = wmsQty - erpQty;
            if (variance != 0) {
                discrepancies.add(new Discrepancy(sku, erpQty, wmsQty, variance));
            }
        }

        boolean hasDiscrepancies = !discrepancies.isEmpty();
        log.info("Reconciliation complete: checked {} SKUs, found {} discrepancies",
                allSkus.size(), discrepancies.size());

        Map<String, Object> output = new LinkedHashMap<>();
        output.put("hasDiscrepancies", hasDiscrepancies);
        output.put("discrepancyCount", discrepancies.size());
        output.put("discrepancies", discrepancies);
        return output;
    }

    private static Map<String, Integer> toQuantityMap(List<InventoryItem> items) {
        Map<String, Integer> map = new LinkedHashMap<>();
        if (items == null) {
            return map;
        }
        for (InventoryItem item : items) {
            if (item != null && item.getSku() != null) {
                map.merge(item.getSku(), item.getQuantity(), Integer::sum);
            }
        }
        return map;
    }
}

