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

/**
 * OpenAI Responses API protocol.
 *
 * Requests are sent to {@code /v1/responses} (overridable through the
 * {@code responsesPath} profile metadata) as input items with an optional
 * {@code instructions} system prompt. Streaming uses the Responses SSE events:
 * {@code response.output_text.delta} for text,
 * {@code response.function_call_arguments.delta} for tool arguments and
 * {@code response.completed} for usage.
 */
public final class OpenAiResponsesAdapter implements ProviderAdapter, ProviderHealthCheck {

    private static final String[] FUNCTION_CALL_FIELDS = {"type", "item_id", "output_index",
            "delta", "item", "id", "call_id", "name", "arguments"};

    private final ProviderDescriptor descriptor;
    private final CredentialStore credentials;
    private final String responsesPath;

    public OpenAiResponsesAdapter(ProviderDescriptor provider, CredentialStore store) {
        if (provider == null || store == null) {
            throw new IllegalArgumentException("Provider descriptor and credential store are required");
        }
        this.descriptor = provider;
        this.credentials = store;
        String configured = ProviderHttp.metadataField(provider.getMetadataJson(), "responsesPath");
        this.responsesPath = configured.length() > 0 ? configured : "/v1/responses";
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
            String system = request.getSystemInstruction();
            if (system != null && system.length() > 0) {
                generator.writeStringField("instructions", system);
            }
            generator.writeArrayFieldStart("input");
            RequestMessage.MediaBudget mediaBudget = new RequestMessage.MediaBudget();
            List<RequestMessage> messages = request.getMessages();
            for (int index = 0; index < messages.size(); index++) {
                writeInputItem(generator, messages.get(index), mediaBudget, mediaNotes);
            }
            generator.writeEndArray();
            String tools = request.getToolsJson();
            if (tools != null && tools.length() > 0) {
                String converted = responsesTools(tools);
                if (converted.length() > 0) {
                    generator.writeFieldName("tools");
                    generator.writeRawValue(converted);
                }
            }
            writeTextFormat(generator, request);
            generator.writeNumberField("temperature", request.getTemperature());
            if (request.getMaxTokens() > 0) {
                generator.writeNumberField("max_output_tokens", request.getMaxTokens());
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

    private void writeTextFormat(JsonGenerator generator, InferenceRequest request)
            throws IOException {
        InferenceRequest.ResponseFormat format = request.getResponseFormat();
        if (format == InferenceRequest.ResponseFormat.NONE) {
            return;
        }
        generator.writeObjectFieldStart("text");
        generator.writeObjectFieldStart("format");
        if (request.hasResponseSchema()) {
            generator.writeStringField("type", "json_schema");
            generator.writeStringField("name", request.responseSchemaName());
            generator.writeFieldName("schema");
            generator.writeRawValue(request.getResponseSchemaJson());
        } else {
            generator.writeStringField("type", "json_object");
        }
        generator.writeEndObject();
        generator.writeEndObject();
    }

    private void writeInputItem(JsonGenerator generator, RequestMessage message,
            RequestMessage.MediaBudget budget, List<String> notes) throws IOException {
        String role = message.getRole();
        if ("tool".equals(role)) {
            for (int index = 0; index < message.getMediaParts().size(); index++) {
                notes.add(RequestMessage.skippedNote(message.getMediaParts().get(index),
                        "function call outputs carry text only"));
            }
            generator.writeStartObject();
            generator.writeStringField("type", "function_call_output");
            generator.writeStringField("call_id", message.getToolCallId());
            generator.writeStringField("output", message.getContent());
            generator.writeEndObject();
            return;
        }
        List<RequestMessage.MediaPart> accepted = RequestMessage.planMedia(
                message.getMediaParts(),
                RequestMessage.MEDIA_IMAGE | RequestMessage.MEDIA_DOCUMENT
                        | RequestMessage.MEDIA_CODE,
                "responses", budget, notes);
        boolean hasContent = message.getContent() != null && message.getContent().length() > 0;
        if (hasContent || accepted.size() > 0) {
            generator.writeStartObject();
            generator.writeStringField("role", "assistant".equals(role) ? "assistant" : role);
            generator.writeArrayFieldStart("content");
            if (hasContent) {
                generator.writeStartObject();
                generator.writeStringField("type",
                        "assistant".equals(role) ? "output_text" : "input_text");
                generator.writeStringField("text", message.getContent());
                generator.writeEndObject();
            }
            for (int index = 0; index < accepted.size(); index++) {
                String note = writeResponsesPart(generator, accepted.get(index));
                if (note.length() > 0) {
                    notes.add(note);
                }
            }
            generator.writeEndArray();
            generator.writeEndObject();
        }
        for (int index = 0; index < message.getToolCalls().size(); index++) {
            ToolCall call = message.getToolCalls().get(index);
            generator.writeStartObject();
            generator.writeStringField("type", "function_call");
            generator.writeStringField("call_id", call.getId());
            generator.writeStringField("name", call.getName());
            generator.writeStringField("arguments", call.getArguments());
            generator.writeEndObject();
        }
    }

    private String writeResponsesPart(JsonGenerator generator, RequestMessage.MediaPart part)
            throws IOException {
        String kind = part.getKind();
        if (RequestMessage.MediaPart.CODE.equals(kind)) {
            generator.writeStartObject();
            generator.writeStringField("type", "input_text");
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
            generator.writeStringField("type", "input_image");
            generator.writeStringField("image_url", url);
            generator.writeEndObject();
            return "";
        }
        if (RequestMessage.MediaPart.DOCUMENT.equals(kind)) {
            if (part.hasData()) {
                generator.writeStartObject();
                generator.writeStringField("type", "input_file");
                generator.writeStringField("filename", part.displayName());
                generator.writeStringField("file_data", part.base64());
                generator.writeEndObject();
                return "";
            }
            if (part.isUrlReference()) {
                generator.writeStartObject();
                generator.writeStringField("type", "input_file");
                generator.writeStringField("filename", part.displayName());
                generator.writeStringField("file_url", part.getReference());
                generator.writeEndObject();
                return "";
            }
            return RequestMessage.skippedNote(part,
                    "document needs inline data or a URL reference");
        }
        return RequestMessage.skippedNote(part,
                "responses has no " + kind + " content item");
    }

    /**
     * Converts the OpenAI chat tool shape
     * {@code {"type":"function","function":{...}}} to the flat Responses shape.
     */
    private String responsesTools(String toolsJson) throws IOException {
        List<String> entries = Json.elements(toolsJson);
        StringWriter output = new StringWriter();
        JsonGenerator generator = Json.factory().createGenerator(output);
        try {
            generator.writeStartArray();
            for (int index = 0; index < entries.size(); index++) {
                Map<String, String> tool = Json.object(entries.get(index));
                String function = tool.get("function");
                if (function != null && function.startsWith("{")) {
                    Map<String, String> fields = Json.object(function);
                    generator.writeStartObject();
                    generator.writeStringField("type", "function");
                    generator.writeStringField("name", first(fields.get("name")));
                    String description = first(fields.get("description"));
                    if (description.length() > 0) {
                        generator.writeStringField("description", description);
                    }
                    String parameters = fields.get("parameters");
                    if (parameters != null && parameters.startsWith("{")) {
                        generator.writeFieldName("parameters");
                        generator.writeRawValue(parameters);
                    }
                    generator.writeEndObject();
                } else if (first(tool.get("name")).length() > 0) {
                    generator.writeRawValue(entries.get(index));
                }
            }
            generator.writeEndArray();
        } finally {
            generator.close();
        }
        return output.toString();
    }

    private String decodeSse(InputStream stream, HttpInferenceHandle handle,
                             StreamListener listener) throws IOException {
        SseEventReader reader = new SseEventReader(stream);
        HashMap<String, ToolCallAccumulator> tools = new HashMap<String, ToolCallAccumulator>();
        ArrayList<String> toolOrder = new ArrayList<String>();
        HashMap<String, Boolean> emitted = new HashMap<String, Boolean>();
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
                break;
            }
            Map<String, String> root = Json.object(data);
            String type = first(root.get("type"));
            if (type.length() == 0) {
                type = event.getType();
            }
            if ("error".equals(type)) {
                throw failure(root.get("error"));
            }
            if ("response.failed".equals(type)) {
                Map<String, String> response = objectOrNull(root.get("response"));
                throw failure(response == null ? root.get("error") : response.get("error"));
            }
            if ("response.output_text.delta".equals(type)) {
                String delta = root.get("delta");
                if (delta != null && delta.length() > 0) {
                    InferenceChunk chunk = new InferenceChunk();
                    chunk.setType(InferenceChunk.DELTA);
                    chunk.setText(delta);
                    emit(chunk, handle, listener);
                    InferenceChunk structured = structuredText.next(delta);
                    if (structured != null) {
                        emit(structured, handle, listener);
                    }
                }
            } else if ("response.output_item.added".equals(type)) {
                Map<String, String> item = objectOrNull(root.get("item"));
                if (item != null && "function_call".equals(item.get("type"))) {
                    String key = itemKey(root, item);
                    ToolCallAccumulator accumulator = new ToolCallAccumulator();
                    accumulator.setIndex(key);
                    accumulator.setIdentity(first(item.get("call_id"), item.get("id")),
                            item.get("name"));
                    accumulator.appendJson(item.get("arguments"));
                    tools.put(key, accumulator);
                    toolOrder.add(key);
                    emitArguments(item.get("arguments"), item, handle, listener);
                }
            } else if ("response.function_call_arguments.delta".equals(type)) {
                String key = first(root.get("item_id"), root.get("output_index"));
                ToolCallAccumulator accumulator = tools.get(key);
                if (accumulator == null) {
                    accumulator = new ToolCallAccumulator();
                    accumulator.setIndex(key);
                    tools.put(key, accumulator);
                    toolOrder.add(key);
                }
                String fragment = root.get("delta");
                accumulator.appendJson(fragment);
                emitArguments(fragment, root, handle, listener);
            } else if ("response.function_call_arguments.done".equals(type)) {
                String key = first(root.get("item_id"), root.get("output_index"));
                ToolCallAccumulator accumulator = tools.get(key);
                if (accumulator != null && !Boolean.TRUE.equals(emitted.get(key))) {
                    emitToolCall(accumulator, handle, listener);
                    emitted.put(key, Boolean.TRUE);
                }
            } else if ("response.output_item.done".equals(type)) {
                Map<String, String> item = objectOrNull(root.get("item"));
                if (item != null && "function_call".equals(item.get("type"))) {
                    String key = itemKey(root, item);
                    if (!Boolean.TRUE.equals(emitted.get(key))) {
                        ToolCallAccumulator accumulator = tools.get(key);
                        if (accumulator == null) {
                            accumulator = new ToolCallAccumulator();
                            accumulator.setIndex(key);
                            accumulator.setIdentity(first(item.get("call_id"), item.get("id")),
                                    item.get("name"));
                            accumulator.appendJson(item.get("arguments"));
                        }
                        emitToolCall(accumulator, handle, listener);
                        emitted.put(key, Boolean.TRUE);
                    }
                }
            } else if ("response.completed".equals(type)) {
                Map<String, String> response = objectOrNull(root.get("response"));
                if (response != null) {
                    emitUsage(response.get("usage"), handle, listener);
                    finish = finishReason(response);
                }
            } else if ("response.incomplete".equals(type)) {
                Map<String, String> response = objectOrNull(root.get("response"));
                if (response != null) {
                    emitUsage(response.get("usage"), handle, listener);
                    finish = finishReason(response);
                }
            }
        }
        for (int index = 0; index < toolOrder.size(); index++) {
            String key = toolOrder.get(index);
            if (!Boolean.TRUE.equals(emitted.get(key))) {
                ToolCallAccumulator accumulator = tools.get(key);
                if (accumulator != null && !handle.isCancellationRequested()) {
                    emitToolCall(accumulator, handle, listener);
                }
            }
        }
        return finish;
    }

