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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Supplier;

/**
 * Native Google Gemini protocol.
 *
 * Uses {@code generateContent} for one-shot calls and
 * {@code streamGenerateContent?alt=sse} for streaming. Requests carry
 * {@code contents} with typed parts, {@code systemInstruction},
 * {@code functionDeclarations} and {@code generationConfig}. The API key is
 * sent through {@code x-goog-api-key} unless the profile metadata sets
 * {@code authHeader} to another header (for example {@code Authorization} on
 * Vertex AI). Safety blocks become a content-filter failure that never echoes
 * the prompt.
 */
public final class GeminiAdapter implements ProviderAdapter, ProviderHealthCheck {

    private static final String[] FUNCTION_CALL_FIELDS = {"name", "args"};

    private final ProviderDescriptor descriptor;
    private final CredentialStore credentials;
    private final String apiVersion;
    private final String authHeader;

    public GeminiAdapter(ProviderDescriptor provider, CredentialStore store) {
        if (provider == null || store == null) {
            throw new IllegalArgumentException("Provider descriptor and credential store are required");
        }
        this.descriptor = provider;
        this.credentials = store;
        String version = ProviderHttp.metadataField(provider.getMetadataJson(), "apiVersion");
        this.apiVersion = version.length() > 0 ? version : "v1beta";
        String header = ProviderHttp.metadataField(provider.getMetadataJson(), "authHeader");
        this.authHeader = header.length() > 0 ? header : "x-goog-api-key";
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
        HttpRequest request = ProviderHttp.authorized(target, secret, authHeader)
                .GET().build();
        HttpResponse<InputStream> response = ProviderHttp.send(request);
        try {
            if (response.statusCode() >= 400) {
                throw ProviderHttp.httpError(response.statusCode());
            }
            List<ModelDescriptor> models = ModelFactory.fromArray(
                    ProviderHttp.limitedText(response.body(), 32 * 1024 * 1024), descriptor, account);
            for (int index = 0; index < models.size(); index++) {
                ModelDescriptor model = models.get(index);
                model.setId(stripModelPrefix(model.getId()));
                String reportedName = Json.field(model.getMetadataJson(), "displayName");
                model.setDisplayName(reportedName.length() > 0 ? reportedName
                        : stripModelPrefix(model.getDisplayName()));
            }
            return models;
        } finally {
            response.body().close();
        }
    }

    private String stripModelPrefix(String value) {
        if (value != null && value.startsWith("models/")) {
            return value.substring("models/".length());
        }
        return value == null ? "" : value;
    }

    private String requestPath(InferenceRequest request) {
        String model = request.getModelId() == null ? "" : request.getModelId();
        if (model.startsWith("models/")) {
            model = model.substring("models/".length());
        }
        if (request.isStreaming()) {
            return "/" + apiVersion + "/models/" + model + ":streamGenerateContent?alt=sse";
        }
        return "/" + apiVersion + "/models/" + model + ":generateContent";
    }

    private String requestBody(InferenceRequest request, List<String> mediaNotes)
            throws IOException {
        StringWriter output = new StringWriter();
        JsonGenerator generator = Json.factory().createGenerator(output);
        try {
            generator.writeStartObject();
            writeSystemInstruction(generator, request);
            writeContents(generator, request, mediaNotes);
            String tools = request.getToolsJson();
            if (tools != null && tools.length() > 0) {
                writeTools(generator, tools);
            }
            writeGenerationConfig(generator, request);
            generator.writeEndObject();
        } finally {
            generator.close();
        }
        return output.toString();
    }

    private void writeSystemInstruction(JsonGenerator generator, InferenceRequest request)
            throws IOException {
        String system = request.getSystemInstruction();
        if (system != null && system.length() > 0) {
            generator.writeObjectFieldStart("systemInstruction");
            generator.writeArrayFieldStart("parts");
            generator.writeStartObject();
            generator.writeStringField("text", system);
            generator.writeEndObject();
            generator.writeEndArray();
            generator.writeEndObject();
        }
    }

