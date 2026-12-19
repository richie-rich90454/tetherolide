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

    private static final String[] TOOL_FRAGMENT_FIELDS = {"index", "id", "type", "function"};
    private static final String[] MESSAGE_FIELDS = {"role", "content", "tool_calls"};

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

    private String requestBody(InferenceRequest request, List<String> mediaNotes)
            throws IOException {
        StringWriter output = new StringWriter();
        JsonGenerator generator = Json.factory().createGenerator(output);
        try {
            generator.writeStartObject();
            generator.writeStringField("model", request.getModelId());
            generator.writeArrayFieldStart("messages");
            RequestMessage.MediaBudget mediaBudget = new RequestMessage.MediaBudget();
            writeSystemMessage(generator, request);
            writeMessages(generator, request, mediaBudget, mediaNotes);
            generator.writeEndArray();
            writeTail(generator, request);
            generator.writeEndObject();
        } finally {
            generator.close();
        }
        return output.toString();
    }

    private void writeSystemMessage(JsonGenerator generator, InferenceRequest request)
            throws IOException {
        String system = request.getSystemInstruction();
        if (system == null || system.length() == 0) {
            return;
        }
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

    private void writeMessages(JsonGenerator generator, InferenceRequest request,
            RequestMessage.MediaBudget mediaBudget, List<String> mediaNotes) throws IOException {
        List<RequestMessage> messages = request.getMessages();
        for (int index = 0; index < messages.size(); index++) {
            RequestMessage message = messages.get(index);
            generator.writeStartObject();
            generator.writeStringField("role", message.getRole());
            writeContent(generator, message, mediaBudget, mediaNotes);
            writeToolFields(generator, message);
            generator.writeEndObject();
        }
    }

    private void writeToolFields(JsonGenerator generator, RequestMessage message)
            throws IOException {
        if ("tool".equals(message.getRole())) {
            generator.writeStringField("tool_call_id", message.getToolCallId());
            if (message.getToolName().length() > 0) {
                generator.writeStringField("name", message.getToolName());
            }
        }
        if (message.getToolCalls().size() == 0) {
            return;
        }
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

    private void writeTail(JsonGenerator generator, InferenceRequest request) throws IOException {
        String tools = request.getToolsJson();
        if (tools != null && tools.length() > 0) {
            generator.writeFieldName("tools");
            generator.writeRawValue(tools);
        }
        writeResponseFormat(generator, request);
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
    }

    /**
     * Writes a plain string content when there is no media, otherwise a content
     * array. Unsupported parts are recorded in the media notes.
     */
    private void writeContent(JsonGenerator generator, RequestMessage message,
            RequestMessage.MediaBudget budget, List<String> notes) throws IOException {
        List<RequestMessage.MediaPart> parts = message.getMediaParts();
        if (parts.size() == 0) {
            generator.writeStringField("content", message.getContent());
            return;
        }
        if ("tool".equals(message.getRole())) {
            for (int index = 0; index < parts.size(); index++) {
                notes.add(RequestMessage.skippedNote(parts.get(index),
                        "tool messages carry text content only"));
            }
            generator.writeStringField("content", message.getContent());
            return;
        }
        List<RequestMessage.MediaPart> accepted = RequestMessage.planMedia(parts,
                RequestMessage.MEDIA_IMAGE | RequestMessage.MEDIA_AUDIO
                        | RequestMessage.MEDIA_DOCUMENT | RequestMessage.MEDIA_CODE,
                "openai-compatible", budget, notes);
        if (accepted.size() == 0) {
            generator.writeStringField("content", message.getContent());
            return;
        }
        generator.writeArrayFieldStart("content");
        if (message.getContent() != null && message.getContent().length() > 0) {
            generator.writeStartObject();
            generator.writeStringField("type", "text");
            generator.writeStringField("text", message.getContent());
            generator.writeEndObject();
        }
        for (int index = 0; index < accepted.size(); index++) {
            String note = writeOpenAiPart(generator, accepted.get(index));
            if (note.length() > 0) {
                notes.add(note);
            }
        }
        generator.writeEndArray();
    }

    private String writeOpenAiPart(JsonGenerator generator, RequestMessage.MediaPart part)
            throws IOException {
        String kind = part.getKind();
        if (RequestMessage.MediaPart.CODE.equals(kind)) {
            generator.writeStartObject();
            generator.writeStringField("type", "text");
            generator.writeStringField("text", part.asText());
            generator.writeEndObject();
            return "";
        }
        if (RequestMessage.MediaPart.IMAGE.equals(kind)) {
            String url = part.hasData() ? part.dataUrl()
                    : (part.isUrlReference() ? part.getReference() : "");
            if (url.length() == 0) {
                return RequestMessage.skippedNote(part, "image has no inline data or URL");
            }
            generator.writeStartObject();
            generator.writeStringField("type", "image_url");
            generator.writeObjectFieldStart("image_url");
            generator.writeStringField("url", url);
            generator.writeEndObject();
            generator.writeEndObject();
            return "";
        }
        if (RequestMessage.MediaPart.AUDIO.equals(kind)) {
            if (!part.hasData()) {
                return RequestMessage.skippedNote(part, "audio needs inline data");
            }
            generator.writeStartObject();
            generator.writeStringField("type", "input_audio");
            generator.writeObjectFieldStart("input_audio");
            generator.writeStringField("data", part.base64());
            generator.writeStringField("format",
                    RequestMessage.audioFormat(part.effectiveMediaType()));
            generator.writeEndObject();
            generator.writeEndObject();
            return "";
        }
        if (RequestMessage.MediaPart.DOCUMENT.equals(kind)) {
            if (!part.hasData()) {
                return RequestMessage.skippedNote(part, "document needs inline data");
            }
            generator.writeStartObject();
            generator.writeStringField("type", "file");
            generator.writeObjectFieldStart("file");
            generator.writeStringField("filename", part.displayName());
            generator.writeStringField("file_data", part.dataUrl());
            generator.writeEndObject();
            generator.writeEndObject();
            return "";
        }
        return RequestMessage.skippedNote(part,
                "openai-compatible has no " + kind + " content part");
    }

    private void writeResponseFormat(JsonGenerator generator, InferenceRequest request)
            throws IOException {
        InferenceRequest.ResponseFormat format = request.getResponseFormat();
        if (format == InferenceRequest.ResponseFormat.NONE) {
            return;
        }
        generator.writeObjectFieldStart("response_format");
        if (request.hasResponseSchema()) {
            generator.writeStringField("type", "json_schema");
            generator.writeObjectFieldStart("json_schema");
            generator.writeStringField("name", request.responseSchemaName());
            generator.writeFieldName("schema");
            generator.writeRawValue(request.getResponseSchemaJson());
            generator.writeEndObject();
        } else {
            generator.writeStringField("type", "json_object");
        }
        generator.writeEndObject();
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
        StructuredTextStream structuredText = new StructuredTextStream(StructuredOutput.TEXT_SCHEMA);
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
                        emitDelta(Json.object(delta), tools, toolOrder, structuredText, handle,
                                listener);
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
                           ArrayList<String> toolOrder, StructuredTextStream structuredText,
                           HttpInferenceHandle handle, StreamListener listener)
            throws IOException {
        String content = delta.get("content");
        if (content != null && content.length() > 0) {
            InferenceChunk chunk = new InferenceChunk();
            chunk.setType(InferenceChunk.DELTA);
            chunk.setText(content);
            emit(chunk, handle, listener);
            InferenceChunk structured = structuredText.next(content);
            if (structured != null) {
                emit(structured, handle, listener);
            }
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
                String appended = accumulator.applyOpenAiFragment(fragment);
                if (appended.length() > 0) {
                    emit(StructuredOutput.delta(StructuredOutput.TOOL_ARGUMENTS_SCHEMA, appended,
                            fragment, TOOL_FRAGMENT_FIELDS), handle, listener);
                }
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
                        if (StructuredOutput.opensJson(content)) {
                            emit(StructuredOutput.delta(StructuredOutput.TEXT_SCHEMA, content,
                                    fields, MESSAGE_FIELDS), handle, listener);
                        }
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
                                String arguments = fields2.get("arguments");
                                if (arguments != null && arguments.length() > 0) {
                                    emit(StructuredOutput.delta(
                                            StructuredOutput.TOOL_ARGUMENTS_SCHEMA, arguments,
                                            call, TOOL_FRAGMENT_FIELDS), handle, listener);
                                }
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
                return null; // why: the Void task has no value to return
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
        private final ArrayList<String> mediaNotes = new ArrayList<String>();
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
                        .POST(HttpRequest.BodyPublishers.ofString(
                                requestBody(request, mediaNotes), StandardCharsets.UTF_8))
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
                    handle.markFailed(error);
                    listener.onError(error);
                }
            } finally {
                handle.markDone();
                if (succeeded && !handle.isCancellationRequested()) {
                    InferenceChunk done = new InferenceChunk();
                    done.setType(InferenceChunk.DONE);
                    done.setFinishReason(
                            RequestMessage.withMediaNotes(finishReason, mediaNotes));
                    emit(done, handle, listener);
                    listener.onComplete();
                }
            }
        }
    }
}
