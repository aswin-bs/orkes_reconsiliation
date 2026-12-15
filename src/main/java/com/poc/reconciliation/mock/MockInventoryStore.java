package com.poc.reconciliation.mock;

import com.poc.reconciliation.model.InventoryItem;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * In-memory mock datastore simulating ERP inventory, WMS physical stock counts,
 * operational movement/damage logs, and an immutable audit trail.
 */
public final class MockInventoryStore {

    private static final Map<String, Map<String, Integer>> ERP_STOCK = new ConcurrentHashMap<>();
    private static final Map<String, Map<String, Integer>> WMS_STOCK = new ConcurrentHashMap<>();
    private static final Map<String, Map<String, String>> OPERATIONAL_LOGS = new ConcurrentHashMap<>();
    private static final List<AuditEntry> AUDIT_LOG = new CopyOnWriteArrayList<>();
    private static final AtomicInteger AUDIT_SEQ = new AtomicInteger(1);
    private static final AtomicInteger INVESTIGATION_SEQ = new AtomicInteger(1);

    static {
        seedDefaults();
    }

    private MockInventoryStore() {
    }

    /**
     * Resets all mock warehouse datasets and audit counters to deterministic initial values.
     */
    public static synchronized void reset() {
        ERP_STOCK.clear();
        WMS_STOCK.clear();
        OPERATIONAL_LOGS.clear();
        AUDIT_LOG.clear();
        AUDIT_SEQ.set(1);
        INVESTIGATION_SEQ.set(1);
        seedDefaults();
    }

    private static void seedDefaults() {
        // Scenario 1: WH-CLEAN (Happy path - ERP and WMS match for all SKUs)
        ERP_STOCK.put("WH-CLEAN", orderedMap(
                "SKU-100", 100,
                "SKU-200", 50,
                "SKU-300", 20
        ));
        WMS_STOCK.put("WH-CLEAN", orderedMap(
                "SKU-100", 100,
                "SKU-200", 50,
                "SKU-300", 20
        ));

        // Scenario 2: WH-ISSUE (Discrepancies on SKU-100 and SKU-300)
        ERP_STOCK.put("WH-ISSUE", orderedMap(
                "SKU-100", 100,
                "SKU-200", 50,
                "SKU-300", 20
        ));
        WMS_STOCK.put("WH-ISSUE", orderedMap(
                "SKU-100", 95,
                "SKU-200", 50,
                "SKU-300", 25
        ));
        OPERATIONAL_LOGS.put("WH-ISSUE", orderedMap(
                "SKU-100", "3 units marked DAMAGED in Bin B4; 2 units unposted outbound shipment",
                "SKU-300", "5 units received in dock receipt GR-4082 awaiting ERP posting"
        ));

        // Additional sample warehouse matching blueprint section 4 payloads
        ERP_STOCK.put("WH-001", orderedMap(
                "SKU-100", 100,
                "SKU-200", 50
        ));
        WMS_STOCK.put("WH-001", orderedMap(
                "SKU-100", 95,
                "SKU-200", 50
        ));
        OPERATIONAL_LOGS.put("WH-001", orderedMap(
                "SKU-100", "3 units marked DAMAGED in Bin B4; 2 units unposted outbound shipment"
        ));
    }

    private static <V> Map<String, V> orderedMap(Object... keyValues) {
        Map<String, V> map = Collections.synchronizedMap(new LinkedHashMap<>());
        for (int i = 0; i < keyValues.length; i += 2) {
            @SuppressWarnings("unchecked")
            V value = (V) keyValues[i + 1];
            map.put((String) keyValues[i], value);
        }
        return map;
    }

    /**
     * Returns current ERP inventory snapshot for the given warehouse.
     */
    public static List<InventoryItem> getErpInventory(String warehouseId) {
        return snapshotFor(ERP_STOCK, "ERP", warehouseId);
    }

    /**
     * Returns current WMS physical stock snapshot for the given warehouse.
     */
    public static List<InventoryItem> getWmsInventory(String warehouseId) {
        return snapshotFor(WMS_STOCK, "WMS", warehouseId);
    }

    private static List<InventoryItem> snapshotFor(
            Map<String, Map<String, Integer>> store,
            String systemName,
            String warehouseId) {
        Map<String, Integer> skuMap = store.get(warehouseId);
        if (skuMap == null) {
            throw new IllegalArgumentException(
                    "Unknown warehouseId '" + warehouseId + "' in " + systemName
                            + ". Supported warehouses: WH-CLEAN, WH-ISSUE, WH-001");
        }
        List<InventoryItem> items = new ArrayList<>();
        synchronized (skuMap) {
            for (Map.Entry<String, Integer> entry : skuMap.entrySet()) {
                items.add(new InventoryItem(entry.getKey(), entry.getValue()));
            }
        }
        return items;
    }

    /**
     * Looks up operational movement/damage logs for a discrepant SKU in a warehouse.
     */
    public static String lookupOperationalCause(String warehouseId, String sku, int variance) {
        Map<String, String> logs = OPERATIONAL_LOGS.get(warehouseId);
        if (logs != null && logs.containsKey(sku)) {
            return logs.get(sku);
        }
        if (variance < 0) {
            return Math.abs(variance) + " units missing in physical count; unposted outbound or shrinkage suspected";
        }
        return variance + " surplus units detected; unposted inbound goods receipt suspected";
    }

    /**
     * Generates a sequential investigation ID (e.g., INV-2026-001).
     */
    public static String nextInvestigationId() {
        return String.format("INV-2026-%03d", INVESTIGATION_SEQ.getAndIncrement());
    }

    /**
     * Updates ERP stock level for the given warehouse and SKU.
     */
    public static void updateErpQuantity(String warehouseId, String sku, int newQuantity) {
        Map<String, Integer> skuMap = ERP_STOCK.get(warehouseId);
        if (skuMap == null) {
            throw new IllegalArgumentException("Unknown warehouseId '" + warehouseId + "' in ERP");
        }
        synchronized (skuMap) {
            skuMap.put(sku, newQuantity);
        }
    }

    /**
     * Appends an audit log entry and returns its generated audit ID (e.g., AUD-2026-001).
     */
    public static String recordAudit(String warehouseId, String action, String actor, String details) {
        String auditId = String.format("AUD-2026-%03d", AUDIT_SEQ.getAndIncrement());
        AUDIT_LOG.add(new AuditEntry(auditId, Instant.now().toString(), warehouseId, action, actor, details));
        return auditId;
    }

    /**
     * Returns an unmodifiable view of all recorded audit entries.
     */
    public static List<AuditEntry> getAuditLog() {
        return List.copyOf(AUDIT_LOG);
    }

    public record AuditEntry(
            String auditId,
            String timestamp,
            String warehouseId,
            String action,
            String actor,
            String details) {
    }
}