    private String decodeJson(InputStream stream, HttpInferenceHandle handle,
                              StreamListener listener) throws IOException {
        Map<String, String> root = Json.object(
                ProviderHttp.limitedText(stream, 32 * 1024 * 1024));
        String error = root.get("error");
        if (error != null && error.startsWith("{")) {
            throw failure(error);
        }
        String output = root.get("output");
        if (output != null && output.startsWith("[")) {
            List<String> items = Json.elements(output);
            for (int index = 0; index < items.size(); index++) {
                Map<String, String> item = Json.object(items.get(index));
                String type = item.get("type");
                if ("message".equals(type)) {
                    String content = item.get("content");
                    if (content != null && content.startsWith("[")) {
                        List<String> blocks = Json.elements(content);
                        for (int blockIndex = 0; blockIndex < blocks.size(); blockIndex++) {
                            Map<String, String> block = Json.object(blocks.get(blockIndex));
                            String text = block.get("text");
                            if (text != null && text.length() > 0
                                    && ("output_text".equals(block.get("type"))
                                        || "text".equals(block.get("type")))) {
                                InferenceChunk chunk = new InferenceChunk();
                                chunk.setType(InferenceChunk.DELTA);
                                chunk.setText(text);
                                emit(chunk, handle, listener);
                            }
                        }
                    }
                } else if ("function_call".equals(type)) {
                    ToolCallAccumulator accumulator = new ToolCallAccumulator();
                    accumulator.setIndex(first(item.get("call_id"), item.get("id")));
                    accumulator.setIdentity(first(item.get("call_id"), item.get("id")),
                            item.get("name"));
                    accumulator.appendJson(item.get("arguments"));
                    emitArguments(item.get("arguments"), item, handle, listener);
                    emitToolCall(accumulator, handle, listener);
                }
            }
        }
        emitUsage(root.get("usage"), handle, listener);
        return finishReason(root);
    }