    private void writeContents(JsonGenerator generator, InferenceRequest request,
            List<String> mediaNotes) throws IOException {
        generator.writeArrayFieldStart("contents");
        RequestMessage.MediaBudget mediaBudget = new RequestMessage.MediaBudget();
        List<RequestMessage> messages = request.getMessages();
        int index = 0;
        while (index < messages.size()) {
            String role = geminiRole(messages.get(index).getRole());
            int end = index + 1;
            while (end < messages.size()
                    && geminiRole(messages.get(end).getRole()).equals(role)) {
                end++;
            }
            generator.writeStartObject();
            generator.writeStringField("role", role);
            generator.writeArrayFieldStart("parts");
            for (int cursor = index; cursor < end; cursor++) {
                writeParts(generator, messages.get(cursor), mediaBudget, mediaNotes);
            }
            generator.writeEndArray();
            generator.writeEndObject();
            index = end;
        }
        generator.writeEndArray();
    }

    private void writeGenerationConfig(JsonGenerator generator, InferenceRequest request)
            throws IOException {
        generator.writeObjectFieldStart("generationConfig");
        generator.writeNumberField("temperature", request.getTemperature());
        if (request.getMaxTokens() > 0) {
            generator.writeNumberField("maxOutputTokens", request.getMaxTokens());
        }
        if (request.hasStructuredOutput()) {
            generator.writeStringField("responseMimeType", "application/json");
            if (request.hasResponseSchema()) {
                String schema = geminiSchema(request.getResponseSchemaJson());
                if (schema.length() > 0) {
                    generator.writeFieldName("responseSchema");
                    generator.writeRawValue(schema);
                }
            }
        }
        generator.writeEndObject();
    }

    private String geminiRole(String role) {
        if ("assistant".equals(role) || "model".equals(role)) {
            return "model";
        }
        return "user";
    }

    private void writeParts(JsonGenerator generator, RequestMessage message,
            RequestMessage.MediaBudget budget, List<String> notes) throws IOException {
        if ("tool".equals(message.getRole())) {
            for (int mediaIndex = 0; mediaIndex < message.getMediaParts().size();
                    mediaIndex++) {
                notes.add(RequestMessage.skippedNote(message.getMediaParts().get(mediaIndex),
                        "function responses carry text results only"));
            }
            generator.writeStartObject();
            generator.writeObjectFieldStart("functionResponse");
            String name = message.getToolName().length() > 0
                    ? message.getToolName() : "tool";
            generator.writeStringField("name", name);
            generator.writeObjectFieldStart("response");
            if (message.isToolError()) {
                generator.writeStringField("error", message.getContent());
            } else {
                generator.writeStringField("result", message.getContent());
            }
            generator.writeEndObject();
            generator.writeEndObject();
            generator.writeEndObject();
            return;
        }
        if (message.getContent() != null && message.getContent().length() > 0) {
            generator.writeStartObject();
            generator.writeStringField("text", message.getContent());
            generator.writeEndObject();
        }
        List<RequestMessage.MediaPart> accepted = RequestMessage.planMedia(
                message.getMediaParts(), RequestMessage.MEDIA_ALL, "gemini", budget, notes);
        for (int index = 0; index < accepted.size(); index++) {
            String note = writeMediaPart(generator, accepted.get(index));
            if (note.length() > 0) {
                notes.add(note);
            }
        }
        for (int index = 0; index < message.getToolCalls().size(); index++) {
            ToolCall call = message.getToolCalls().get(index);
            generator.writeStartObject();
            generator.writeObjectFieldStart("functionCall");
            generator.writeStringField("name", call.getName());
            generator.writeFieldName("args");
            generator.writeRawValue(asObject(call.getArguments()));
            generator.writeEndObject();
            generator.writeEndObject();
        }
    }

