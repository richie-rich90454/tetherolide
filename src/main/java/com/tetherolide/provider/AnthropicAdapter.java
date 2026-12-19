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
import java.util.function.Supplier;

/** Anthropic Messages protocol with streaming events and cache accounting. */
public final class AnthropicAdapter implements ProviderAdapter, ProviderHealthCheck {

    private static final String VERSION = "2023-06-01";
    private static final String MODELS_PATH = "/v1/models";
    private static final String MESSAGES_PATH = "/v1/messages";
    private static final String[] DELTA_FIELDS = {"type", "text", "partial_json"};
    private static final String[] TOOL_USE_FIELDS = {"type", "id", "name", "input"};

    private final ProviderDescriptor descriptor;
    private final CredentialStore credentials;

    public AnthropicAdapter(ProviderDescriptor provider, CredentialStore store) {
        if (provider == null || store == null) {
            throw new IllegalArgumentException("Provider descriptor and credential store are required");
        }
        this.descriptor = provider;
        this.credentials = store;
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
        Future<?> worker = ProviderHttp.executor().submit(job);
        handle.setWorker(worker);
        return handle;
    }

    private List<ModelDescriptor> fetchModels(ProviderAccount account) throws IOException {
        String secret = ProviderHttp.secret(credentials, account);
        if (secret.length() == 0) {
            return new ArrayList<ModelDescriptor>();
        }
        return requestModels(account, secret);
    }

