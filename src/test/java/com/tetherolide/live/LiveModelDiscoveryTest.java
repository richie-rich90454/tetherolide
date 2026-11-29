package com.tetherolide.live;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.provider.InferenceChunk;
import com.tetherolide.provider.OpenAiCompatibleAdapter;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** Optional live check that /v1/models discovery exposes selectable model ids. */
public class LiveModelDiscoveryTest {

    @Test
    public void discoveredModelsIncludeRequestedAndAllowAnotherSelection() throws Exception {
        Assumptions.assumeTrue(LiveConfig.isConfigured(), LiveConfig.skipMessage());
        OpenAiCompatibleAdapter adapter = LiveProviderSmokeTest.newAdapter();
        ProviderAccount account = LiveProviderSmokeTest.account();
        long started = System.currentTimeMillis();
        boolean passed = false;
        try {
            List<ModelDescriptor> models = adapter.discoverModels(account)
                    .toCompletableFuture().get(LiveConfig.TIMEOUT_SECONDS, TimeUnit.SECONDS);
            assertNotNull(models);
            assertFalse(models.isEmpty(), "discovery returned no models");
            assertTrue(contains(models, LiveConfig.modelId()),
                    "requested model id was not discovered");
            String chosen = choose(models, LiveConfig.modelId());
            assertTrue(chosen.length() > 0);
            assertNotNull(adapter.capabilities(account, chosen)
                    .toCompletableFuture().get(LiveConfig.TIMEOUT_SECONDS, TimeUnit.SECONDS));
            LiveProviderSmokeTest.LiveListener listener = new LiveProviderSmokeTest.LiveListener();
            adapter.execute(LiveProviderSmokeTest.request(chosen, false), listener);
            assertTrue(listener.finished.await(LiveConfig.TIMEOUT_SECONDS, TimeUnit.SECONDS),
                    "completion with discovered model timed out");
            assertNull(listener.error);
            assertTrue(listener.complete);
            assertTrue(LiveProviderSmokeTest.text(listener).length() > 0);
            assertTrue(LiveProviderSmokeTest.hasChunk(listener, InferenceChunk.DONE));
            passed = true;
        } finally {
            LiveResults.record("model discovery", passed, System.currentTimeMillis() - started);
        }
    }

    private static boolean contains(List<ModelDescriptor> models, String id) {
        for (int index = 0; index < models.size(); index++) {
            if (id.equals(models.get(index).getId())) {
                return true;
            }
        }
        return false;
    }

    private static String choose(List<ModelDescriptor> models, String preferred) {
        for (int index = 0; index < models.size(); index++) {
            String id = models.get(index).getId();
            if (!preferred.equals(id)) {
                return id;
            }
        }
        return preferred;
    }
}
