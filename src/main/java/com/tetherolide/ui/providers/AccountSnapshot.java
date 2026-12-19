package com.tetherolide.ui.providers;

import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import java.util.ArrayList;
import java.util.UUID;

/** Immutable bundle of the account list, its models and the selection to restore. */
final class AccountSnapshot {

    private final ArrayList<ProviderAccount> accounts;
    private final ArrayList<ModelDescriptor> models;
    private final UUID focusId;

    AccountSnapshot(ArrayList<ProviderAccount> accountValues,
                    ArrayList<ModelDescriptor> modelValues, UUID focusValue) {
        this.accounts = accountValues;
        this.models = modelValues;
        this.focusId = focusValue;
    }

    ArrayList<ProviderAccount> getAccounts() {
        return this.accounts;
    }

    ArrayList<ModelDescriptor> getModels() {
        return this.models;
    }

    UUID getFocusId() {
        return this.focusId;
    }
}
