package com.tetherolide.failure;

import com.tetherolide.conversation.ChatToolRunner;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.provider.InferenceChunk;
import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.InferenceRequest;
import com.tetherolide.provider.RequestMessage;
import com.tetherolide.provider.StreamListener;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** A stream that keeps losing its connection must stay retry-bounded and give up clearly. */
@Timeout(30)
public class RepeatedConnectionLossTest {

    private static final long OVERALL_DEADLINE_SECONDS = 600L;
    private static final int RETRY_LIMIT = 2;

    @Test
    public void recoversAfterTwoConnectionLosses() {
        FlakyAdapter adapter = new FlakyAdapter(RETRY_LIMIT, "connection reset");
        RetryListener listener = new RetryListener();
        run(adapter, listener);

        Assertions.assertEquals(RETRY_LIMIT + 1, adapter.getAttempts());
        Assertions.assertEquals(RETRY_LIMIT, listener.statuses.size());
        Assertions.assertTrue(listener.statuses.get(RETRY_LIMIT - 1).contains(
            "retrying (" + RETRY_LIMIT + " of " + RETRY_LIMIT + ")"),
            listener.statuses.get(RETRY_LIMIT - 1));
        Assertions.assertTrue(listener.text.toString().contains("recovered after 3 attempts"),
            listener.text.toString());
        Assertions.assertNull(listener.error);
        Assertions.assertEquals(1, listener.completions);
    }

    @Test
    public void givesUpWithAClearErrorWhenLossKeepsRepeating() {
        FlakyAdapter adapter = new FlakyAdapter(99, "connection reset");
        RetryListener listener = new RetryListener();
        run(adapter, listener);

        // Bounded: the initial attempt plus exactly the retry limit, no matter how many losses.
        Assertions.assertEquals(RETRY_LIMIT + 1, adapter.getAttempts());
        Assertions.assertEquals(RETRY_LIMIT + 1, listener.statuses.size());
        Assertions.assertTrue(listener.statuses.get(RETRY_LIMIT).contains(
            "giving up after " + RETRY_LIMIT + " retries"), listener.statuses.get(RETRY_LIMIT));
        Assertions.assertNotNull(listener.error);
        Assertions.assertTrue(listener.error.contains("connection reset"), listener.error);
        Assertions.assertEquals("", listener.text.toString());
        Assertions.assertEquals(1, listener.completions);
    }

    private static void run(FlakyAdapter adapter, RetryListener listener) {
        ChatToolRunner runner = new ChatToolRunner(OVERALL_DEADLINE_SECONDS);
        runner.run(request(), adapter, null, null, null, "", listener,
            new IgnoreHandle(), new AtomicBoolean(false));
    }

    private static InferenceRequest request() {
        InferenceRequest request = new InferenceRequest();
        request.setAccount(new ProviderAccount());
        request.setModelId("failure-fixture");
        request.getMessages().add(new RequestMessage("user", "hello"));
        return request;
    }

    /** Records status notices separately from answer text so retry notices never look like output. */
    private static final class RetryListener implements StreamListener {

        private final StringBuilder text = new StringBuilder();
        private final ArrayList<String> statuses = new ArrayList<String>();
        private String error;
        private int completions;

        public void onChunk(InferenceChunk chunk) {
            if (chunk == null) {
                return;
            }
            String type = chunk.getType();
            if (InferenceChunk.DELTA.equals(type)) {
                this.text.append(chunk.getText());
            } else if (InferenceChunk.ERROR.equals(type)) {
                this.error = chunk.getText();
            } else if ("status".equals(type)) {
                this.statuses.add(chunk.getText());
            }
        }

        public void onError(Throwable failure) {
            this.error = failure == null ? null : failure.getMessage();
        }

        public void onComplete() {
            this.completions++;
        }
    }

    private static final class IgnoreHandle implements ChatToolRunner.HandleListener {

        public void onHandle(InferenceHandle handle) {
        }
    }
}
