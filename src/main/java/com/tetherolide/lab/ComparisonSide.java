package com.tetherolide.lab;

import com.tetherolide.domain.ProviderAccount;

/** One account and model pair in a comparison request. */
public class ComparisonSide {

    private ProviderAccount account;
    private String modelId;

    public ComparisonSide() {
        this.modelId = "";
    }

    public ComparisonSide(ProviderAccount accountValue, String modelIdValue) {
        this.account = accountValue;
        this.modelId = modelIdValue == null ? "" : modelIdValue;
    }

    public ProviderAccount getAccount() {
        return this.account;
    }

    public void setAccount(ProviderAccount value) {
        this.account = value;
    }

    public String getModelId() {
        return this.modelId;
    }

    public void setModelId(String value) {
        this.modelId = value == null ? "" : value;
    }
}