    private String writeMediaPart(JsonGenerator generator, RequestMessage.MediaPart part)
            throws IOException {
        if (RequestMessage.MediaPart.CODE.equals(part.getKind())) {
            generator.writeStartObject();
            generator.writeStringField("text", part.asText());
            generator.writeEndObject();
            return "";
        }
        generator.writeStartObject();
        if (part.hasData()) {
            generator.writeObjectFieldStart("inlineData");
            generator.writeStringField("mimeType", part.effectiveMediaType());
            generator.writeStringField("data", part.base64());
        } else {
            generator.writeObjectFieldStart("fileData");
            generator.writeStringField("mimeType", part.effectiveMediaType());
            generator.writeStringField("fileUri", part.getReference());
        }
        generator.writeEndObject();
        generator.writeEndObject();
        return "";
    }

    private String asObject(String arguments) {
        if (arguments != null && arguments.trim().startsWith("{")) {
            return arguments.trim();
        }
        return "{}";
    }

    private void writeTools(JsonGenerator generator, String toolsJson) throws IOException {
        List<String> entries = Json.elements(toolsJson);
        if (entries.size() == 0) {
            return;
        }
        generator.writeArrayFieldStart("tools");
        generator.writeStartObject();
        generator.writeArrayFieldStart("functionDeclarations");
        for (int index = 0; index < entries.size(); index++) {
            Map<String, String> tool = Json.object(entries.get(index));
            String function = tool.get("function");
            Map<String, String> fields = function != null && function.startsWith("{")
                    ? Json.object(function) : tool;
            String name = fields.get("name");
            if (name == null || name.length() == 0) {
                continue;
            }
            generator.writeStartObject();
            generator.writeStringField("name", name);
            String description = fields.get("description");
            if (description != null && description.length() > 0) {
                generator.writeStringField("description", description);
            }
            String parameters = fields.get("parameters");
            if (parameters != null && parameters.startsWith("{")) {
                String schema = geminiSchema(parameters);
                if (schema.length() > 0) {
                    generator.writeFieldName("parameters");
                    generator.writeRawValue(schema);
                }
            }
            generator.writeEndObject();
        }
        generator.writeEndArray();
        generator.writeEndObject();
        generator.writeEndArray();
    }

    /**
     * Keeps the JSON Schema keywords Gemini accepts and drops the rest.
     * Property names are preserved because they are not schema keywords.
     */
    static String geminiSchema(String schema) throws IOException {
        if (schema == null || !schema.startsWith("{")) {
            return "";
        }
        Map<String, String> fields = Json.object(schema);
        StringBuilder result = new StringBuilder();
        result.append('{');
        boolean first = true;
        first = appendFlexible(result, first, "type", fields.get("type"));
        first = appendQuoted(result, first, "description", fields.get("description"));
        first = appendQuoted(result, first, "format", fields.get("format"));
        first = appendRaw(result, first, "nullable", fields.get("nullable"));
        first = appendRaw(result, first, "enum", fields.get("enum"));
        first = appendRaw(result, first, "required", fields.get("required"));
        first = appendRaw(result, first, "minItems", fields.get("minItems"));
        first = appendRaw(result, first, "maxItems", fields.get("maxItems"));
        first = appendRaw(result, first, "minimum", fields.get("minimum"));
        first = appendRaw(result, first, "maximum", fields.get("maximum"));
        first = appendRaw(result, first, "propertyOrdering", fields.get("propertyOrdering"));
        String items = fields.get("items");
        if (items != null && items.startsWith("{")) {
            first = appendChild(result, first, "items", geminiSchema(items));
        }
        first = appendProperties(result, first, fields.get("properties"));
        first = appendAnyOf(result, first, fields.get("anyOf"));
        result.append('}');
        return result.toString();
    }

    private static boolean appendProperties(StringBuilder target, boolean first, String properties)
            throws IOException {
        if (properties == null || !properties.startsWith("{")) {
            return first;
        }
        Map<String, String> propertyFields = Json.object(properties);
        first = startField(target, first, "properties");
        target.append('{');
        boolean firstProperty = true;
        for (Map.Entry<String, String> entry : propertyFields.entrySet()) {
            String child = geminiSchema(entry.getValue());
            if (child.length() == 0) {
                continue;
            }
            if (!firstProperty) {
                target.append(',');
            }
            firstProperty = false;
            target.append(Json.quote(entry.getKey()));
            target.append(':');
            target.append(child);
        }
        target.append('}');
        return first;
    }

