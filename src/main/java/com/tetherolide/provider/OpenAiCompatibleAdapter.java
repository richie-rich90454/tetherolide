package com.tetherolide.provider;

import com.fasterxml.jackson.core.JsonGenerator;
import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.domain.TokenUsage;
import com.tetherolide.security.CredentialStore;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringWriter;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Supplier;

/** OpenAI Chat Completions protocol, including compatible hosted and local endpoints. */
public final class OpenAiCompatibleAdapter implements ProviderAdapter, ProviderHealthCheck {

    private final ProviderDescriptor descriptor;
    private final CredentialStore credentials;
    private final String chatPath;

    public OpenAiCompatibleAdapter(ProviderDescriptor provider, CredentialStore store) {
        if (provider == null || store == null) {
            throw new IllegalArgumentException("Provider descriptor and credential store are required");
        }
        this.descriptor = provider;
        this.credentials = store;
        String configured = ProviderHttp.metadataField(provider.getMetadataJson(), "chatPath");
        this.chatPath = configured.length() > 0 ? configured : "/v1/chat/completions";
    }

    public ProviderDescriptor descriptor() {
        return descriptor;
    }

    public CompletionStage<Void> validate(ProviderAccount account) {
        return CompletableFuture.supplyAsync(new ValidateSupplier(account), ProviderHttp.executor());
    }

    public CompletionStage<List<ModelDescriptor>> discoverModels(ProviderAccount account) {
        return CompletableFuture.supplyAsync(new DiscoverSupplier(account), ProviderHttp.executor());
    }

    public CompletionStage<ModelCapabilities> capabilities(ProviderAccount account, String modelId) {
        return CompletableFuture.supplyAsync(new CapabilitiesSupplier(account, modelId),
                ProviderHttp.executor());
    }

    public CompletionStage<ProviderHealth> health(ProviderAccount account) {
        return CompletableFuture.supplyAsync(new HealthSupplier(account), ProviderHttp.executor());
    }

    public InferenceHandle execute(InferenceRequest request, StreamListener listener) {
        HttpInferenceHandle handle = new HttpInferenceHandle();
        ExecuteJob job = new ExecuteJob(handle, request, listener);
        try {
            Future<?> worker = ProviderHttp.executor().submit(job);
            handle.setWorker(worker);
        } catch (RejectedExecutionException error) {
            handle.failNow(new IOException(
                    "Provider worker pool is full; the request was not started", error), listener);
        }
        return handle;
    }

    private List<ModelDescriptor> fetchModels(ProviderAccount account) throws IOException {
        String target = ProviderHttp.url(ProviderHttp.base(null, descriptor, account),
                descriptor.getModelsPath());
        String secret = ProviderHttp.secret(credentials, account);
        HttpRequest request = ProviderHttp.authorized(target, secret, "Authorization")
                .GET().build();
        HttpResponse<InputStream> response = ProviderHttp.send(request);
        try {
            if (response.statusCode() >= 400) {
                throw ProviderHttp.httpError(response.statusCode());
            }
            return ModelFactory.fromArray(ProviderHttp.limitedText(response.body(), 32 * 1024 * 1024),
                    descriptor, account);
        } finally {
            response.body().close();
        }
    }

