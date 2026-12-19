package com.tetherolide.conversation;

import com.tetherolide.agent.ApprovalHandler;
import com.tetherolide.domain.Ids;
import com.tetherolide.policy.ErrorText;
import com.tetherolide.policy.PermissionDecision;
import com.tetherolide.policy.PermissionEngine;
import com.tetherolide.policy.PermissionOutcome;
import com.tetherolide.policy.PermissionRequest;
import com.tetherolide.policy.ToolOperation;
import com.tetherolide.policy.PathGuard;
import com.tetherolide.provider.InferenceChunk;
import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.InferenceRequest;
import com.tetherolide.provider.ProviderAdapter;
import com.tetherolide.provider.ProviderErrorKind;
import com.tetherolide.provider.ProviderFailure;
import com.tetherolide.provider.RequestMessage;
import com.tetherolide.provider.StreamListener;
import com.tetherolide.provider.ToolCall;
import com.tetherolide.provider.ToolCallParser;
import com.tetherolide.provider.ToolSchemaBuilder;
import com.tetherolide.tool.Tool;
import com.tetherolide.tool.ToolRegistry;
import com.tetherolide.tool.ToolResult;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Executes bounded native tool calls requested during a normal Chat turn. */
public final class ChatToolRunner {

    private static final int MAX_TURNS = 8;
    private static final int MAX_TOOL_CALLS = 24;
    private static final int MAX_CALLS_PER_TURN = 8;
    private static final int MAX_TOOL_OUTPUT_CHARS = 32768;
    private static final int MAX_TURN_WAIT_SECONDS = 180;
    private static final long DEFAULT_OVERALL_DEADLINE_SECONDS = 600;
    private static final int MAX_STREAM_RETRIES = 2;
    private static final long DEFAULT_RETRY_BASE_MILLIS = 500;
    private static final long MAX_RETRY_DELAY_MILLIS = 8000;
    private static final String STATUS_TYPE = "status";

    private final long overallDeadlineNanos;
    private final long retryBaseMillis;

    public ChatToolRunner() {
        this(DEFAULT_OVERALL_DEADLINE_SECONDS);
    }

    public ChatToolRunner(long overallDeadlineSeconds) {
        this(overallDeadlineSeconds, DEFAULT_RETRY_BASE_MILLIS);
    }

    ChatToolRunner(long overallDeadlineSeconds, long retryBaseMillis) {
        this.overallDeadlineNanos = TimeUnit.SECONDS.toNanos(Math.max(0L, overallDeadlineSeconds));
        this.retryBaseMillis = Math.max(0L, retryBaseMillis);
    }

    public void run(InferenceRequest request, ProviderAdapter adapter, ToolRegistry tools,
            PermissionEngine permissions, ApprovalHandler approvals, String workspace,
            StreamListener listener, HandleListener handleListener, AtomicBoolean cancelled) {
        this.run(request, adapter, tools, permissions, approvals, workspace, listener,
            handleListener, cancelled, null);
    }

    public void run(InferenceRequest request, ProviderAdapter adapter, ToolRegistry tools,
            PermissionEngine permissions, ApprovalHandler approvals, String workspace,
            StreamListener listener, HandleListener handleListener, AtomicBoolean cancelled,
            ToolEventSink history) {
        // why: the caller may reuse the request, so tool turns accumulate on a private copy
        InferenceRequest working = copy(request);
        // why: forcing a JSON format can break native tool calling, so it stays caller-chosen.
        long deadline = System.nanoTime() + overallDeadlineNanos;
        int toolCallCount = 0;
        try {
            for (int turn = 0; turn < MAX_TURNS; turn++) {
                if (cancelled.get()) {
                    listener.onComplete();
                    return;
                }
                if (expired(deadline)) {
                    fail(listener, deadlineMessage());
                    return;
                }
                TurnCollector collector = executeTurn(working, adapter, listener,
                    handleListener, cancelled, deadline);
                if (collector == null) {
                    return;
                }
                List<ToolCall> calls = collector.getCalls();
                if (calls.isEmpty()) {
                    listener.onComplete();
                    return;
                }
                if (calls.size() > MAX_CALLS_PER_TURN
                        || toolCallCount + calls.size() > MAX_TOOL_CALLS) {
                    fail(listener, "The conversation reached its native tool-call limit.");
                    return;
                }
                RequestMessage assistant = new RequestMessage("assistant", collector.getText());
                assistant.getToolCalls().addAll(calls);
                working.getMessages().add(assistant);
                if (history != null) {
                    history.onToolCalls(calls, collector.getText());
                }
                for (int index = 0; index < calls.size(); index++) {
                    if (cancelled.get()) {
                        listener.onComplete();
                        return;
                    }
                    if (expired(deadline)) {
                        fail(listener, deadlineMessage());
                        return;
                    }
                    ToolCall call = calls.get(index);
                    boolean error = false;
                    String output = execute(call, workspace, tools, permissions, approvals);
                    if (output.startsWith("Denied:") || output.startsWith("Error:")) {
                        error = true;
                    }
                    RequestMessage result = new RequestMessage("tool", output);
                    result.setToolCallId(call.getId());
                    result.setToolName(call.getName());
                    result.setToolError(error);
                    working.getMessages().add(result);
                    if (history != null) {
                        history.onToolResult(call, output, error);
                    }
                    toolCallCount++;
                    emitResult(listener, call, output, error);
                }
            }
            fail(listener, "The conversation reached its native tool-turn limit.");
        } catch (Exception error) {
            fail(listener, ErrorText.safe(error.getMessage(),
                "The native tool request could not be completed."));
        }
    }

