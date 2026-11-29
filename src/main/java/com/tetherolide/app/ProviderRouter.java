package com.tetherolide.app;

import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.provider.AnthropicAdapter;
import com.tetherolide.provider.OllamaAdapter;
import com.tetherolide.provider.OpenAiCompatibleAdapter;
import com.tetherolide.provider.ProviderAdapter;
import com.tetherolide.security.CredentialStore;

/** Selects the protocol adapter for a provider profile. */
public final class ProviderRouter {

    private ProviderRouter() {
    }

    public static ProviderAdapter create(ProviderDescriptor descriptor,
                                         CredentialStore credentials) {
        String protocol = descriptor.getProtocol();
        if ("anthropic".equals(protocol)) {
            return new AnthropicAdapter(descriptor, credentials);
        }
        if ("ollama".equals(protocol)) {
            return new OllamaAdapter(descriptor, credentials);
        }
        return new OpenAiCompatibleAdapter(descriptor, credentials);
    }
}
