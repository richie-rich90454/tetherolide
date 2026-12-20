package com.tetherolide.provider;

import com.tetherolide.app.ProviderRouter;
import com.tetherolide.domain.ProviderDescriptor;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** The router dispatches the Replicate and watsonx protocols to their adapters. */
class ReplicateWatsonxRoutingTest {

    @Test
    void routesReplicateAndWatsonxProtocols() throws Exception {
        MemoryCredentialStore credentials = new MemoryCredentialStore();
        Assertions.assertTrue(ProviderRouter.create(descriptor("replicate"), credentials)
                instanceof ReplicateAdapter);
        Assertions.assertTrue(ProviderRouter.create(descriptor("watsonx"), credentials)
                instanceof WatsonxAdapter);
    }

    private static ProviderDescriptor descriptor(String protocol) {
        ProviderDescriptor descriptor = new ProviderDescriptor();
        descriptor.setId(protocol + "-routing");
        descriptor.setProtocol(protocol);
        descriptor.setBaseUrl("http://127.0.0.1:1");
        return descriptor;
    }
}
