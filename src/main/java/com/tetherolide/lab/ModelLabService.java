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
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** Executes two model requests in parallel, measures both sides and keeps a bounded history. */
public class ModelLabService implements AutoCloseable {

    public static final int DEFAULT_TIMEOUT_SECONDS = 30;
    public static final int DEFAULT_MAX_OUTPUT_CHARS = 65536;
    public static final int DEFAULT_HISTORY_CAPACITY = 50;
    public static final int MAX_CONCURRENT = 2;
    public static final int QUEUE_CAPACITY = 8;

    private final AdapterSource adapters;
    private final int timeoutSeconds;
    private final int maxOutputChars;
    private final int historyCapacity;
    private final ArrayList<ComparisonResult> history = new ArrayList<ComparisonResult>();
    private final ConcurrentHashMap<Integer, ComparisonRun> active =
        new ConcurrentHashMap<Integer, ComparisonRun>();
    private final AtomicInteger nextRunId = new AtomicInteger(1);
    private final ThreadPoolExecutor sideExecutor;
    private final ThreadPoolExecutor finishExecutor;
    private volatile boolean closed;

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
        this.sideExecutor = new ThreadPoolExecutor(MAX_CONCURRENT, MAX_CONCURRENT, 0L,
            TimeUnit.MILLISECONDS, new ArrayBlockingQueue<Runnable>(QUEUE_CAPACITY),
            new LabThreadFactory("lab-side"));
        // A separate pool keeps the deadline watcher from occupying a side worker.
        this.finishExecutor = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<Runnable>(QUEUE_CAPACITY),
            new LabThreadFactory("lab-finish"));
    }

    /** Blocking compatibility API; the two sides run in parallel on the bounded pool. */
    public ComparisonResult compare(ComparisonRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Comparison request is required");
        }
        BlockingCallback callback = new BlockingCallback();
        this.compareAsync(request, callback);
        return callback.awaitResult();
    }

    /** Starts both sides and reports one result through the named callback. */
    public void compareAsync(ComparisonRequest request, ComparisonCallback callback) {
        if (request == null) {
            throw new IllegalArgumentException("Comparison request is required");
        }
        if (callback == null) {
            throw new IllegalArgumentException("Comparison callback is required");
        }
        if (this.closed) {
            callback.onError("Model laboratory is closed");
            return;
        }
        String prompt = request.getPrompt() == null ? "" : request.getPrompt();
        ComparisonResult result = new ComparisonResult();
        result.setPrompt(prompt);
        result.setCreatedAt(System.currentTimeMillis());
        ComparisonRun run = new ComparisonRun(this.nextRunId.getAndIncrement(), request,
            result, callback, this.timeoutSeconds);
        run.setListener(0, new ComparisonListener(this.maxOutputChars));
        run.setListener(1, new ComparisonListener(this.maxOutputChars));
        this.active.put(run.id(), run);
        try {
            run.setFuture(0, this.sideExecutor.submit(
                new SideTask(run, 0, request.getFirst(), prompt)));
            run.setFuture(1, this.sideExecutor.submit(
                new SideTask(run, 1, request.getSecond(), prompt)));
            this.finishExecutor.execute(new FinishTask(run));
        } catch (RejectedExecutionException error) {
            this.reject(run, "Comparison queue is full");
        }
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

    /** Cancels every in-flight comparison and releases both inference handles. */
    public void cancelAll() {
        List<ComparisonRun> snapshot = new ArrayList<ComparisonRun>(this.active.values());
        for (int index = 0; index < snapshot.size(); index++) {
            snapshot.get(index).cancel();
        }
    }

    public void shutdown() {
        this.close();
    }

    public void close() {
        this.closed = true;
        this.cancelAll();
        this.sideExecutor.shutdown();
        this.finishExecutor.shutdown();
    }

    public boolean isShutdown() {
        return this.sideExecutor.isShutdown() && this.finishExecutor.isShutdown();
    }

    public int activeCount() {
        return this.sideExecutor.getActiveCount();
    }

    public int queuedCount() {
        return this.sideExecutor.getQueue().size() + this.finishExecutor.getQueue().size();
    }

    private void reject(ComparisonRun run, String message) {
        this.active.remove(run.id());
        run.cancel();
        if (run.claimNotification()) {
            run.callback().onError(message);
        }
    }

    private SideResult runSide(ComparisonSide side, String prompt, ComparisonListener listener,
                               ComparisonRun run, int index) {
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

        InferenceHandle handle = null;
        try {
            handle = adapter.execute(inference, listener);
            run.setHandle(index, handle);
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
        outcome.setFinishReason(listener.getFinishReason());
        outcome.setCompleted(listener.isCompleted());
        String error = listener.getError();
        if (error.length() > 0 && outcome.getError().length() == 0) {
            outcome.setError(error);
        }
        boolean cancelled = outcome.isCancelled() || listener.isCancelled();
        outcome.setCancelled(cancelled);
        if (cancelled && outcome.getError().length() == 0) {
            outcome.setError("Comparison cancelled");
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

    private class SideTask implements Runnable {

        private final ComparisonRun run;
        private final int index;
        private final ComparisonSide side;
        private final String prompt;

        SideTask(ComparisonRun runValue, int indexValue, ComparisonSide sideValue,
                 String promptValue) {
            this.run = runValue;
            this.index = indexValue;
            this.side = sideValue;
            this.prompt = promptValue;
        }

        public void run() {
            this.run.markStarted(this.index);
            SideResult outcome = ModelLabService.this.runSide(this.side, this.prompt,
                this.run.listenerAt(this.index), this.run, this.index);
            this.run.setOutcome(this.index, outcome);
            // Why: only an explicit cancellation aborts the other side; a failure lets it
            // finish, and the global deadline still bounds the whole comparison.
            if (outcome.isCancelled()) {
                this.run.cancelSides();
            }
            this.run.sideSettled();
        }
    }

    private class FinishTask implements Runnable {

        private final ComparisonRun run;

        FinishTask(ComparisonRun runValue) {
            this.run = runValue;
        }

        public void run() {
            long remaining = this.run.remainingNanos();
            if (remaining > 0L) {
                try {
                    this.run.awaitFinished(remaining);
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                }
            }
            if (!this.run.bothSettled()) {
                this.run.cancel(); // Why: the global deadline ends sides that did not settle.
            }
            ComparisonResult finalResult = this.run.buildResult();
            ModelLabService.this.record(finalResult);
            ModelLabService.this.active.remove(this.run.id());
            if (this.run.claimNotification()) {
                this.run.callback().onComplete(finalResult);
            }
        }
    }

    private static final class BlockingCallback implements ComparisonCallback {

        private final CountDownLatch done = new CountDownLatch(1);
        private volatile ComparisonResult result;

        public void onComplete(ComparisonResult value) {
            this.result = value;
            this.done.countDown();
        }

        public void onError(String message) {
            ComparisonResult failure = new ComparisonResult();
            SideResult error = new SideResult();
            error.setError(message);
            failure.setFirst(error);
            failure.setSecond(new SideResult());
            this.result = failure;
            this.done.countDown();
        }

        ComparisonResult awaitResult() {
            try {
                this.done.await();
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            }
            ComparisonResult value = this.result;
            return value == null ? new ComparisonResult() : value;
        }
    }

    private static final class ComparisonRun {

        private final int id;
        private final ComparisonRequest request;
        private final ComparisonResult result;
        private final ComparisonCallback callback;
        private final long deadlineNanos;
        private final CountDownLatch finished = new CountDownLatch(1);
        private final AtomicInteger remaining = new AtomicInteger(2);
        private final AtomicBoolean notified = new AtomicBoolean(false);
        private final ComparisonListener[] listeners = new ComparisonListener[2];
        private final InferenceHandle[] handles = new InferenceHandle[2];
        private final Future<?>[] futures = new Future<?>[2];
        private final SideResult[] outcomes = new SideResult[2];
        private final boolean[] started = new boolean[2];
        private volatile boolean cancelled;

        ComparisonRun(int idValue, ComparisonRequest requestValue, ComparisonResult resultValue,
                      ComparisonCallback callbackValue, int timeoutSecondsValue) {
            this.id = idValue;
            this.request = requestValue;
            this.result = resultValue;
            this.callback = callbackValue;
            // Why: one extra second keeps the global deadline from preempting a side timeout.
            this.deadlineNanos = System.nanoTime()
                + TimeUnit.SECONDS.toNanos(timeoutSecondsValue + 1L);
        }

        int id() {
            return this.id;
        }

        ComparisonCallback callback() {
            return this.callback;
        }

        long remainingNanos() {
            return this.deadlineNanos - System.nanoTime();
        }

        ComparisonListener listenerAt(int index) {
            return this.listeners[index];
        }

        void setListener(int index, ComparisonListener value) {
            this.listeners[index] = value;
        }

        synchronized void setHandle(int index, InferenceHandle value) {
            this.handles[index] = value;
            // Why: cancellation can arrive before the adapter returns its handle.
            if (this.cancelled && value != null) {
                value.cancel();
            }
        }

        void setFuture(int index, Future<?> value) {
            this.futures[index] = value;
            if (this.cancelled) {
                value.cancel(false);
            }
        }

        synchronized void markStarted(int index) {
            this.started[index] = true;
        }

        synchronized void setOutcome(int index, SideResult value) {
            this.outcomes[index] = value;
        }

        void sideSettled() {
            if (this.remaining.decrementAndGet() <= 0) {
                this.finished.countDown();
            }
        }

        boolean bothSettled() {
            return this.remaining.get() <= 0;
        }

        void awaitFinished(long nanos) throws InterruptedException {
            this.finished.await(nanos, TimeUnit.NANOSECONDS);
        }

        boolean claimNotification() {
            return this.notified.compareAndSet(false, true);
        }

        void cancelSides() {
            InferenceHandle firstHandle;
            InferenceHandle secondHandle;
            boolean firstStarted;
            boolean secondStarted;
            synchronized (this) {
                firstHandle = this.handles[0];
                secondHandle = this.handles[1];
                firstStarted = this.started[0];
                secondStarted = this.started[1];
            }
            if (firstHandle != null) {
                firstHandle.cancel();
            }
            if (secondHandle != null) {
                secondHandle.cancel();
            }
            ComparisonListener firstListener = this.listeners[0];
            if (firstStarted && firstListener != null) {
                firstListener.cancel();
            }
            ComparisonListener secondListener = this.listeners[1];
            if (secondStarted && secondListener != null) {
                secondListener.cancel();
            }
        }

        void cancel() {
            synchronized (this) {
                this.cancelled = true;
            }
            this.cancelSides();
            for (int index = 0; index < 2; index++) {
                Future<?> future = this.futures[index];
                if (future != null) {
                    future.cancel(false);
                }
            }
            // Why: a queued side may never run, so the watcher must not wait for it.
            this.finished.countDown();
        }

        synchronized ComparisonResult buildResult() {
            SideResult first = this.outcomes[0] == null
                ? this.cancelledOutcome(0) : this.outcomes[0];
            SideResult second = this.outcomes[1] == null
                ? this.cancelledOutcome(1) : this.outcomes[1];
            this.result.setFirst(first);
            this.result.setSecond(second);
            return this.result;
        }

        private SideResult cancelledOutcome(int index) {
            SideResult outcome = new SideResult();
            ComparisonSide side = index == 0 ? this.request.getFirst() : this.request.getSecond();
            if (side != null) {
                ProviderAccount account = side.getAccount();
                if (account != null) {
                    outcome.setProviderId(account.getProviderId());
                }
                outcome.setModelId(side.getModelId());
            }
            outcome.setCancelled(true);
            outcome.setError("Comparison cancelled");
            return outcome;
        }
    }

    private static final class LabThreadFactory implements ThreadFactory {

        private final AtomicInteger counter = new AtomicInteger(1);
        private final String prefix;

        LabThreadFactory(String prefixValue) {
            this.prefix = prefixValue;
        }

        public Thread newThread(Runnable body) {
            Thread thread = new Thread(body,
                "tetherolide-" + this.prefix + "-" + this.counter.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        }
    }
}
