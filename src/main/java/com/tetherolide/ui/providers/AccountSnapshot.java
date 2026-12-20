package com.tetherolide.ui.providers;

import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import java.util.ArrayList;
import java.util.UUID;

/** Immutable bundle of the account list, per-account model counts, models and focus. */
final class AccountSnapshot {

    private final ArrayList<ProviderAccount> accounts;
    private final ArrayList<Integer> modelCounts;
    private final ArrayList<ModelDescriptor> models;
    private final UUID focusId;

    AccountSnapshot(ArrayList<ProviderAccount> accountValues,
                    ArrayList<Integer> modelCountValues,
                    ArrayList<ModelDescriptor> modelValues, UUID focusValue) {
        this.accounts = accountValues;
        this.modelCounts = modelCountValues;
        this.models = modelValues;
        this.focusId = focusValue;
    }

    ArrayList<ProviderAccount> getAccounts() {
        return this.accounts;
    }

    /** Model counts in the same order as {@link #getAccounts()}. */
    ArrayList<Integer> getModelCounts() {
        return this.modelCounts;
    }

    ArrayList<ModelDescriptor> getModels() {
        return this.models;
    }

    UUID getFocusId() {
        return this.focusId;
    }
}