    private static boolean appendAnyOf(StringBuilder target, boolean first, String anyOf)
            throws IOException {
        if (anyOf == null || !anyOf.startsWith("[")) {
            return first;
        }
        List<String> variants = Json.elements(anyOf);
        StringBuilder children = new StringBuilder();
        for (int index = 0; index < variants.size(); index++) {
            String child = geminiSchema(variants.get(index));
            if (child.length() == 0) {
                continue;
            }
            if (children.length() > 0) {
                children.append(',');
            }
            children.append(child);
        }
        if (children.length() > 0) {
            return appendChild(target, first, "anyOf", "[" + children + "]");
        }
        return first;
    }

    private static boolean startField(StringBuilder target, boolean first, String name) {
        if (!first) {
            target.append(',');
        }
        target.append(Json.quote(name));
        target.append(':');
        return false;
    }

    private static boolean appendFlexible(StringBuilder target, boolean first, String name,
                                          String value) {
        if (value == null || value.length() == 0) {
            return first;
        }
        startField(target, first, name);
        if (value.startsWith("[") || value.startsWith("{")) {
            target.append(value);
        } else {
            target.append(Json.quote(value));
        }
        return false;
    }

    private static boolean appendQuoted(StringBuilder target, boolean first, String name,
                                        String value) {
        if (value == null || value.length() == 0) {
            return first;
        }
        startField(target, first, name);
        target.append(Json.quote(value));
        return false;
    }

    private static boolean appendRaw(StringBuilder target, boolean first, String name,
                                     String value) {
        if (value == null || value.length() == 0) {
            return first;
        }
        startField(target, first, name);
        target.append(value);
        return false;
    }

    private static boolean appendChild(StringBuilder target, boolean first, String name,
                                       String child) {
        if (child == null || child.length() == 0) {
            return first;
        }
        startField(target, first, name);
        target.append(child);
        return false;
    }

    private String decodeSse(InputStream stream, HttpInferenceHandle handle,
                             StreamListener listener) throws IOException {
        SseEventReader reader = new SseEventReader(stream);
        HashSet<String> emittedCalls = new HashSet<String>();
        StructuredTextStream structuredText = new StructuredTextStream(StructuredOutput.TEXT_SCHEMA);
        String finish = "";
        SseEvent event;
        while ((event = reader.nextEvent()) != null) {
            if (handle.isCancellationRequested()) {
                return finish;
            }
            String data = event.getData().trim();
            if (data.length() == 0 || "[DONE]".equals(data)) {
                continue;
            }
            Map<String, String> root = Json.object(data);
            checkError(root);
            String reason = decodePayload(root, handle, listener, emittedCalls, true, structuredText);
            if (reason.length() > 0) {
                finish = reason;
            }
        }
        return finish;
    }

    private String decodeJson(InputStream stream, HttpInferenceHandle handle,
                              StreamListener listener) throws IOException {
        Map<String, String> root = Json.object(
                ProviderHttp.limitedText(stream, 32 * 1024 * 1024));
        checkError(root);
        return decodePayload(root, handle, listener, new HashSet<String>(), false,
                new StructuredTextStream(StructuredOutput.TEXT_SCHEMA));
    }

    private void checkError(Map<String, String> root) throws IOException {
        String block = root.get("promptFeedback");
        if (block != null && block.startsWith("{")) {
            String reason = Json.object(block).get("blockReason");
            if (reason != null && reason.length() > 0) {
                throw new ProviderFailure(ProviderErrorKind.CONTENT_FILTER);
            }
        }
        String error = root.get("error");
        if (error != null && error.startsWith("{")) {
            Map<String, String> fields = Json.object(error);
            String status = fields.get("status");
            if (status == null || status.length() == 0) {
                status = fields.get("code");
            }
            throw new ProviderFailure(ProviderErrorKind.fromCode(status));
        }
    }

