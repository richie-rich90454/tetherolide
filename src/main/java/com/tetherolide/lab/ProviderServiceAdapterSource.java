package com.tetherolide.lab;

import com.tetherolide.app.ProviderService;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.provider.ProviderAdapter;

/** AdapterSource backed by the application ProviderService. */
public final class ProviderServiceAdapterSource implements AdapterSource {

    private final ProviderService providers;

    public ProviderServiceAdapterSource(ProviderService providerService) {
        if (providerService == null) {
            throw new IllegalArgumentException("ProviderService is required");
        }
        this.providers = providerService;
    }

    public ProviderAdapter adapterFor(ProviderAccount account) {
        return this.providers.adapter(account);
    }
}
