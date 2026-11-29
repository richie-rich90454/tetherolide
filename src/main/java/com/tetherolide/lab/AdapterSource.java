package com.tetherolide.lab;

import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.provider.ProviderAdapter;

/** Resolves the ProviderService-compatible adapter used for one account. */
public interface AdapterSource {

    ProviderAdapter adapterFor(ProviderAccount account);
}
