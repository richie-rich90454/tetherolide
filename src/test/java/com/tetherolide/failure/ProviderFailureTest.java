package com.tetherolide.failure;

import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.provider.InferenceChunk;
import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.InferenceRequest;
import com.tetherolide.provider.OpenAiCompatibleAdapter;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** Deterministic provider failure injection with no live network calls. */
public class ProviderFailureTest {

    private static final String SECRET = "sk-fixture-do-not-echo-9876543210";
    private static final String MODELS = "{\"object\":\"list\",\"data\":[]}";

    @Test
    public void networkLossMarksCollectorAsFailedAndCallerCanCancel() {
        FailureCollector collector = new FailureCollector(64);
        FailingAdapter adapter = new FailingAdapter("Network unreachable");
        InferenceHandle handle = adapter.execute(new InferenceRequest(), collector);
        Assertions.assertEquals("Network unreachable", collector.getError());
        Assertions.assertTrue(collector.isComplete());
        Assertions.assertEquals("", collector.getText());
        handle.cancel();
        Assertions.assertTrue(handle.isDone());
        Assertions.assertTrue(handle.isCancelled());
    }

    @Test
    public void providerOutageErrorChunkMarksCollectorWithoutProducingText() {
        FailureCollector collector = new FailureCollector(64);
        InferenceChunk failure = new InferenceChunk();
        failure.setType(InferenceChunk.ERROR);
        failure.setText("Provider outage");
        collector.onChunk(failure);
        Assertions.assertEquals("Provider outage", collector.getError());
        Assertions.assertTrue(collector.isComplete());
        Assertions.assertEquals("", collector.getText());
        Assertions.assertEquals(1, collector.getChunks());
    }

    @Test
    public void rateLimitReportsStatusWithoutLeakingHeadersOrCredentials() throws Exception {
        FailureHttpFixture fixture = new FailureHttpFixture(429, "120", "{\"error\":\"rate_limited\"}");
        try {
            ExecutionException failure = Assertions.assertThrows(ExecutionException.class,
                new FetchModels(fixture.baseUrl(), "valid-ref"));
            String text = normalize(failure);
            Assertions.assertTrue(text.contains("HTTP 429"), text);
            Assertions.assertFalse(text.contains("Retry-After"), text);
            Assertions.assertFalse(text.contains("120"), text);
            Assertions.assertFalse(text.contains(SECRET), text);
            Assertions.assertEquals("Bearer " + SECRET, fixture.authorization());
        } finally {
            fixture.stop();
        }
    }

    @Test
    public void expiredCredentialReportsReferenceOnlyAndNeverEchoesPlaintext() throws Exception {
        FailureHttpFixture fixture = new FailureHttpFixture(200, null, MODELS);
        try {
            ExecutionException failure = Assertions.assertThrows(ExecutionException.class,
                new FetchModels(fixture.baseUrl(), FailureCredentialStore.EXPIRED));
            String text = normalize(failure);
            Assertions.assertTrue(text.contains("Credential reference not found"), text);
            Assertions.assertFalse(text.contains(SECRET), text);
            Assertions.assertFalse(text.contains("Bearer"), text);
        } finally {
            fixture.stop();
        }
    }

    private static void fetchModels(String baseUrl, String reference) throws Exception {
        ProviderDescriptor descriptor = new ProviderDescriptor();
        descriptor.setId("failure-fixture");
        descriptor.setBaseUrl(baseUrl);
        descriptor.setModelsPath("/v1/models");
        ProviderAccount account = new ProviderAccount();
        account.setProviderId("failure-fixture");
        account.setEndpoint(baseUrl);
        account.setCredentialRef(reference);
        OpenAiCompatibleAdapter adapter = new OpenAiCompatibleAdapter(
            descriptor, new FailureCredentialStore("valid-ref", SECRET));
        adapter.discoverModels(account).toCompletableFuture().get(10, TimeUnit.SECONDS);
    }

    /** Adapter-independent normalization of a failure's message chain. */
    private static String normalize(Throwable failure) {
        StringBuilder builder = new StringBuilder();
        Throwable current = failure;
        int depth = 0;
        while (current != null && depth < 16) {
            if (current.getMessage() != null) {
                builder.append(current.getMessage()).append('\n');
            }
            current = current.getCause();
            depth++;
        }
        return builder.toString();
    }

    private static final class FetchModels implements Executable {

        private final String baseUrl;
        private final String reference;

        FetchModels(String url, String credentialReference) {
            this.baseUrl = url;
            this.reference = credentialReference;
        }

        public void execute() throws Throwable {
            fetchModels(this.baseUrl, this.reference);
        }
    }
}