    private List<ModelDescriptor> requestModels(ProviderAccount account, String secret)
            throws IOException {
        String target = ProviderHttp.url(ProviderHttp.base(null, descriptor, account), MODELS_PATH);
        HttpRequest request = ProviderHttp.authorized(target, secret, "x-api-key")
                .header("anthropic-version", VERSION)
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
            int maxTokens = request.getMaxTokens() > 0 ? request.getMaxTokens() : 1024;
            generator.writeNumberField("max_tokens", maxTokens);
            generator.writeNumberField("temperature", request.getTemperature());
            writeSystem(generator, request);
            writeMessages(generator, request, mediaNotes);
            String tools = request.getToolsJson();
            if (tools != null && tools.length() > 0) {
                generator.writeFieldName("tools");
                generator.writeRawValue(tools);
            }
            if (request.isStreaming()) {
                generator.writeBooleanField("stream", true);
            }
            generator.writeEndObject();
        } finally {
            generator.close();
        }
        return output.toString();
    }

    private void writeSystem(JsonGenerator generator, InferenceRequest request) throws IOException {
        String system = request.getSystemInstruction();
        String structuredInstruction = request.structuredInstruction();
        if (structuredInstruction.length() > 0) {
            // Anthropic has no native response_format: the JSON request is prompt-level.
            system = system == null || system.length() == 0
                    ? structuredInstruction : system + "\n\n" + structuredInstruction;
        }
        if (system == null || system.length() == 0) {
            return;
        }
        if (request.isCachePrefix()) {
            generator.writeArrayFieldStart("system");
            generator.writeStartObject();
            generator.writeStringField("type", "text");
            generator.writeStringField("text", system);
            generator.writeObjectFieldStart("cache_control");
            generator.writeStringField("type", "ephemeral");
            generator.writeEndObject();
            generator.writeEndObject();
            generator.writeEndArray();
        } else {
            generator.writeStringField("system", system);
        }
    }

    private void writeMessages(JsonGenerator generator, InferenceRequest request,
            List<String> mediaNotes) throws IOException {
        generator.writeArrayFieldStart("messages");
        RequestMessage.MediaBudget mediaBudget = new RequestMessage.MediaBudget();
        List<RequestMessage> messages = request.getMessages();
        // The Messages API requires alternating roles, so consecutive messages
        // with the same role are merged into one turn.
        int index = 0;
        while (index < messages.size()) {
            String role = anthropicRole(messages.get(index).getRole());
            int end = index + 1;
            while (end < messages.size()
                    && anthropicRole(messages.get(end).getRole()).equals(role)) {
                end++;
            }
            if (hasBlocks(messages, index, end)) {
                generator.writeStartObject();
                generator.writeStringField("role", role);
                generator.writeArrayFieldStart("content");
                for (int cursor = index; cursor < end; cursor++) {
                    writeBlocks(generator, messages.get(cursor), mediaBudget, mediaNotes);
                }
                generator.writeEndArray();
                generator.writeEndObject();
            }
            index = end;
        }
        generator.writeEndArray();
    }

    private String anthropicRole(String role) {
        if ("assistant".equals(role)) {
            return "assistant";
        }
        return "user";
    }

    private boolean hasBlocks(List<RequestMessage> messages, int start, int end) {
        for (int index = start; index < end; index++) {
            RequestMessage message = messages.get(index);
            if ("tool".equals(message.getRole())) {
                return true;
            }
            if (message.getToolCalls().size() > 0) {
                return true;
            }
            if (message.getContent() != null && message.getContent().length() > 0) {
                return true;
            }
            if (message.getMediaParts().size() > 0) {
                return true;
            }
        }
        return false;
    }

    private void writeBlocks(JsonGenerator generator, RequestMessage message,
            RequestMessage.MediaBudget budget, List<String> notes) throws IOException {
        if ("tool".equals(message.getRole())) {
            for (int index = 0; index < message.getMediaParts().size(); index++) {
                notes.add(RequestMessage.skippedNote(message.getMediaParts().get(index),
                        "tool results carry text content only"));
            }
            generator.writeStartObject();
            generator.writeStringField("type", "tool_result");
            generator.writeStringField("tool_use_id", message.getToolCallId());
            generator.writeStringField("content", message.getContent());
            if (message.isToolError()) {
                generator.writeBooleanField("is_error", true);
            }
            generator.writeEndObject();
            return;
        }
        if (message.getContent() != null && message.getContent().length() > 0) {
            generator.writeStartObject();
            generator.writeStringField("type", "text");
            generator.writeStringField("text", message.getContent());
            generator.writeEndObject();
        }
        List<RequestMessage.MediaPart> accepted = RequestMessage.planMedia(
                message.getMediaParts(),
                RequestMessage.MEDIA_IMAGE | RequestMessage.MEDIA_DOCUMENT
                        | RequestMessage.MEDIA_CODE,
                "anthropic", budget, notes);
        for (int index = 0; index < accepted.size(); index++) {
            String note = writeMediaBlock(generator, accepted.get(index));
            if (note.length() > 0) {
                notes.add(note);
            }
        }
        for (int index = 0; index < message.getToolCalls().size(); index++) {
            ToolCall call = message.getToolCalls().get(index);
            generator.writeStartObject();
            generator.writeStringField("type", "tool_use");
            generator.writeStringField("id", call.getId());
            generator.writeStringField("name", call.getName());
            generator.writeFieldName("input");
            generator.writeRawValue(call.getArguments());
            generator.writeEndObject();
        }
    }

    private String writeMediaBlock(JsonGenerator generator, RequestMessage.MediaPart part)
            throws IOException {
        String kind = part.getKind();
        if (RequestMessage.MediaPart.CODE.equals(kind)) {
            generator.writeStartObject();
            generator.writeStringField("type", "text");
            generator.writeStringField("text", part.asText());
            generator.writeEndObject();
            return "";
        }
        if (!RequestMessage.MediaPart.IMAGE.equals(kind)
                && !RequestMessage.MediaPart.DOCUMENT.equals(kind)) {
            return RequestMessage.skippedNote(part,
                    "anthropic has no " + kind + " content block");
        }
        if (!part.hasData()
                && !(RequestMessage.MediaPart.DOCUMENT.equals(kind)
                        && part.isUrlReference())) {
            return RequestMessage.skippedNote(part,
                    "anthropic needs inline data or a document URL");
        }
        generator.writeStartObject();
        generator.writeStringField("type", kind);
        generator.writeObjectFieldStart("source");
        if (part.hasData()) {
            generator.writeStringField("type", "base64");
            generator.writeStringField("media_type", part.effectiveMediaType());
            generator.writeStringField("data", part.base64());
        } else {
            generator.writeStringField("type", "url");
            generator.writeStringField("url", part.getReference());
        }
        generator.writeEndObject();
        generator.writeEndObject();
        return "";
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
            String type = event.getType();
            Map<String, String> root = Json.object(data);
            if ("error".equals(type)) {
                // Why: an adversarial provider can echo credentials into a stream event.
                throw streamFailure(root);
            }
            if ("message_start".equals(type)) {
                String message = root.get("message");
                if (message != null && message.length() > 0) {
                    Map<String, String> messageFields = Json.object(message);
                    emitUsage(messageFields.get("usage"), handle, listener);
                }
            } else if ("content_block_start".equals(type)) {
                String block = root.get("content_block");
                if (block != null && block.length() > 0) {
                    Map<String, String> blockFields = Json.object(block);
                    if ("tool_use".equals(blockFields.get("type"))) {
                        ToolCallAccumulator accumulator = new ToolCallAccumulator();
                        accumulator.setIndex(root.get("index"));
                        accumulator.setIdentity(blockFields.get("id"), blockFields.get("name"));
                        String callKey = key(root.get("index"));
                        tools.put(callKey, accumulator);
                        toolOrder.add(callKey);
                    }
                }
            } else if ("content_block_delta".equals(type)) {
                String delta = root.get("delta");
                if (delta != null && delta.length() > 0) {
                    Map<String, String> deltaFields = Json.object(delta);
                    String deltaType = deltaFields.get("type");
                    if ("text_delta".equals(deltaType)) {
                        String text = deltaFields.get("text");
                        if (text != null && text.length() > 0) {
                            InferenceChunk chunk = new InferenceChunk();
                            chunk.setType(InferenceChunk.DELTA);
                            chunk.setText(text);
                            emit(chunk, handle, listener);
                            InferenceChunk structured = structuredText.next(text);
                            if (structured != null) {
                                emit(structured, handle, listener);
                            }
                        }
                    } else if ("input_json_delta".equals(deltaType)) {
                        String callKey = key(root.get("index"));
                        ToolCallAccumulator accumulator = tools.get(callKey);
                        if (accumulator == null) {
                            accumulator = new ToolCallAccumulator();
                            accumulator.setIndex(root.get("index"));
                            tools.put(callKey, accumulator);
                            toolOrder.add(callKey);
                        }
                        // Partial JSON fragments must stay escaped until the call is complete.
                        String partial = deltaFields.get("partial_json");
                        accumulator.appendJson(partial);
                        if (partial != null && partial.length() > 0) {
                            emit(StructuredOutput.delta(StructuredOutput.TOOL_ARGUMENTS_SCHEMA,
                                    partial, deltaFields, DELTA_FIELDS), handle, listener);
                        }
                    }
                }
            } else if ("message_delta".equals(type)) {
                String delta = root.get("delta");
                if (delta != null && delta.length() > 0) {
                    String reason = Json.object(delta).get("stop_reason");
                    if (reason != null && reason.length() > 0) {
                        finish = reason;
                    }
                }
                emitUsage(root.get("usage"), handle, listener);
            } else if ("message_stop".equals(type)) {
                ToolCallEmitter.emit(tools, toolOrder, handle, listener);
                return finish;
            }
        }
        ToolCallEmitter.emit(tools, toolOrder, handle, listener);
        return finish;
    }

    private ProviderFailure streamFailure(Map<String, String> root) throws IOException {
        String errorJson = root.get("error");
        String code = "";
        if (errorJson != null && errorJson.startsWith("{")) {
            Map<String, String> fields = Json.object(errorJson);
            code = fields.get("type");
            if (code == null || code.length() == 0) {
                code = fields.get("code");
            }
        }
        // The provider message is never copied: it can contain prompt or key text.
        return new ProviderFailure(ProviderErrorKind.fromCode(code));
    }

    private String decodeJson(InputStream stream, HttpInferenceHandle handle,
                              StreamListener listener) throws IOException {
        Map<String, String> root = Json.object(
                ProviderHttp.limitedText(stream, 32 * 1024 * 1024));
        String content = root.get("content");
        if (content != null && content.startsWith("[")) {
            StructuredTextStream structuredText =
                    new StructuredTextStream(StructuredOutput.TEXT_SCHEMA);
            List<String> blocks = Json.elements(content);
            for (int index = 0; index < blocks.size(); index++) {
                Map<String, String> block = Json.object(blocks.get(index));
                if ("text".equals(block.get("type"))) {
                    String text = block.get("text");
                    if (text != null && text.length() > 0) {
                        InferenceChunk chunk = new InferenceChunk();
                        chunk.setType(InferenceChunk.DELTA);
                        chunk.setText(text);
                        emit(chunk, handle, listener);
                        InferenceChunk structured = structuredText.next(text);
                        if (structured != null) {
                            emit(structured, handle, listener);
                        }
                    }
                } else if ("tool_use".equals(block.get("type"))) {
                    ToolCallAccumulator accumulator = new ToolCallAccumulator();
                    accumulator.setIndex(block.get("id"));
                    accumulator.setIdentity(block.get("id"), block.get("name"));
                    String input = block.get("input");
                    if (input != null && input.startsWith("{")) {
                        String normalizedInput = Json.stringify(Json.object(input));
                        accumulator.appendJson(normalizedInput);
                        emit(StructuredOutput.delta(StructuredOutput.TOOL_ARGUMENTS_SCHEMA,
                                normalizedInput, block, TOOL_USE_FIELDS), handle, listener);
                    }
                    InferenceChunk chunk = new InferenceChunk();
                    chunk.setType(InferenceChunk.TOOL_CALL);
                    chunk.setToolCallJson(accumulator.toJson());
                    emit(chunk, handle, listener);
                }
            }
        }
        emitUsage(root.get("usage"), handle, listener);
        String reason = root.get("stop_reason");
        return reason == null ? "" : reason;
    }

    private void emitUsage(String usageJson, HttpInferenceHandle handle,
                           StreamListener listener) throws IOException {
        if (usageJson == null || usageJson.length() == 0) {
            return;
        }
        Map<String, String> fields = Json.object(usageJson);
        TokenUsage usage = new TokenUsage();
        usage.setPromptTokens(Json.number(fields.get("input_tokens"), 0));
        usage.setCompletionTokens(Json.number(fields.get("output_tokens"), 0));
        usage.setCachedTokens(Json.number(fields.get("cache_read_input_tokens"), 0));
        usage.setCacheCreationTokens(Json.number(fields.get("cache_creation_input_tokens"), 0));
        InferenceChunk chunk = new InferenceChunk();
        chunk.setType(InferenceChunk.USAGE);
        chunk.setUsage(usage);
        emit(chunk, handle, listener);
    }

    private String key(String index) {
        return index == null || index.length() == 0 ? "0" : index;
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
                String secret = ProviderHttp.secret(credentials, account);
                if (secret.length() == 0) {
                    throw new IOException("Anthropic account has no credential reference");
                }
                requestModels(account, secret);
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
                String secret = ProviderHttp.secret(credentials, account);
                if (secret.length() == 0) {
                    return ProviderHealth.unhealthy(
                            "Account has no credential reference", ProviderHttp.now());
                }
                requestModels(account, secret);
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
                String target = ProviderHttp.url(ProviderHttp.base(request, descriptor,
                        request.getAccount()), MESSAGES_PATH);
                String secret = ProviderHttp.secret(credentials, request.getAccount());
                HttpRequest.Builder builder = ProviderHttp.authorized(target, secret, "x-api-key")
                        .header("anthropic-version", VERSION)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(
                                requestBody(request, mediaNotes), StandardCharsets.UTF_8));
                HttpResponse<InputStream> response = ProviderHttp.send(builder.build());
                InputStream stream = response.body();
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
