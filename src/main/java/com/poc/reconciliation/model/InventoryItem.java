package com.poc.reconciliation.model;

import java.util.Objects;

/**
 * Represents the stock quantity of a single SKU in either ERP or WMS.
 */
public class InventoryItem {

    private String sku;
    private int quantity;

    public InventoryItem() {
    }

    public InventoryItem(String sku, int quantity) {
        this.sku = sku;
        this.quantity = quantity;
    }

    public String getSku() {
        return sku;
    }

    public void setSku(String sku) {
        this.sku = sku;
    }

    public int getQuantity() {
        return quantity;
    }

    public void setQuantity(int quantity) {
        this.quantity = quantity;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof InventoryItem that)) return false;
        return quantity == that.quantity && Objects.equals(sku, that.sku);
    }

    @Override
    public int hashCode() {
        return Objects.hash(sku, quantity);
    }

    @Override
    public String toString() {
        return "InventoryItem{sku='" + sku + "', quantity=" + quantity + '}';
    }
}