    /**
     * Runs one model turn, retrying only when the stream failed before any content was
     * delivered and the failure is retryable. Returns null when the run is already finished.
     */
    private TurnCollector executeTurn(InferenceRequest request, ProviderAdapter adapter,
            StreamListener listener, HandleListener handleListener, AtomicBoolean cancelled,
            long deadline) throws InterruptedException {
        int retries = 0;
        while (true) {
            if (expired(deadline)) {
                fail(listener, deadlineMessage());
                return null; // why: the deadline already failed the turn
            }
            TurnCollector collector = new TurnCollector(listener);
            InferenceHandle handle = adapter.execute(request, collector);
            handleListener.onHandle(handle);
            if (cancelled.get()) {
                handle.cancel();
            }
            long remaining = deadline - System.nanoTime();
            long turnWait = Math.min(remaining, TimeUnit.SECONDS.toNanos(MAX_TURN_WAIT_SECONDS));
            boolean completed;
            try {
                completed = collector.await(handle, cancelled, turnWait);
            } catch (InterruptedException error) {
                handle.cancel();
                throw error;
            }
            if (cancelled.get()) {
                handle.cancel();
                listener.onComplete();
                return null; // why: the turn was cancelled
            }
            Throwable failure = collector.getFailure();
            String errorText = collector.getError();
            if (!completed) {
                handle.cancel();
                if (expired(deadline)) {
                    fail(listener, deadlineMessage());
                    return null; // why: the deadline failed the turn during cancel
                }
                if (failure == null) {
                    failure = new ProviderFailure(ProviderErrorKind.UNAVAILABLE);
                }
                if (errorText == null) {
                    errorText = "The model did not finish within the "
                        + MAX_TURN_WAIT_SECONDS + " second turn limit.";
                }
            }
            if (errorText == null) {
                return collector;
            }
            if (retries < MAX_STREAM_RETRIES && !collector.deliveredContent()
                    && isRetryable(failure) && !expired(deadline)) {
                long delay = backoffMillis(retries, retryBaseMillis);
                retries++;
                emitStatus(listener, "Provider stream interrupted before any output; retrying ("
                    + retries + " of " + MAX_STREAM_RETRIES + ").");
                if (!pause(delay, cancelled)) {
                    listener.onComplete();
                    return null; // why: the pause was cancelled
                }
                continue;
            }
            if (retries > 0) {
                emitStatus(listener, "Provider stream failed again; giving up after "
                    + retries + " retries.");
            }
            fail(listener, ErrorText.safe(errorText,
                "The provider returned an error. Check provider diagnostics."));
            return null; // why: the provider error already ended the turn
        }
    }