    private String requestBody(InferenceRequest request) throws IOException {
        StringWriter output = new StringWriter();
        JsonGenerator generator = Json.factory().createGenerator(output);
        try {
            generator.writeStartObject();
            generator.writeStringField("model", request.getModelId());
            generator.writeArrayFieldStart("messages");
            String system = request.getSystemInstruction();
            if (system != null && system.length() > 0) {
                generator.writeStartObject();
                generator.writeStringField("role", "system");
                generator.writeStringField("content", system);
                if (cacheMarkerRequested(request)) {
                    generator.writeObjectFieldStart("cache_control");
                    generator.writeStringField("type", "ephemeral");
                    generator.writeEndObject();
                }
                generator.writeEndObject();
            }
            List<RequestMessage> messages = request.getMessages();
            for (int index = 0; index < messages.size(); index++) {
                RequestMessage message = messages.get(index);
                generator.writeStartObject();
                generator.writeStringField("role", message.getRole());
                generator.writeStringField("content", message.getContent());
                if ("tool".equals(message.getRole())) {
                    generator.writeStringField("tool_call_id", message.getToolCallId());
                    if (message.getToolName().length() > 0) {
                        generator.writeStringField("name", message.getToolName());
                    }
                }
                if (message.getToolCalls().size() > 0) {
                    generator.writeArrayFieldStart("tool_calls");
                    for (int callIndex = 0; callIndex < message.getToolCalls().size(); callIndex++) {
                        ToolCall call = message.getToolCalls().get(callIndex);
                        generator.writeStartObject();
                        generator.writeStringField("id", call.getId());
                        generator.writeStringField("type", "function");
                        generator.writeObjectFieldStart("function");
                        generator.writeStringField("name", call.getName());
                        generator.writeStringField("arguments", call.getArguments());
                        generator.writeEndObject();
                        generator.writeEndObject();
                    }
                    generator.writeEndArray();
                }
                generator.writeEndObject();
            }
            generator.writeEndArray();
            String tools = request.getToolsJson();
            if (tools != null && tools.length() > 0) {
                generator.writeFieldName("tools");
                generator.writeRawValue(tools);
            }
            generator.writeNumberField("temperature", request.getTemperature());
            if (request.getMaxTokens() > 0) {
                generator.writeNumberField("max_tokens", request.getMaxTokens());
            }
            if (request.isStreaming()) {
                generator.writeBooleanField("stream", true);
                generator.writeObjectFieldStart("stream_options");
                generator.writeBooleanField("include_usage", true);
                generator.writeEndObject();
            }
            generator.writeEndObject();
        } finally {
            generator.close();
        }
        return output.toString();
    }

    private boolean cacheMarkerRequested(InferenceRequest request) {
        if (!request.isCachePrefix()) {
            return false;
        }
        // A cache marker is only sent when the provider profile explicitly requests it.
        return "true".equalsIgnoreCase(
                ProviderHttp.metadataField(descriptor.getMetadataJson(), "openaiCacheControl"));
    }

    private String decodeSse(InputStream stream, HttpInferenceHandle handle,
                             StreamListener listener) throws IOException {
        SseEventReader reader = new SseEventReader(stream);
        HashMap<String, ToolCallAccumulator> tools = new HashMap<String, ToolCallAccumulator>();
        ArrayList<String> toolOrder = new ArrayList<String>();
        String finish = "";
        SseEvent event;
        while ((event = reader.nextEvent()) != null) {
            if (handle.isCancellationRequested()) {
                return finish;
            }
            String data = event.getData().trim();
            if (data.length() == 0) {
                continue;
            }
            if ("[DONE]".equals(data)) {
                ToolCallEmitter.emit(tools, toolOrder, handle, listener);
                return finish;
            }
            Map<String, String> root = Json.object(data);
            String error = root.get("error");
            if (error != null && error.startsWith("{")) {
                throw normalizedError(error);
            }
            String choices = root.get("choices");
            if (choices != null && choices.length() > 0) {
                List<String> entries = Json.elements(choices);
                for (int index = 0; index < entries.size(); index++) {
                    Map<String, String> choice = Json.object(entries.get(index));
                    String delta = choice.get("delta");
                    if (delta != null && delta.length() > 0) {
                        emitDelta(Json.object(delta), tools, toolOrder, handle, listener);
                    }
                    String reason = choice.get("finish_reason");
                    if (reason != null && reason.length() > 0) {
                        finish = reason;
                    }
                }
            }
            emitUsage(root.get("usage"), handle, listener);
        }
        ToolCallEmitter.emit(tools, toolOrder, handle, listener);
        return finish;
    }