    private String itemKey(Map<String, String> root, Map<String, String> item) {
        return first(root.get("item_id"), item.get("id"), item.get("call_id"),
                root.get("output_index"));
    }

    /** Emits a structured fragment for tool arguments without re-parsing them. */
    private void emitArguments(String arguments, Map<String, String> source,
                               HttpInferenceHandle handle, StreamListener listener) {
        if (arguments == null || arguments.length() == 0) {
            return;
        }
        emit(StructuredOutput.delta(StructuredOutput.TOOL_ARGUMENTS_SCHEMA, arguments,
                source, FUNCTION_CALL_FIELDS), handle, listener);
    }

    private void emitToolCall(ToolCallAccumulator accumulator, HttpInferenceHandle handle,
                              StreamListener listener) {
        InferenceChunk chunk = new InferenceChunk();
        chunk.setType(InferenceChunk.TOOL_CALL);
        chunk.setToolCallJson(accumulator.toJson());
        emit(chunk, handle, listener);
    }

    private String finishReason(Map<String, String> response) throws IOException {
        String status = first(response.get("status"));
        String incomplete = response.get("incomplete_details");
        if (incomplete != null && incomplete.startsWith("{")) {
            String reason = Json.object(incomplete).get("reason");
            if ("max_output_tokens".equals(reason)) {
                return "length";
            }
            if ("content_filter".equals(reason)) {
                return "content_filter";
            }
            if (reason != null && reason.length() > 0) {
                return reason;
            }
        }
        if ("completed".equals(status)) {
            return "stop";
        }
        return status;
    }