    private String decodePayload(Map<String, String> root, HttpInferenceHandle handle,
                                 StreamListener listener, HashSet<String> emittedCalls,
                                 boolean streaming, StructuredTextStream structuredText)
            throws IOException {
        emitUsage(root.get("usageMetadata"), handle, listener);
        String finish = "";
        String candidates = root.get("candidates");
        if (candidates == null || !candidates.startsWith("[")) {
            return finish;
        }
        List<String> entries = Json.elements(candidates);
        for (int index = 0; index < entries.size(); index++) {
            Map<String, String> candidate = Json.object(entries.get(index));
            String content = candidate.get("content");
            if (content != null && content.startsWith("{")) {
                String parts = Json.object(content).get("parts");
                if (parts != null && parts.startsWith("[")) {
                    List<String> partList = Json.elements(parts);
                    for (int partIndex = 0; partIndex < partList.size(); partIndex++) {
                        Map<String, String> part = Json.object(partList.get(partIndex));
                        String text = part.get("text");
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
                        String call = part.get("functionCall");
                        if (call != null && call.startsWith("{")) {
                            emitFunctionCall(Json.object(call), emittedCalls, handle, listener);
                        }
                    }
                }
            }
            String reason = candidate.get("finishReason");
            if (reason != null && reason.length() > 0) {
                finish = mapFinish(reason);
            }
        }
        return finish;
    }

    private void emitFunctionCall(Map<String, String> call, HashSet<String> emitted,
                                  HttpInferenceHandle handle, StreamListener listener)
            throws IOException {
        String name = call.get("name");
        String args = call.get("args");
        String arguments = args != null && args.startsWith("{") ? args : "{}";
        String key = (name == null ? "" : name) + "|" + arguments;
        if (emitted.contains(key)) {
            return;
        }
        emitted.add(key);
        Map<String, String> normalized = new HashMap<String, String>();
        normalized.put("index", Integer.toString(emitted.size() - 1));
        normalized.put("id", "");
        normalized.put("name", name == null ? "" : name);
        normalized.put("arguments", arguments);
        InferenceChunk structured = StructuredOutput.delta(StructuredOutput.TOOL_ARGUMENTS_SCHEMA,
                arguments, call, FUNCTION_CALL_FIELDS);
        emit(structured, handle, listener);
        InferenceChunk chunk = new InferenceChunk();
        chunk.setType(InferenceChunk.TOOL_CALL);
        chunk.setToolCallJson(Json.stringify(normalized));
        emit(chunk, handle, listener);
    }

    private String mapFinish(String reason) {
        if ("STOP".equals(reason)) {
            return "stop";
        }
        if ("MAX_TOKENS".equals(reason)) {
            return "length";
        }
        if ("SAFETY".equals(reason) || "RECITATION".equals(reason)
                || "BLOCKLIST".equals(reason) || "PROHIBITED_CONTENT".equals(reason)) {
            return "content_filter";
        }
        return reason.toLowerCase();
    }

    private void emitUsage(String usageJson, HttpInferenceHandle handle,
                           StreamListener listener) throws IOException {
        if (usageJson == null || !usageJson.startsWith("{")) {
            return;
        }
        Map<String, String> fields = Json.object(usageJson);
        TokenUsage usage = new TokenUsage();
        usage.setPromptTokens(Json.number(fields.get("promptTokenCount"), 0));
        usage.setCompletionTokens(Json.number(fields.get("candidatesTokenCount"), 0));
        usage.setCachedTokens(Json.number(fields.get("cachedContentTokenCount"), 0));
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
                        ProviderHttp.base(request, descriptor, request.getAccount()),
                        requestPath(request));
                String secret = ProviderHttp.secret(credentials, request.getAccount());
                HttpRequest call = ProviderHttp.authorized(target, secret, authHeader)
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
