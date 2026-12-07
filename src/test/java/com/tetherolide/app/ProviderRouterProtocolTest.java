package com.tetherolide.app;

import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.provider.GeminiAdapter;
import com.tetherolide.provider.GenericHttpAdapter;
import com.tetherolide.provider.OpenAiResponsesAdapter;
import com.tetherolide.security.CredentialStore;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Router selection for the protocol adapters added for the provider engine. */
class ProviderRouterProtocolTest {

    @Test
    void selectsResponsesGeminiAndGenericProtocols() {
        CredentialStore credentials = new EmptyCredentials();
        Assertions.assertTrue(ProviderRouter.create(descriptor("openai-responses"), credentials)
            instanceof OpenAiResponsesAdapter);
        Assertions.assertTrue(ProviderRouter.create(descriptor("gemini"), credentials)
            instanceof GeminiAdapter);
        Assertions.assertTrue(ProviderRouter.create(descriptor("generic-http"), credentials)
            instanceof GenericHttpAdapter);
    }

    private static ProviderDescriptor descriptor(String protocol) {
        ProviderDescriptor descriptor = new ProviderDescriptor();
        descriptor.setId("fixture-" + protocol);
        descriptor.setProtocol(protocol);
        descriptor.setBaseUrl("http://127.0.0.1:9");
        return descriptor;
    }

    private static final class EmptyCredentials implements CredentialStore {

        private final HashMap<String, String> secrets = new HashMap<String, String>();

        public void store(String reference, String secret) {
            secrets.put(reference, secret);
        }

        public String read(String reference) {
            return secrets.get(reference);
        }

        public void delete(String reference) {
            secrets.remove(reference);
        }

        public List<String> list() throws IOException {
            return new ArrayList<String>(secrets.keySet());
        }
    }
}