    private void emitUsage(String usageJson, HttpInferenceHandle handle,
                           StreamListener listener) throws IOException {
        if (usageJson == null || !usageJson.startsWith("{")) {
            return;
        }
        Map<String, String> fields = Json.object(usageJson);
        TokenUsage usage = new TokenUsage();
        usage.setPromptTokens(Json.number(fields.get("input_tokens"), 0));
        usage.setCompletionTokens(Json.number(fields.get("output_tokens"), 0));
        String details = fields.get("input_tokens_details");
        if (details != null && details.startsWith("{")) {
            usage.setCachedTokens(Json.number(Json.object(details).get("cached_tokens"), 0));
        }
        InferenceChunk chunk = new InferenceChunk();
        chunk.setType(InferenceChunk.USAGE);
        chunk.setUsage(usage);
        emit(chunk, handle, listener);
    }

    private ProviderFailure failure(String errorJson) throws IOException {
        String code = "";
        String type = "";
        if (errorJson != null && errorJson.startsWith("{")) {
            Map<String, String> fields = Json.object(errorJson);
            code = first(fields.get("code"));
            type = first(fields.get("type"));
        }
        ProviderErrorKind kind = ProviderErrorKind.fromCode(
                code.length() > 0 ? code : type);
        // Why: provider error text can echo the prompt or a credential.
        return new ProviderFailure(kind);
    }

    private Map<String, String> objectOrNull(String json) throws IOException {
        if (json == null || !json.startsWith("{")) {
            return null; // why: a non-object value has no map
        }
        return Json.object(json);
    }

    private void emit(InferenceChunk chunk, HttpInferenceHandle handle, StreamListener listener) {
        if (!handle.isCancellationRequested()) {
            listener.onChunk(chunk);
        }
    }

    private static String first(String... values) {
        for (int index = 0; index < values.length; index++) {
            String value = values[index];
            if (value != null && value.length() > 0) {
                return value;
            }
        }
        return "";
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
                        ProviderHttp.base(request, descriptor, request.getAccount()), responsesPath);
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
