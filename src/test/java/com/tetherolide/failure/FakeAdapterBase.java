package com.tetherolide.failure;

import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.provider.ProviderAdapter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** Default no-network methods so failure fakes define only the behavior under test. */
public abstract class FakeAdapterBase implements ProviderAdapter {

    public ProviderDescriptor descriptor() {
        ProviderDescriptor descriptor = new ProviderDescriptor();
        descriptor.setId("failure-fake");
        return descriptor;
    }

    public CompletionStage<Void> validate(ProviderAccount account) {
        return CompletableFuture.completedFuture(null);
    }

    public CompletionStage<List<ModelDescriptor>> discoverModels(ProviderAccount account) {
        return CompletableFuture.completedFuture(new ArrayList<ModelDescriptor>());
    }

    public CompletionStage<ModelCapabilities> capabilities(ProviderAccount account, String modelId) {
        return CompletableFuture.completedFuture(new ModelCapabilities());
    }
}