    InferenceRequest copy(InferenceRequest source) {
        InferenceRequest target = new InferenceRequest();
        target.setAccount(source.getAccount());
        target.setModelId(source.getModelId());
        target.setBaseUrl(source.getBaseUrl());
        target.setSystemInstruction(source.getSystemInstruction());
        target.setToolsJson(source.getToolsJson());
        target.setTemperature(source.getTemperature());
        target.setMaxTokens(source.getMaxTokens());
        target.setStreaming(source.isStreaming());
        target.setCachePrefix(source.isCachePrefix());
        target.setResponseFormat(source.getResponseFormat());
        target.setResponseSchemaId(source.getResponseSchemaId());
        target.setResponseSchemaJson(source.getResponseSchemaJson());
        target.getMessages().addAll(source.getMessages());
        return target;
    }

    private boolean expired(long deadline) {
        return System.nanoTime() - deadline >= 0L;
    }

    private String deadlineMessage() {
        return "The conversation reached its overall "
            + TimeUnit.NANOSECONDS.toSeconds(overallDeadlineNanos) + " second limit.";
    }

    /**
     * Bounded exponential backoff: base, 2x base, 4x base, capped at the maximum.
     * Kept deterministic so tests can check the bound without sleeping.
     */
    static long backoffMillis(int attempt, long baseMillis) {
        long value = Math.max(0L, baseMillis);
        for (int index = 0; index < attempt && value < MAX_RETRY_DELAY_MILLIS; index++) {
            value = value * 2L;
        }
        return Math.min(value, MAX_RETRY_DELAY_MILLIS);
    }

    /** Network, timeout and transient provider failures are safe to retry; auth is not. */
    static boolean isRetryable(Throwable failure) {
        if (failure == null) {
            return false;
        }
        if (failure instanceof ProviderFailure) {
            ProviderErrorKind kind = ((ProviderFailure) failure).getKind();
            return kind == ProviderErrorKind.UNAVAILABLE
                || kind == ProviderErrorKind.RATE_LIMIT;
        }
        if (failure instanceof java.io.InterruptedIOException) {
            return false;
        }
        return failure instanceof IOException;
    }

    /** Sleeps in short slices so cancellation interrupts the backoff promptly. */
    private boolean pause(long millis, AtomicBoolean cancelled) {
        long remaining = TimeUnit.MILLISECONDS.toNanos(millis);
        long slice = TimeUnit.MILLISECONDS.toNanos(25);
        while (remaining > 0L) {
            if (cancelled.get()) {
                return false;
            }
            long wait = Math.min(slice, remaining);
            try {
                TimeUnit.NANOSECONDS.sleep(wait);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return false;
            }
            remaining -= wait;
        }
        return !cancelled.get();
    }

    public static String toolSchemas(ToolRegistry tools, ProviderAdapter adapter)
            throws IOException {
        if (adapter == null || adapter.descriptor() == null) {
            throw new IOException("Provider protocol is unavailable");
        }
        return ToolSchemaBuilder.build(tools, adapter.descriptor().getProtocol());
    }

    static boolean awaitCompletion(InferenceHandle handle, CountDownLatch finished,
                                   AtomicBoolean cancelled, long timeout, TimeUnit unit)
            throws InterruptedException {
        long remaining = unit.toNanos(timeout);
        long interval = TimeUnit.MILLISECONDS.toNanos(250);
        boolean waitedForDoneCallback = false;
        while (remaining > 0L && !cancelled.get()) {
            long wait = Math.min(interval, remaining);
            if (finished.await(wait, TimeUnit.NANOSECONDS)) {
                return true;
            }
            remaining -= wait;
            if (handle.isDone() && !waitedForDoneCallback) {
                waitedForDoneCallback = true;
                // Some adapters mark the handle done immediately before the final callback.
                long grace = Math.min(interval, remaining);
                if (grace > 0L && finished.await(grace, TimeUnit.NANOSECONDS)) {
                    return true;
                }
                remaining -= grace;
            }
        }
        return finished.getCount() == 0L;
    }

