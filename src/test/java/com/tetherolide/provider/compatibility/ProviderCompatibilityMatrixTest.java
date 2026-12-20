package com.tetherolide.provider.compatibility;

import com.tetherolide.app.ProviderRouter;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.provider.InferenceChunk;
import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.InferenceRequest;
import com.tetherolide.provider.ProviderAdapter;
import com.tetherolide.provider.ProviderProfiles;
import com.tetherolide.provider.RequestMessage;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Regenerates the adapter-family compatibility matrix against a local fixture. */
class ProviderCompatibilityMatrixTest {

    @Test
    void recordsAdapterFamilyResultsForEveryProfile() throws Exception {
        CompatibilityFixtureServer server = new CompatibilityFixtureServer();
        CompatibilityRecorder recorder = new CompatibilityRecorder();
        try {
            List<ProviderDescriptor> profiles = ProviderProfiles.load();
            Assertions.assertFalse(profiles.isEmpty(), "No provider profiles were loaded");
            for (int index = 0; index < profiles.size(); index++) {
                recorder.add(runProfile(profiles.get(index), server));
            }
            recorder.print();
            Assertions.assertEquals(profiles.size(), recorder.size(),
                    "Not every profile was recorded");
            Assertions.assertTrue(recorder.failures().isEmpty(),
                    "Fixture failures for: " + describe(recorder.failures()));
        } finally {
            server.stop();
        }
    }

    private static CompatibilityResult runProfile(ProviderDescriptor profile,
                                                  CompatibilityFixtureServer server)
            throws InterruptedException {
        ProviderDescriptor local = localDescriptor(profile, server.baseUrl());
        ProviderAdapter adapter = ProviderRouter.create(local, new FixtureCredentialStore());
        ProviderAccount account = account();
        int modelCount = 0;
        boolean discovery = false;
        try {
            List<ModelDescriptor> models = adapter.discoverModels(account)
                    .toCompletableFuture().get(10, TimeUnit.SECONDS);
            modelCount = models.size();
            discovery = modelCount > 0;
        } catch (Exception failure) {
            discovery = false;
        }
        CompatibilityStreamListener listener = new CompatibilityStreamListener();
        InferenceHandle handle = adapter.execute(inferenceRequest(account), listener);
        boolean chat = listener.finished.await(10, TimeUnit.SECONDS)
                && listener.complete && listener.error == null && handle.isDone()
                && "Hello".equals(listener.text(InferenceChunk.DELTA))
                && listener.has(InferenceChunk.USAGE) && listener.has(InferenceChunk.DONE);

        server.failNextChat();
        CompatibilityStreamListener failed = new CompatibilityStreamListener();
        adapter.execute(inferenceRequest(account), failed);
        // onError fires before the handle is marked done, so do not race on isDone here.
        boolean error = failed.finished.await(10, TimeUnit.SECONDS)
                && failed.error != null && !failed.complete;
        return new CompatibilityResult(profile.getId(), profile.getProtocol(), modelCount,
                discovery, chat, error);
    }

    private static ProviderDescriptor localDescriptor(ProviderDescriptor profile, String baseUrl) {
        ProviderDescriptor local = new ProviderDescriptor();
        local.setId(profile.getId());
        local.setDisplayName(profile.getDisplayName());
        local.setProtocol(profile.getProtocol());
        local.setBaseUrl(baseUrl);
        local.setAuthType(profile.getAuthType());
        local.setModelsPath(profile.getModelsPath());
        // Keep fixture runs local: no metadata URL may reach a real host.
        local.setMetadataJson(profile.getMetadataJson().replace(
            "https://iam.cloud.ibm.com", baseUrl));
        local.setBuiltIn(profile.isBuiltIn());
        return local;
    }

    private static ProviderAccount account() {
        ProviderAccount account = new ProviderAccount();
        account.setCredentialRef("fixture-key");
        // Some protocols need a deployment identifier; unknown keys are ignored elsewhere.
        account.setMetadataJson("{\"projectId\":\"fixture-project\"}");
        account.setEndpoint("");
        return account;
    }

    private static InferenceRequest inferenceRequest(ProviderAccount account) {
        InferenceRequest request = new InferenceRequest();
        request.setAccount(account);
        request.setModelId("fixture-model");
        request.setStreaming(true);
        request.setSystemInstruction("Fixture");
        request.getMessages().add(new RequestMessage("user", "Hello"));
        return request;
    }

    private static String describe(List<CompatibilityResult> results) {
        StringBuilder description = new StringBuilder();
        for (int index = 0; index < results.size(); index++) {
            if (description.length() > 0) {
                description.append(", ");
            }
            description.append(results.get(index).getId());
        }
        return description.toString();
    }
}

