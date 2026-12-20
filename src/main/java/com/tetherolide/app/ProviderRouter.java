package com.tetherolide.app;

import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.provider.AnthropicAdapter;
import com.tetherolide.provider.BedrockAdapter;
import com.tetherolide.provider.GeminiAdapter;
import com.tetherolide.provider.GenericHttpAdapter;
import com.tetherolide.provider.OllamaAdapter;
import com.tetherolide.provider.OpenAiCompatibleAdapter;
import com.tetherolide.provider.OpenAiResponsesAdapter;
import com.tetherolide.provider.ProviderAdapter;
import com.tetherolide.provider.ReplicateAdapter;
import com.tetherolide.provider.WatsonxAdapter;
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
        if ("openai-responses".equals(protocol)) {
            return new OpenAiResponsesAdapter(descriptor, credentials);
        }
        if ("gemini".equals(protocol)) {
            return new GeminiAdapter(descriptor, credentials);
        }
        if ("bedrock".equals(protocol)) {
            return new BedrockAdapter(descriptor, credentials);
        }
        if ("replicate".equals(protocol)) {
            return new ReplicateAdapter(descriptor, credentials);
        }
        if ("watsonx".equals(protocol)) {
            return new WatsonxAdapter(descriptor, credentials);
        }
        if ("generic-http".equals(protocol)) {
            return new GenericHttpAdapter(descriptor, credentials);
        }
        return new OpenAiCompatibleAdapter(descriptor, credentials);
    }
}
