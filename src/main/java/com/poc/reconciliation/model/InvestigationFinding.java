package com.poc.reconciliation.model;

import java.util.Objects;

/**
 * Root-cause investigation finding and proposed stock adjustment for a discrepant SKU.
 */
public class InvestigationFinding {

    private String sku;
    private int variance;
    private String probableCause;
    private String recommendedAction;
    private int proposedErpQty;

    public InvestigationFinding() {
    }

    public InvestigationFinding(
            String sku,
            int variance,
            String probableCause,
            String recommendedAction,
            int proposedErpQty) {
        this.sku = sku;
        this.variance = variance;
        this.probableCause = probableCause;
        this.recommendedAction = recommendedAction;
        this.proposedErpQty = proposedErpQty;
    }

    public String getSku() {
        return sku;
    }

    public void setSku(String sku) {
        this.sku = sku;
    }

    public int getVariance() {
        return variance;
    }

    public void setVariance(int variance) {
        this.variance = variance;
    }

    public String getProbableCause() {
        return probableCause;
    }

    public void setProbableCause(String probableCause) {
        this.probableCause = probableCause;
    }

    public String getRecommendedAction() {
        return recommendedAction;
    }

    public void setRecommendedAction(String recommendedAction) {
        this.recommendedAction = recommendedAction;
    }

    public int getProposedErpQty() {
        return proposedErpQty;
    }

    public void setProposedErpQty(int proposedErpQty) {
        this.proposedErpQty = proposedErpQty;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof InvestigationFinding that)) return false;
        return variance == that.variance
                && proposedErpQty == that.proposedErpQty
                && Objects.equals(sku, that.sku)
                && Objects.equals(probableCause, that.probableCause)
                && Objects.equals(recommendedAction, that.recommendedAction);
    }

    @Override
    public int hashCode() {
        return Objects.hash(sku, variance, probableCause, recommendedAction, proposedErpQty);
    }

    @Override
    public String toString() {
        return "InvestigationFinding{sku='" + sku + "', variance=" + variance
                + ", probableCause='" + probableCause + "', recommendedAction='" + recommendedAction
                + "', proposedErpQty=" + proposedErpQty + '}';
    }
}