    private void emitDelta(Map<String, String> delta, HashMap<String, ToolCallAccumulator> tools,
                           ArrayList<String> toolOrder, HttpInferenceHandle handle,
                           StreamListener listener) throws IOException {
        String content = delta.get("content");
        if (content != null && content.length() > 0) {
            InferenceChunk chunk = new InferenceChunk();
            chunk.setType(InferenceChunk.DELTA);
            chunk.setText(content);
            emit(chunk, handle, listener);
        }
        String toolCalls = delta.get("tool_calls");
        if (toolCalls != null && toolCalls.startsWith("[")) {
            List<String> fragments = Json.elements(toolCalls);
            for (int index = 0; index < fragments.size(); index++) {
                Map<String, String> fragment = Json.object(fragments.get(index));
                String key = fragment.get("index");
                if (key == null || key.length() == 0) {
                    key = "0";
                }
                ToolCallAccumulator accumulator = tools.get(key);
                if (accumulator == null) {
                    accumulator = new ToolCallAccumulator();
                    accumulator.setIndex(key);
                    tools.put(key, accumulator);
                    toolOrder.add(key);
                }
                // Arguments arrive as escaped JSON fragments; keep them raw until complete.
                accumulator.applyOpenAiFragment(fragment);
            }
        }
    }

    private String decodeJson(InputStream stream, HttpInferenceHandle handle,
                              StreamListener listener) throws IOException {
        Map<String, String> root = Json.object(
                ProviderHttp.limitedText(stream, 32 * 1024 * 1024));
        String error = root.get("error");
        if (error != null && error.startsWith("{")) {
            throw normalizedError(error);
        }
        String finish = "";
        String choices = root.get("choices");
        if (choices != null && choices.length() > 0) {
            List<String> entries = Json.elements(choices);
            for (int index = 0; index < entries.size(); index++) {
                Map<String, String> choice = Json.object(entries.get(index));
                String message = choice.get("message");
                if (message != null && message.length() > 0) {
                    Map<String, String> fields = Json.object(message);
                    String content = fields.get("content");
                    if (content != null && content.length() > 0) {
                        InferenceChunk chunk = new InferenceChunk();
                        chunk.setType(InferenceChunk.DELTA);
                        chunk.setText(content);
                        emit(chunk, handle, listener);
                    }
                    String toolCalls = fields.get("tool_calls");
                    if (toolCalls != null && toolCalls.startsWith("[")) {
                        List<String> calls = Json.elements(toolCalls);
                        for (int callIndex = 0; callIndex < calls.size(); callIndex++) {
                            ToolCallAccumulator accumulator = new ToolCallAccumulator();
                            Map<String, String> call = Json.object(calls.get(callIndex));
                            accumulator.setIndex(call.get("index"));
                            accumulator.setIdentity(call.get("id"), null);
                            String function = call.get("function");
                            if (function != null && function.startsWith("{")) {
                                Map<String, String> fields2 = Json.object(function);
                                accumulator.setIdentity(null, fields2.get("name"));
                                accumulator.appendJson(fields2.get("arguments"));
                            }
                            InferenceChunk chunk = new InferenceChunk();
                            chunk.setType(InferenceChunk.TOOL_CALL);
                            chunk.setToolCallJson(accumulator.toJson());
                            emit(chunk, handle, listener);
                        }
                    }
                }
                String reason = choice.get("finish_reason");
                if (reason != null && reason.length() > 0) {
                    finish = reason;
                }
            }
        }
        emitUsage(root.get("usage"), handle, listener);
        return finish;
    }

    private ProviderFailure normalizedError(String errorJson) throws IOException {
        Map<String, String> fields = Json.object(errorJson);
        String code = fields.get("code");
        if (code == null || code.length() == 0) {
            code = fields.get("type");
        }
        return new ProviderFailure(ProviderErrorKind.fromCode(code));
    }

    private void emitUsage(String usageJson, HttpInferenceHandle handle,
                           StreamListener listener) throws IOException {
        if (usageJson == null || usageJson.length() == 0) {
            return;
        }
        Map<String, String> fields = Json.object(usageJson);
        TokenUsage usage = new TokenUsage();
        usage.setPromptTokens(Json.number(fields.get("prompt_tokens"), 0));
        usage.setCompletionTokens(Json.number(fields.get("completion_tokens"), 0));
        String details = fields.get("prompt_tokens_details");
        if (details != null && details.startsWith("{")) {
            Map<String, String> detailFields = Json.object(details);
            usage.setCachedTokens(Json.number(detailFields.get("cached_tokens"), 0));
        }
        InferenceChunk chunk = new InferenceChunk();
        chunk.setType(InferenceChunk.USAGE);
        chunk.setUsage(usage);
        emit(chunk, handle, listener);
    }

