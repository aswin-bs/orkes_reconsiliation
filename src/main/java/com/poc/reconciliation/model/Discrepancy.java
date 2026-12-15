package com.poc.reconciliation.model;

import java.util.Objects;

/**
 * Represents a stock quantity discrepancy between ERP and WMS for a single SKU.
 * Variance is computed as {@code wmsQty - erpQty}.
 */
public class Discrepancy {

    private String sku;
    private int erpQty;
    private int wmsQty;
    private int variance;

    public Discrepancy() {
    }

    public Discrepancy(String sku, int erpQty, int wmsQty) {
        this.sku = sku;
        this.erpQty = erpQty;
        this.wmsQty = wmsQty;
        this.variance = wmsQty - erpQty;
    }

    public Discrepancy(String sku, int erpQty, int wmsQty, int variance) {
        this.sku = sku;
        this.erpQty = erpQty;
        this.wmsQty = wmsQty;
        this.variance = variance;
    }

    public String getSku() {
        return sku;
    }

    public void setSku(String sku) {
        this.sku = sku;
    }

    public int getErpQty() {
        return erpQty;
    }

    public void setErpQty(int erpQty) {
        this.erpQty = erpQty;
    }

    public int getWmsQty() {
        return wmsQty;
    }

    public void setWmsQty(int wmsQty) {
        this.wmsQty = wmsQty;
    }

    public int getVariance() {
        return variance;
    }

    public void setVariance(int variance) {
        this.variance = variance;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Discrepancy that)) return false;
        return erpQty == that.erpQty
                && wmsQty == that.wmsQty
                && variance == that.variance
                && Objects.equals(sku, that.sku);
    }

    @Override
    public int hashCode() {
        return Objects.hash(sku, erpQty, wmsQty, variance);
    }

    @Override
    public String toString() {
        return "Discrepancy{sku='" + sku + "', erpQty=" + erpQty + ", wmsQty=" + wmsQty + ", variance=" + variance + '}';
    }
}

