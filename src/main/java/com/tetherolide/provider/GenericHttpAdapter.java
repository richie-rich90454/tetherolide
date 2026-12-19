package com.tetherolide.provider;

import com.fasterxml.jackson.core.JsonGenerator;
import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.domain.TokenUsage;
import com.tetherolide.security.CredentialStore;
import java.io.ByteArrayInputStream;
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
 * Declarative generic HTTP protocol.
 *
 * The provider profile metadata fully describes the exchange. There is no
 * silent success: a missing or mismatched mapping fails with a clear message.
 *
 * <pre>
 * {
 *   "chatPath": "/v1/chat/completions",
 *   "requestTemplate": "{\"model\":${model},\"messages\":${messages},"
 *       + "\"tools\":${tools},\"stream\":${stream}}",
 *   "responseType": "sse",
 *   "wsPath": "/v1/stream",
 *   "wsTimeoutMillis": 120000,
 *   "fields": {
 *     "text": "choices.0.message.content",
 *     "textDelta": "choices.0.delta.content",
 *     "toolCall": "choices.0.delta.tool_calls",
 *     "toolCallIndex": "index",
 *     "toolCallId": "id",
 *     "toolCallName": "function.name",
 *     "toolCallArguments": "function.arguments",
 *     "usagePrompt": "usage.prompt_tokens",
 *     "usageCompletion": "usage.completion_tokens",
 *     "usageCached": "usage.prompt_tokens_details.cached_tokens",
 *     "finish": "choices.0.finish_reason",
 *     "error": "error.message",
 *     "errorCode": "error.code"
 *   }
 * }
 * </pre>
 *
 * Placeholders: {@code ${model}} (JSON string), {@code ${messages}},
 * {@code ${system}} (JSON string), {@code ${tools}}, {@code ${temperature}},
 * {@code ${maxTokens}}, {@code ${stream}}, {@code ${responseFormat}} and
 * {@code ${media}} (an array of
 * bounded media descriptors with type, mediaType, name and base64 data or a
 * reference). Paths are dot-separated; a
 * numeric segment indexes an array. When {@code wsPath} is set, streaming uses
 * a bounded WebSocket instead of an HTTP response body.
 */
public final class GenericHttpAdapter implements ProviderAdapter, ProviderHealthCheck {

    private static final long DEFAULT_WS_TIMEOUT = 120000L;

    private final ProviderDescriptor descriptor;
    private final CredentialStore credentials;
    private final String chatPath;
    private final String requestTemplate;
    private final String responseType;
    private final Map<String, String> fields;
    private final String configurationError;
    private final String wsPath;
    private final long wsTimeoutMillis;

    public GenericHttpAdapter(ProviderDescriptor provider, CredentialStore store) {
        if (provider == null || store == null) {
            throw new IllegalArgumentException("Provider descriptor and credential store are required");
        }
        this.descriptor = provider;
        this.credentials = store;
        String metadata = provider.getMetadataJson();
        String configuredChat = ProviderHttp.metadataField(metadata, "chatPath");
        this.chatPath = configuredChat.length() > 0 ? configuredChat : "/v1/chat/completions";
        this.requestTemplate = ProviderHttp.metadataField(metadata, "requestTemplate");
        this.responseType = ProviderHttp.metadataField(metadata, "responseType");
        this.wsPath = ProviderHttp.metadataField(metadata, "wsPath");
        this.wsTimeoutMillis = Json.number(
                ProviderHttp.metadataField(metadata, "wsTimeoutMillis"), DEFAULT_WS_TIMEOUT);
        Map<String, String> parsed = new HashMap<String, String>();
        String error = "";
        String fieldsJson = ProviderHttp.metadataField(metadata, "fields");
        if (fieldsJson.length() > 0) {
            try {
                parsed.putAll(Json.object(fieldsJson));
            } catch (IOException malformed) {
                error = "generic-http field mapping is malformed";
            }
        }
        this.fields = parsed;
        this.configurationError = validateConfiguration(error);
    }

