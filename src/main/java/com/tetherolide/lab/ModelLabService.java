package com.tetherolide.lab;

import com.tetherolide.app.ProviderService;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.TokenUsage;
import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.InferenceRequest;
import com.tetherolide.provider.ProviderAdapter;
import com.tetherolide.provider.RequestMessage;
import java.util.ArrayList;
import java.util.List;

/** Executes two model requests, measures both sides and keeps a bounded history. */
public class ModelLabService {

    public static final int DEFAULT_TIMEOUT_SECONDS = 30;
    public static final int DEFAULT_MAX_OUTPUT_CHARS = 65536;
    public static final int DEFAULT_HISTORY_CAPACITY = 50;

    private final AdapterSource adapters;
    private final int timeoutSeconds;
    private final int maxOutputChars;
    private final int historyCapacity;
    private final ArrayList<ComparisonResult> history = new ArrayList<ComparisonResult>();

    public ModelLabService(ProviderService providerService) {
        this(new ProviderServiceAdapterSource(providerService));
    }

    public ModelLabService(AdapterSource adapterSource) {
        this(adapterSource, DEFAULT_TIMEOUT_SECONDS, DEFAULT_MAX_OUTPUT_CHARS,
            DEFAULT_HISTORY_CAPACITY);
    }

    public ModelLabService(AdapterSource adapterSource, int timeoutSecondsValue,
                           int maxOutputCharsValue, int historyCapacityValue) {
        if (adapterSource == null) {
            throw new IllegalArgumentException("Adapter source is required");
        }
        this.adapters = adapterSource;
        this.timeoutSeconds = timeoutSecondsValue > 0
            ? timeoutSecondsValue : DEFAULT_TIMEOUT_SECONDS;
        this.maxOutputChars = maxOutputCharsValue > 0
            ? maxOutputCharsValue : DEFAULT_MAX_OUTPUT_CHARS;
        this.historyCapacity = historyCapacityValue > 0
            ? historyCapacityValue : DEFAULT_HISTORY_CAPACITY;
    }

    public ComparisonResult compare(ComparisonRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Comparison request is required");
        }
        String prompt = request.getPrompt() == null ? "" : request.getPrompt();
        ComparisonResult result = new ComparisonResult();
        result.setPrompt(prompt);
        result.setCreatedAt(System.currentTimeMillis());
        result.setFirst(this.runSide(request.getFirst(), prompt));
        result.setSecond(this.runSide(request.getSecond(), prompt));
        this.record(result);
        return result;
    }

    public List<ComparisonResult> history() {
        ArrayList<ComparisonResult> snapshot = new ArrayList<ComparisonResult>();
        synchronized (this.history) {
            snapshot.addAll(this.history);
        }
        return snapshot;
    }

    public void clearHistory() {
        synchronized (this.history) {
            this.history.clear();
        }
    }

    private SideResult runSide(ComparisonSide side, String prompt) {
        SideResult outcome = new SideResult();
        if (side == null || side.getAccount() == null) {
            outcome.setError("A provider account is required for each side");
            return outcome;
        }
        ProviderAccount account = side.getAccount();
        outcome.setProviderId(account.getProviderId());
        outcome.setModelId(side.getModelId());
        if (side.getModelId().length() == 0) {
            outcome.setError("A model identifier is required");
            return outcome;
        }
        ProviderAdapter adapter = this.adapters.adapterFor(account);
        if (adapter == null) {
            outcome.setError("No adapter is available for this account");
            return outcome;
        }
        InferenceRequest inference = new InferenceRequest();
        inference.setAccount(account);
        inference.setModelId(side.getModelId());
        inference.setStreaming(true);
        inference.getMessages().add(new RequestMessage("user", prompt));

        ComparisonListener listener = new ComparisonListener(this.maxOutputChars);
        InferenceHandle handle = null;
        try {
            handle = adapter.execute(inference, listener);
        } catch (Exception error) {
            outcome.setError(this.describe(error));
            this.collect(outcome, listener);
            return outcome;
        }
        boolean finished = false;
        try {
            finished = listener.await(this.timeoutSeconds);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        }
        if (!finished) {
            if (handle != null) {
                handle.cancel();
            }
            outcome.setCancelled(true);
            outcome.setError("No response within " + this.timeoutSeconds + " seconds");
        }
        this.collect(outcome, listener);
        return outcome;
    }

    private void collect(SideResult outcome, ComparisonListener listener) {
        outcome.setOutput(listener.getOutput());
        TokenUsage usage = listener.getUsage();
        if (usage != null) {
            outcome.setUsage(usage);
        }
        outcome.setLatencyMillis(listener.elapsedMillis());
        outcome.setCompleted(listener.isCompleted());
        String error = listener.getError();
        if (error.length() > 0 && outcome.getError().length() == 0) {
            outcome.setError(error);
        }
    }

    private void record(ComparisonResult result) {
        synchronized (this.history) {
            this.history.add(result);
            while (this.history.size() > this.historyCapacity) {
                this.history.remove(0);
            }
        }
    }

    private String describe(Exception error) {
        String message = error.getMessage();
        return message == null || message.length() == 0
            ? error.getClass().getSimpleName() : message;
    }
}