    private void emit(InferenceChunk chunk, HttpInferenceHandle handle, StreamListener listener) {
        if (!handle.isCancellationRequested()) {
            listener.onChunk(chunk);
        }
    }

    private final class ValidateSupplier implements Supplier<Void> {

        private final ProviderAccount account;

        ValidateSupplier(ProviderAccount value) {
            this.account = value;
        }

        public Void get() {
            try {
                fetchModels(account);
                return null;
            } catch (IOException error) {
                throw new CompletionException(error);
            }
        }
    }

    private final class HealthSupplier implements Supplier<ProviderHealth> {

        private final ProviderAccount account;

        HealthSupplier(ProviderAccount value) {
            this.account = value;
        }

        public ProviderHealth get() {
            try {
                fetchModels(account);
                return ProviderHealth.healthy(ProviderHttp.now());
            } catch (IOException error) {
                return ProviderHealth.unhealthy(error.getMessage(), ProviderHttp.now());
            }
        }
    }

    private final class DiscoverSupplier implements Supplier<List<ModelDescriptor>> {

        private final ProviderAccount account;

        DiscoverSupplier(ProviderAccount value) {
            this.account = value;
        }

        public List<ModelDescriptor> get() {
            try {
                return fetchModels(account);
            } catch (IOException error) {
                throw new CompletionException(error);
            }
        }
    }

    private final class CapabilitiesSupplier implements Supplier<ModelCapabilities> {

        private final ProviderAccount account;
        private final String modelId;

        CapabilitiesSupplier(ProviderAccount value, String id) {
            this.account = value;
            this.modelId = id;
        }

        public ModelCapabilities get() {
            try {
                List<ModelDescriptor> models = fetchModels(account);
                String wanted = modelId == null ? "" : modelId;
                for (int index = 0; index < models.size(); index++) {
                    ModelDescriptor model = models.get(index);
                    if (wanted.equals(model.getId())) {
                        return model.getCapabilities();
                    }
                }
                return ModelFactory.conservative();
            } catch (IOException error) {
                throw new CompletionException(error);
            }
        }
    }

    private final class ExecuteJob implements Runnable {

        private final HttpInferenceHandle handle;
        private final InferenceRequest request;
        private final StreamListener listener;
        private String finishReason = "";

        ExecuteJob(HttpInferenceHandle value, InferenceRequest inference, StreamListener output) {
            this.handle = value;
            this.request = inference;
            this.listener = output;
        }

        public void run() {
            boolean succeeded = false;
            try {
                String target = ProviderHttp.url(
                        ProviderHttp.base(request, descriptor, request.getAccount()), chatPath);
                String secret = ProviderHttp.secret(credentials, request.getAccount());
                HttpRequest call = ProviderHttp.authorized(target, secret, "Authorization")
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(requestBody(request),
                                StandardCharsets.UTF_8))
                        .build();
                HttpResponse<InputStream> response = ProviderHttp.send(call);
                InputStream stream = response.body();
                handle.setResponseStream(stream);
                try {
                    if (response.statusCode() >= 400) {
                        throw ProviderHttp.httpError(response.statusCode());
                    }
                    if (request.isStreaming()) {
                        finishReason = decodeSse(stream, handle, listener);
                    } else {
                        finishReason = decodeJson(stream, handle, listener);
                    }
                } finally {
                    handle.clearResponseStream(stream);
                    stream.close();
                }
                succeeded = true;
            } catch (Throwable error) {
                if (!handle.isCancellationRequested()) {
                    listener.onError(error);
                }
            } finally {
                handle.markDone();
                if (succeeded && !handle.isCancellationRequested()) {
                    InferenceChunk done = new InferenceChunk();
                    done.setType(InferenceChunk.DONE);
                    done.setFinishReason(finishReason);
                    emit(done, handle, listener);
                    listener.onComplete();
                }
            }
        }
    }
}