    private String validateConfiguration(String existingError) {
        if (existingError.length() > 0) {
            return existingError;
        }
        if (requestTemplate.length() == 0) {
            return "generic-http profile is missing requestTemplate";
        }
        if (!"json".equals(responseType) && !"sse".equals(responseType)) {
            return "generic-http profile must set responseType to json or sse";
        }
        if (field("text").length() == 0 && field("textDelta").length() == 0
                && field("structured").length() == 0) {
            return "generic-http profile is missing a text, textDelta or structured field mapping";
        }
        if (field("toolCall").length() > 0
                && (field("toolCallName").length() == 0
                    || field("toolCallArguments").length() == 0)) {
            return "generic-http toolCall mapping requires toolCallName and toolCallArguments";
        }
        return "";
    }

    private String field(String name) {
        String value = fields.get(name);
        return value == null ? "" : value;
    }

    /** First path segment of every configured mapping, used to spot unknown fields. */
    private String[] mappedTopLevelFields() {
        ArrayList<String> names = new ArrayList<String>();
        for (String path : fields.values()) {
            if (path == null || path.length() == 0) {
                continue;
            }
            int dot = path.indexOf('.');
            String head = dot < 0 ? path : path.substring(0, dot);
            if (!names.contains(head)) {
                names.add(head);
            }
        }
        return names.toArray(new String[names.size()]);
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
        if (configurationError.length() > 0) {
            throw new IOException(configurationError);
        }
        RequestMessage.MediaBudget mediaBudget = new RequestMessage.MediaBudget();
        if (hasMedia(request) && requestTemplate.indexOf("${media}") < 0) {
            mediaNotes.add("media parts were skipped: the request template has no ${media} placeholder");
        }
        StringBuilder output = new StringBuilder();
        int index = 0;
        while (index < requestTemplate.length()) {
            int start = requestTemplate.indexOf("${", index);
            if (start < 0) {
                output.append(requestTemplate.substring(index));
                break;
            }
            output.append(requestTemplate.substring(index, start));
            int end = requestTemplate.indexOf('}', start + 2);
            if (end < 0) {
                throw new IOException("generic-http request template has an unterminated placeholder");
            }
            output.append(placeholder(requestTemplate.substring(start + 2, end), request,
                    mediaBudget, mediaNotes));
            index = end + 1;
        }
        return output.toString();
    }

    private boolean hasMedia(InferenceRequest request) {
        List<RequestMessage> messages = request.getMessages();
        for (int index = 0; index < messages.size(); index++) {
            if (messages.get(index).getMediaParts().size() > 0) {
                return true;
            }
        }
        return false;
    }

    private String placeholder(String name, InferenceRequest request,
            RequestMessage.MediaBudget budget, List<String> notes) throws IOException {
        if ("model".equals(name)) {
            return Json.quote(request.getModelId());
        }
        if ("messages".equals(name)) {
            return messagesJson(request);
        }
        if ("media".equals(name)) {
            return mediaJson(request, budget, notes);
        }
        if ("system".equals(name)) {
            return Json.quote(request.getSystemInstruction());
        }
        if ("tools".equals(name)) {
            String tools = request.getToolsJson();
            return tools == null || tools.length() == 0 ? "[]" : tools;
        }
        if ("temperature".equals(name)) {
            return Double.toString(request.getTemperature());
        }
        if ("maxTokens".equals(name)) {
            return Integer.toString(request.getMaxTokens());
        }
        if ("stream".equals(name)) {
            return request.isStreaming() ? "true" : "false";
        }
        if ("responseFormat".equals(name)) {
            return responseFormatJson(request);
        }
        throw new IOException("generic-http request template uses unsupported placeholder: " + name);
    }

    /**
     * Declarative response-format value for the {@code ${responseFormat}}
     * placeholder: {@code null} when nothing was requested, otherwise the
     * OpenAI-shaped object the profile's template can place anywhere.
     */
    private String responseFormatJson(InferenceRequest request) throws IOException {
        if (!request.hasStructuredOutput()) {
            return "null";
        }
        StringWriter output = new StringWriter();
        JsonGenerator generator = Json.factory().createGenerator(output);
        try {
            generator.writeStartObject();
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
        } finally {
            generator.close();
        }
        return output.toString();
    }

