package com.tetherolide.provider;

import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import java.util.List;
import java.util.concurrent.CompletionStage;

/** Common contract implemented by every provider protocol adapter. */
public interface ProviderAdapter {

    ProviderDescriptor descriptor();

    CompletionStage<Void> validate(ProviderAccount account);

    CompletionStage<List<ModelDescriptor>> discoverModels(ProviderAccount account);

    CompletionStage<ModelCapabilities> capabilities(ProviderAccount account, String modelId);

    InferenceHandle execute(InferenceRequest request, StreamListener listener);
}