    private String execute(ToolCall call, String workspace, ToolRegistry tools,
            PermissionEngine permissions, ApprovalHandler approvals) {
        Tool tool = tools == null ? null : tools.find(call.getName());
        if (tool == null) {
            return "Denied: this tool is not available in the selected workspace.";
        }
        if (permissions == null) {
            return "Denied: no permission engine is available for native tools.";
        }
        PermissionRequest permission = permission(call, workspace);
        PermissionDecision decision = permissions.evaluate(permission);
        permissions.record(permission, decision);
        PermissionOutcome outcome = decision.getOutcome();
        boolean allowed = outcome == PermissionOutcome.ALLOW
            || outcome == PermissionOutcome.ALLOW_ONCE
            || outcome == PermissionOutcome.ALLOW_WITHIN_SCOPE;
        if (outcome == PermissionOutcome.ASK) {
            allowed = approvals != null && approvals.approve(permission);
            PermissionDecision approval = new PermissionDecision(
                allowed ? PermissionOutcome.ALLOW_ONCE : PermissionOutcome.DENY,
                allowed ? "allow once: approved in Chat" : "deny: approval declined in Chat");
            permissions.record(permission, approval);
        }
        if (!allowed) {
            return "Denied: " + ErrorText.safe(decision.getReason(),
                "permission policy denied this operation");
        }
        try {
            ToolResult result = tool.execute(call.getArguments());
            if (!result.isOk()) {
                return "Error: " + ErrorText.safe(result.getError(), "tool execution failed");
            }
            return cap(result.getOutput());
        } catch (RuntimeException error) {
            return "Error: " + ErrorText.safe(error.getMessage(), "tool execution failed");
        }
    }

    PermissionRequest permission(ToolCall call, String workspace) {
        PermissionRequest request = new PermissionRequest();
        // why: parse the arguments once per call instead of once per field lookup
        Map<String, String> arguments = arguments(call.getArguments());
        request.setWorkspace(workspace == null ? "" : workspace);
        request.setAgentId("chat-" + Ids.text(Ids.newId()));
        request.setTool(call.getName());
        request.setOperation(ToolOperation.forCall(call.getName(), call.getArguments()));
        request.setPath(permissionPath(call, arguments));
        request.setCommand(permissionCommand(arguments));
        request.setNetworkDestination(firstField(arguments, "url", "destination"));
        request.setOutsideWorkspace(hasOutsidePath(workspace, call, arguments));
        request.setDestructive("delete_file".equals(call.getName())
            || "move_file".equals(call.getName()));
        return request;
    }

    private Map<String, String> arguments(String json) {
        try {
            return com.tetherolide.provider.Json.object(json);
        } catch (IOException error) {
            return new HashMap<String, String>();
        }
    }

    private String permissionPath(ToolCall call, Map<String, String> arguments) {
        String name = call.getName();
        if ("move_file".equals(name)) {
            return field(arguments, "from") + " -> " + field(arguments, "to");
        }
        String path = firstField(arguments, "path", "file_path");
        if ("git".equals(name)) {
            String paths = field(arguments, "paths");
            if (paths.length() > 0) {
                return path.length() == 0 ? paths : path + ", " + paths;
            }
        }
        return path;
    }

    private String permissionCommand(Map<String, String> arguments) {
        String command = field(arguments, "command");
        if (command.length() > 0) {
            return command;
        }
        String executable = field(arguments, "executable");
        if (executable.length() == 0) {
            return "";
        }
        StringBuilder display = new StringBuilder(executable);
        for (int index = 0; index < 256; index++) {
            String argument = field(arguments, "arg" + index);
            if (argument.length() == 0) {
                break;
            }
            display.append(' ').append(argument);
        }
        return display.toString();
    }

    private String firstField(Map<String, String> arguments, String first, String second) {
        String value = field(arguments, first);
        return value.length() == 0 ? field(arguments, second) : value;
    }

    private boolean hasOutsidePath(String workspace, ToolCall call, Map<String, String> arguments) {
        ArrayList<String> paths = new ArrayList<String>();
        addPath(paths, field(arguments, "path"));
        addPath(paths, field(arguments, "file_path"));
        addPath(paths, field(arguments, "from"));
        addPath(paths, field(arguments, "to"));
        if ("git".equals(call.getName())) {
            String[] entries = field(arguments, "paths").split(",");
            for (int index = 0; index < entries.length; index++) {
                addPath(paths, entries[index].trim());
            }
        }
        for (int index = 0; index < paths.size(); index++) {
            if (isOutside(workspace, paths.get(index))) {
                return true;
            }
        }
        return false;
    }

    private void addPath(List<String> paths, String path) {
        if (path != null && path.length() > 0) {
            paths.add(path);
        }
    }

    private String field(Map<String, String> arguments, String name) {
        String value = arguments.get(name);
        return value == null ? "" : value;
    }