    private String messagesJson(InferenceRequest request) throws IOException {
        StringWriter output = new StringWriter();
        JsonGenerator generator = Json.factory().createGenerator(output);
        try {
            generator.writeStartArray();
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
        } finally {
            generator.close();
        }
        return output.toString();
    }

    /**
     * Declarative media channel: an array of bounded media descriptors. A profile
     * opts in by placing {@code ${media}} in its request template.
     */
    private String mediaJson(InferenceRequest request, RequestMessage.MediaBudget budget,
            List<String> notes) throws IOException {
        StringWriter output = new StringWriter();
        JsonGenerator generator = Json.factory().createGenerator(output);
        try {
            generator.writeStartArray();
            List<RequestMessage> messages = request.getMessages();
            for (int messageIndex = 0; messageIndex < messages.size(); messageIndex++) {
                List<RequestMessage.MediaPart> accepted = RequestMessage.planMedia(
                        messages.get(messageIndex).getMediaParts(),
                        RequestMessage.MEDIA_ALL, "generic-http", budget, notes);
                for (int index = 0; index < accepted.size(); index++) {
                    RequestMessage.MediaPart part = accepted.get(index);
                    generator.writeStartObject();
                    generator.writeNumberField("messageIndex", messageIndex);
                    generator.writeStringField("type", part.getKind());
                    generator.writeStringField("mediaType", part.effectiveMediaType());
                    generator.writeStringField("name", part.displayName());
                    if (part.hasData()) {
                        generator.writeStringField("data", part.base64());
                        generator.writeStringField("dataUrl", part.dataUrl());
                    }
                    if (part.hasReference()) {
                        generator.writeStringField("reference", part.getReference());
                    }
                    generator.writeEndObject();
                }
            }
            generator.writeEndArray();
        } finally {
            generator.close();
        }
        return output.toString();
    }

    private String webSocketUrl(InferenceRequest request) throws IOException {
        String base = ProviderHttp.base(request, descriptor, request.getAccount());
        String prefix;
        if (base.startsWith("https://")) {
            prefix = "wss://" + base.substring("https://".length());
        } else if (base.startsWith("http://")) {
            prefix = "ws://" + base.substring("http://".length());
        } else {
            throw new IOException("WebSocket base URL must start with http:// or https://");
        }
        while (prefix.endsWith("/")) {
            prefix = prefix.substring(0, prefix.length() - 1);
        }
        String suffix = wsPath.startsWith("/") ? wsPath : "/" + wsPath;
        return prefix + suffix;
    }

    private String runHttp(String body, InferenceRequest request, String secret,
                           HttpInferenceHandle handle, StreamListener listener) throws IOException {
        String target = ProviderHttp.url(
                ProviderHttp.base(request, descriptor, request.getAccount()), chatPath);
        HttpRequest call = ProviderHttp.authorized(target, secret, "Authorization")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        HttpResponse<InputStream> response = ProviderHttp.send(call);
        InputStream stream = response.body();
        handle.setResponseStream(stream);
        try {
            if (response.statusCode() >= 400) {
                throw ProviderHttp.httpError(response.statusCode());
            }
            if ("sse".equals(responseType)) {
                return decodeSse(stream, handle, listener);
            }
            return decodeJson(stream, handle, listener);
        } finally {
            handle.clearResponseStream(stream);
            stream.close();
        }
    }

    private String decodeJson(InputStream stream, HttpInferenceHandle handle,
                              StreamListener listener) throws IOException {
        String payload = ProviderHttp.limitedText(stream, 32 * 1024 * 1024);
        PayloadDecoder decoder = new PayloadDecoder(handle, listener);
        boolean matched = decoder.consume(payload, false);
        decoder.flushTools();
        if (!matched) {
            throw new IOException("generic-http response did not match the configured field mapping");
        }
        return decoder.finish;
    }