    private boolean isOutside(String workspace, String path) {
        if (path == null || path.length() == 0) {
            return false;
        }
        if (workspace == null || workspace.length() == 0) {
            return true;
        }
        try {
            Path root = Paths.get(workspace);
            return PathGuard.resolveWithin(root, path) == null;
        } catch (RuntimeException error) {
            return true;
        }
    }

    private String cap(String output) {
        String value = output == null ? "" : output;
        if (value.length() > MAX_TOOL_OUTPUT_CHARS) {
            return value.substring(0, MAX_TOOL_OUTPUT_CHARS) + "\n[output truncated]";
        }
        return value;
    }

    private void emitResult(StreamListener listener, ToolCall call, String result, boolean error) {
        InferenceChunk chunk = new InferenceChunk();
        chunk.setType(InferenceChunk.TOOL_RESULT);
        chunk.setText((error ? "Denied or failed " : "Completed ") + call.getName()
            + " (" + result.length() + " result characters)");
        listener.onChunk(chunk);
    }

    // why: a status chunk is ignored by text consumers, so retry notices never become answer text
    private void emitStatus(StreamListener listener, String message) {
        InferenceChunk chunk = new InferenceChunk();
        chunk.setType(STATUS_TYPE);
        chunk.setText(message);
        listener.onChunk(chunk);
    }

    private void fail(StreamListener listener, String message) {
        InferenceChunk chunk = new InferenceChunk();
        chunk.setType(InferenceChunk.ERROR);
        chunk.setText(message);
        listener.onChunk(chunk);
        listener.onComplete();
    }

    public interface HandleListener {
        void onHandle(InferenceHandle handle);
    }

    public interface ToolEventSink {
        void onToolCalls(List<ToolCall> calls, String assistantText) throws IOException;

        void onToolResult(ToolCall call, String content, boolean error) throws IOException;
    }

    private static final class TurnCollector implements StreamListener {

        private final StreamListener delegate;
        private final CountDownLatch finished = new CountDownLatch(1);
        private final StringBuilder text = new StringBuilder();
        private final ArrayList<ToolCall> calls = new ArrayList<ToolCall>();
        private String error;
        private Throwable failure;
        private boolean contentDelivered;

        TurnCollector(StreamListener value) {
            this.delegate = value;
        }

        public void onChunk(InferenceChunk chunk) {
            if (chunk == null) {
                return;
            }
            if (InferenceChunk.DELTA.equals(chunk.getType())) {
                String delta = chunk.getText();
                if (delta != null && delta.length() > 0) {
                    contentDelivered = true;
                }
                if (delta != null && text.length() < 262144) {
                    int room = 262144 - text.length();
                    text.append(delta, 0, Math.min(delta.length(), room));
                }
            } else if (InferenceChunk.TOOL_CALL.equals(chunk.getType())) {
                contentDelivered = true;
                if (calls.size() >= MAX_CALLS_PER_TURN + 1) {
                    error = "The provider returned too many tool calls in one turn.";
                } else {
                    try {
                        calls.add(ToolCallParser.parse(chunk.getToolCallJson()));
                    } catch (IOException invalidCall) {
                        error = "The provider returned an invalid tool call.";
                    }
                }
            } else if (InferenceChunk.ERROR.equals(chunk.getType())) {
                error = ErrorText.safe(chunk.getText(), "The provider returned an error.");
            }
            if (!InferenceChunk.DONE.equals(chunk.getType())
                    && !InferenceChunk.ERROR.equals(chunk.getType())) {
                delegate.onChunk(chunk);
            }
        }

        public void onError(Throwable failure) {
            this.failure = failure;
            error = ErrorText.safe(failure == null ? null : failure.getMessage(),
                "The provider request failed.");
            finished.countDown();
        }

        public void onComplete() {
            finished.countDown();
        }

        boolean await(InferenceHandle handle, AtomicBoolean cancelled, long timeoutNanos)
                throws InterruptedException {
            return ChatToolRunner.awaitCompletion(handle, finished, cancelled,
                Math.max(0L, timeoutNanos), TimeUnit.NANOSECONDS);
        }

        String getText() {
            return text.toString();
        }

        String getError() {
            return error;
        }

        Throwable getFailure() {
            return failure;
        }

        boolean deliveredContent() {
            return contentDelivered;
        }

        List<ToolCall> getCalls() {
            return calls;
        }
    }
}