    private String decodeSse(InputStream stream, HttpInferenceHandle handle,
                             StreamListener listener) throws IOException {
        SseEventReader reader = new SseEventReader(stream);
        PayloadDecoder decoder = new PayloadDecoder(handle, listener);
        boolean matched = false;
        SseEvent event;
        while ((event = reader.nextEvent()) != null) {
            if (handle.isCancellationRequested()) {
                break;
            }
            String data = event.getData().trim();
            if (data.length() == 0) {
                continue;
            }
            if ("[DONE]".equals(data)) {
                break;
            }
            matched = decoder.consume(data, true) || matched;
        }
        decoder.flushTools();
        if (!matched) {
            throw new IOException("generic-http response did not match the configured field mapping");
        }
        return decoder.finish;
    }

    private String runWebSocket(String body, InferenceRequest request, HttpInferenceHandle handle,
                                StreamListener listener) throws IOException {
        WebSocketTransport transport = WebSocketTransport.connect(
                webSocketUrl(request), wsTimeoutMillis);
        try {
            transport.sendText(body, wsTimeoutMillis);
            PayloadDecoder decoder = new PayloadDecoder(handle, listener);
            boolean matched = false;
            while (!handle.isCancellationRequested()) {
                String message = transport.nextMessage(wsTimeoutMillis);
                if (message == null) {
                    break;
                }
                String trimmed = message.trim();
                if (trimmed.length() == 0) {
                    continue;
                }
                if ("[DONE]".equals(trimmed)) {
                    break;
                }
                if (trimmed.indexOf("data:") >= 0) {
                    SseEventReader reader = new SseEventReader(new ByteArrayInputStream(
                            trimmed.getBytes(StandardCharsets.UTF_8)));
                    SseEvent event;
                    while ((event = reader.nextEvent()) != null) {
                        String data = event.getData().trim();
                        if (data.length() == 0 || "[DONE]".equals(data)) {
                            continue;
                        }
                        matched = decoder.consume(data, true) || matched;
                    }
                } else {
                    matched = decoder.consume(trimmed, true) || matched;
                }
                if (decoder.finish.length() > 0) {
                    break;
                }
            }
            decoder.flushTools();
            if (!matched) {
                throw new IOException(
                        "generic-http response did not match the configured field mapping");
            }
            return decoder.finish;
        } finally {
            transport.close();
        }
    }

    /** Applies the declarative field map to one JSON payload. */
    private final class PayloadDecoder {

        private final HttpInferenceHandle handle;
        private final StreamListener listener;
        private final HashMap<String, ToolCallAccumulator> tools =
                new HashMap<String, ToolCallAccumulator>();
        private final ArrayList<String> toolOrder = new ArrayList<String>();
        private String finish = "";

        PayloadDecoder(HttpInferenceHandle handleValue, StreamListener listenerValue) {
            this.handle = handleValue;
            this.listener = listenerValue;
        }

        boolean consume(String payload, boolean sse) throws IOException {
            boolean matched = false;
            String errorValue = JsonPath.resolve(payload, field("error"));
            if (errorValue.length() > 0) {
                String code = JsonPath.resolve(payload, field("errorCode"));
                throw new ProviderFailure(ProviderErrorKind.fromCode(code));
            }
            String textPath = sse && field("textDelta").length() > 0
                    ? field("textDelta") : field("text");
            String text = JsonPath.resolve(payload, textPath);
            if (text.length() > 0) {
                if (text.startsWith("{") || text.startsWith("[")) {
                    throw new IOException(
                            "generic-http text mapping resolved to a non-text value");
                }
                InferenceChunk chunk = new InferenceChunk();
                chunk.setType(InferenceChunk.DELTA);
                chunk.setText(text);
                emit(chunk);
                matched = true;
            }
            if (field("toolCall").length() > 0) {
                matched = consumeTools(payload) || matched;
            }
            String structured = JsonPath.resolve(payload, field("structured"));
            if (structured.length() > 0) {
                String schemaId = field("structuredSchema");
                if (schemaId.length() == 0) {
                    schemaId = StructuredOutput.TEXT_SCHEMA;
                }
                InferenceChunk chunk = StructuredOutput.delta(schemaId, structured);
                StructuredOutput.preserveUnknown(chunk, Json.object(payload),
                        mappedTopLevelFields());
                emit(chunk);
                matched = true;
            }
            matched = consumeUsage(payload) || matched;
            String reason = JsonPath.resolve(payload, field("finish"));
            if (reason.length() > 0) {
                finish = reason;
                matched = true;
            }
            return matched;
        }

        private boolean consumeTools(String payload) throws IOException {
            String callsJson = JsonPath.resolve(payload, field("toolCall"));
            if (callsJson.length() == 0) {
                return false;
            }
            if (!callsJson.startsWith("[")) {
                throw new IOException(
                        "generic-http toolCall mapping did not resolve to an array");
            }
            List<String> calls = Json.elements(callsJson);
            for (int index = 0; index < calls.size(); index++) {
                String call = calls.get(index);
                String id = JsonPath.resolve(call, field("toolCallId"));
                String name = JsonPath.resolve(call, field("toolCallName"));
                String arguments = JsonPath.resolve(call, field("toolCallArguments"));
                if (name.length() == 0 && arguments.length() == 0) {
                    continue;
                }
                String reportedIndex = JsonPath.resolve(call, field("toolCallIndex"));
                String key = reportedIndex.length() > 0 ? reportedIndex
                        : (id.length() > 0 ? id : name + "-" + index);
                ToolCallAccumulator accumulator = tools.get(key);
                if (accumulator == null) {
                    if (name.length() == 0) {
                        throw new IOException("generic-http tool call is missing a name");
                    }
                    accumulator = new ToolCallAccumulator();
                    accumulator.setIndex(reportedIndex.length() > 0
                            ? reportedIndex : Integer.toString(index));
                    tools.put(key, accumulator);
                    toolOrder.add(key);
                }
                accumulator.setIdentity(id, name);
                accumulator.appendJson(arguments);
                if (arguments.length() > 0) {
                    emit(StructuredOutput.delta(StructuredOutput.TOOL_ARGUMENTS_SCHEMA, arguments));
                }
            }
            return calls.size() > 0;
        }

        private boolean consumeUsage(String payload) throws IOException {
            String prompt = JsonPath.resolve(payload, field("usagePrompt"));
            String completion = JsonPath.resolve(payload, field("usageCompletion"));
            String cached = JsonPath.resolve(payload, field("usageCached"));
            if (prompt.length() == 0 && completion.length() == 0 && cached.length() == 0) {
                return false;
            }
            TokenUsage usage = new TokenUsage();
            usage.setPromptTokens(Json.number(prompt, 0));
            usage.setCompletionTokens(Json.number(completion, 0));
            usage.setCachedTokens(Json.number(cached, 0));
            InferenceChunk chunk = new InferenceChunk();
            chunk.setType(InferenceChunk.USAGE);
            chunk.setUsage(usage);
            emit(chunk);
            return true;
        }

        void flushTools() {
            for (int index = 0; index < toolOrder.size(); index++) {
                ToolCallAccumulator accumulator = tools.get(toolOrder.get(index));
                if (accumulator == null || handle.isCancellationRequested()) {
                    continue;
                }
                InferenceChunk chunk = new InferenceChunk();
                chunk.setType(InferenceChunk.TOOL_CALL);
                chunk.setToolCallJson(accumulator.toJson());
                emit(chunk);
            }
        }

        private void emit(InferenceChunk chunk) {
            if (!handle.isCancellationRequested()) {
                listener.onChunk(chunk);
            }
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
                String secret = ProviderHttp.secret(credentials, request.getAccount());
                String body = requestBody(request, mediaNotes);
                if (wsPath.length() > 0) {
                    finishReason = runWebSocket(body, request, handle, listener);
                } else {
                    finishReason = runHttp(body, request, secret, handle, listener);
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
                    listener.onChunk(done);
                    listener.onComplete();
                }
            }
        }
    }
}
