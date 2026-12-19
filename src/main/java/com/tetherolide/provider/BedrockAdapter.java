package com.tetherolide.provider;

import com.fasterxml.jackson.core.JsonGenerator;
import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.domain.TokenUsage;
import com.tetherolide.provider.auth.AwsSignatureV4;
import com.tetherolide.provider.auth.AwsSigV4Config;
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
 * AWS Bedrock Converse protocol.
 *
 * <p>Posts to {@code /model/{modelId}/converse} or {@code /converse-stream} and
 * signs every request with AWS Signature Version 4 (service {@code bedrock}).
 * Credentials are resolved by reference from the credential store through the
 * profile's {@code aws-sigv4} metadata; the keys never enter a stored domain
 * object or an error message.
 *
 * <p>The streaming decoder reads named SSE events
 * ({@code messageStart}, {@code contentBlockDelta}, {@code messageStop},
 * {@code metadata}). Bedrock's live wire format is the binary AWS event stream;
 * a binary framing reader is not implemented here.
 */
public final class BedrockAdapter implements ProviderAdapter {

    private static final String SERVICE = "bedrock";
    private static final String DEFAULT_REGION = "us-east-1";
    private static final int MAX_RESPONSE_BYTES = 32 * 1024 * 1024;

    // shortcut: named SSE events are decoded; upgrade to the binary AWS event
    // stream framing if a live Bedrock endpoint sends application/vnd.amazon.eventstream.
    private static final String[] STREAM_ERRORS = {
        "internalServerException", "validationException", "throttlingException",
        "accessDeniedException", "modelStreamErrorException", "serviceUnavailableException",
        "modelTimeoutException", "resourceNotFoundException"
    };

    private final ProviderDescriptor descriptor;
    private final CredentialStore credentials;

    public BedrockAdapter(ProviderDescriptor provider, CredentialStore store) {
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
        ModelCapabilities capabilities = ModelFactory.conservative();
        return CompletableFuture.completedFuture(capabilities);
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

    private String requestPath(InferenceRequest request) throws IOException {
        String model = request.getModelId() == null ? "" : request.getModelId();
        if (model.length() == 0) {
            throw new IOException("Bedrock model id is required");
        }
        String action = request.isStreaming() ? "/converse-stream" : "/converse";
        return "/model/" + model + action;
    }

    private String requestBody(InferenceRequest request) throws IOException {
        StringWriter output = new StringWriter();
        JsonGenerator generator = Json.factory().createGenerator(output);
        try {
            generator.writeStartObject();
            writeSystem(generator, request);
            writeMessages(generator, request);
            writeInferenceConfig(generator, request);
            String tools = request.getToolsJson();
            if (tools != null && tools.length() > 0) {
                writeToolConfig(generator, tools);
            }
            generator.writeEndObject();
        } finally {
            generator.close();
        }
        return output.toString();
    }

    private void writeSystem(JsonGenerator generator, InferenceRequest request)
            throws IOException {
        String system = request.getSystemInstruction();
        String structuredInstruction = request.structuredInstruction();
        if (structuredInstruction.length() > 0) {
            // Converse has no native response format; toolChoice would force a tool
            // call rather than JSON text, so the request stays prompt-level.
            system = system == null || system.length() == 0
                    ? structuredInstruction : system + "\n\n" + structuredInstruction;
        }
        if (system != null && system.length() > 0) {
            generator.writeArrayFieldStart("system");
            generator.writeStartObject();
            generator.writeStringField("text", system);
            generator.writeEndObject();
            generator.writeEndArray();
        }
    }

    private void writeMessages(JsonGenerator generator, InferenceRequest request)
            throws IOException {
        generator.writeArrayFieldStart("messages");
        List<RequestMessage> messages = request.getMessages();
        int index = 0;
        while (index < messages.size()) {
            String role = bedrockRole(messages.get(index).getRole());
            int end = index + 1;
            while (end < messages.size()
                    && bedrockRole(messages.get(end).getRole()).equals(role)) {
                end++;
            }
            generator.writeStartObject();
            generator.writeStringField("role", role);
            generator.writeArrayFieldStart("content");
            for (int cursor = index; cursor < end; cursor++) {
                writeContent(generator, messages.get(cursor));
            }
            generator.writeEndArray();
            generator.writeEndObject();
            index = end;
        }
        generator.writeEndArray();
    }

    private void writeInferenceConfig(JsonGenerator generator, InferenceRequest request)
            throws IOException {
        generator.writeObjectFieldStart("inferenceConfig");
        int maxTokens = request.getMaxTokens() > 0 ? request.getMaxTokens() : 1024;
        generator.writeNumberField("maxTokens", maxTokens);
        double temperature = request.getTemperature();
        if (temperature < 0.0) {
            temperature = 0.0;
        }
        if (temperature > 1.0) {
            temperature = 1.0;
        }
        generator.writeNumberField("temperature", temperature);
        generator.writeEndObject();
    }

    private String bedrockRole(String role) {
        if ("assistant".equals(role) || "model".equals(role)) {
            return "assistant";
        }
        return "user";
    }

    private void writeContent(JsonGenerator generator, RequestMessage message) throws IOException {
        if ("tool".equals(message.getRole())) {
            generator.writeStartObject();
            generator.writeObjectFieldStart("toolResult");
            generator.writeStringField("toolUseId", message.getToolCallId());
            generator.writeArrayFieldStart("content");
            generator.writeStartObject();
            generator.writeStringField("text",
                    message.getContent() == null ? "" : message.getContent());
            generator.writeEndObject();
            generator.writeEndArray();
            if (message.isToolError()) {
                generator.writeStringField("status", "error");
            }
            generator.writeEndObject();
            generator.writeEndObject();
            return;
        }
        String content = message.getContent();
        if (content != null && content.length() > 0) {
            generator.writeStartObject();
            generator.writeStringField("text", content);
            generator.writeEndObject();
        }
        for (int index = 0; index < message.getToolCalls().size(); index++) {
            ToolCall call = message.getToolCalls().get(index);
            generator.writeStartObject();
            generator.writeObjectFieldStart("toolUse");
            generator.writeStringField("toolUseId", call.getId());
            generator.writeStringField("name", call.getName());
            generator.writeFieldName("input");
            generator.writeRawValue(asObject(call.getArguments()));
            generator.writeEndObject();
            generator.writeEndObject();
        }
    }

    private String asObject(String arguments) {
        if (arguments != null && arguments.trim().startsWith("{")) {
            return arguments.trim();
        }
        return "{}";
    }

    private void writeToolConfig(JsonGenerator generator, String toolsJson) throws IOException {
        List<String> entries = Json.elements(toolsJson);
        generator.writeObjectFieldStart("toolConfig");
        generator.writeArrayFieldStart("tools");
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
            generator.writeObjectFieldStart("toolSpec");
            generator.writeStringField("name", name);
            String description = fields.get("description");
            if (description != null && description.length() > 0) {
                generator.writeStringField("description", description);
            }
            generator.writeObjectFieldStart("inputSchema");
            generator.writeFieldName("json");
            String parameters = fields.get("parameters");
            if (parameters != null && parameters.startsWith("{")) {
                generator.writeRawValue(parameters);
            } else {
                generator.writeRawValue("{\"type\":\"object\"}");
            }
            generator.writeEndObject();
            generator.writeEndObject();
            generator.writeEndObject();
        }
        generator.writeEndArray();
        generator.writeEndObject();
    }

    private String decodeJson(InputStream stream, HttpInferenceHandle handle,
                              StreamListener listener) throws IOException {
        Map<String, String> root = Json.object(
                ProviderHttp.limitedText(stream, MAX_RESPONSE_BYTES));
        String errorType = streamErrorKey(root);
        if (errorType.length() > 0) {
            throw new ProviderFailure(errorKind(errorType));
        }
        String output = root.get("output");
        if (output != null && output.startsWith("{")) {
            String message = Json.object(output).get("message");
            if (message != null && message.startsWith("{")) {
                decodeContent(Json.object(message).get("content"), handle, listener);
            }
        }
        emitUsage(root.get("usage"), handle, listener);
        return mapStopReason(root.get("stopReason"));
    }

    private void decodeContent(String contentJson, HttpInferenceHandle handle,
                               StreamListener listener) throws IOException {
        if (contentJson == null || !contentJson.startsWith("[")) {
            return;
        }
        List<String> blocks = Json.elements(contentJson);
        for (int index = 0; index < blocks.size(); index++) {
            Map<String, String> block = Json.object(blocks.get(index));
            String text = block.get("text");
            if (text != null && text.length() > 0) {
                emitDelta(text, handle, listener);
            }
            String toolUse = block.get("toolUse");
            if (toolUse != null && toolUse.startsWith("{")) {
                Map<String, String> fields = Json.object(toolUse);
                ToolCallAccumulator accumulator = new ToolCallAccumulator();
                accumulator.setIndex(Integer.toString(index));
                accumulator.setIdentity(fields.get("toolUseId"), fields.get("name"));
                String input = fields.get("input");
                if (input != null && input.startsWith("{")) {
                    accumulator.appendJson(input);
                }
                InferenceChunk chunk = new InferenceChunk();
                chunk.setType(InferenceChunk.TOOL_CALL);
                chunk.setToolCallJson(accumulator.toJson());
                emit(chunk, handle, listener);
            }
        }
    }

    private String decodeSse(InputStream stream, HttpInferenceHandle handle,
                             StreamListener listener) throws IOException {
        SseEventReader reader = new SseEventReader(stream);
        HashMap<String, ToolCallAccumulator> tools = new HashMap<String, ToolCallAccumulator>();
        ArrayList<String> order = new ArrayList<String>();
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
            Map<String, String> root = Json.object(data);
            String errorType = streamErrorKey(root);
            if (errorType.length() > 0) {
                // Why: a Bedrock error message can echo the model input or a credential.
                throw new ProviderFailure(errorKind(errorType));
            }
            String blockStart = root.get("contentBlockStart");
            if (blockStart != null && blockStart.startsWith("{")) {
                startTool(Json.object(blockStart), tools, order);
            }
            String blockDelta = root.get("contentBlockDelta");
            if (blockDelta != null && blockDelta.startsWith("{")) {
                applyDelta(Json.object(blockDelta), tools, order, handle, listener);
            }
            String messageStop = root.get("messageStop");
            if (messageStop != null && messageStop.startsWith("{")) {
                String reason = Json.object(messageStop).get("stopReason");
                if (reason != null && reason.length() > 0) {
                    finish = mapStopReason(reason);
                }
                ToolCallEmitter.emit(tools, order, handle, listener);
                tools.clear();
                order.clear();
            }
            String metadata = root.get("metadata");
            if (metadata != null && metadata.startsWith("{")) {
                emitUsage(Json.object(metadata).get("usage"), handle, listener);
            }
        }
        ToolCallEmitter.emit(tools, order, handle, listener);
        return finish;
    }

    private void startTool(Map<String, String> event, HashMap<String, ToolCallAccumulator> tools,
                           ArrayList<String> order) throws IOException {
        String start = event.get("start");
        if (start == null || !start.startsWith("{")) {
            return;
        }
        String toolUse = Json.object(start).get("toolUse");
        if (toolUse == null || !toolUse.startsWith("{")) {
            return;
        }
        Map<String, String> fields = Json.object(toolUse);
        String key = key(event.get("contentBlockIndex"));
        ToolCallAccumulator accumulator = new ToolCallAccumulator();
        accumulator.setIndex(key);
        accumulator.setIdentity(fields.get("toolUseId"), fields.get("name"));
        tools.put(key, accumulator);
        order.add(key);
    }

    private void applyDelta(Map<String, String> event, HashMap<String, ToolCallAccumulator> tools,
                            ArrayList<String> order, HttpInferenceHandle handle,
                            StreamListener listener) throws IOException {
        String delta = event.get("delta");
        if (delta == null || !delta.startsWith("{")) {
            return;
        }
        Map<String, String> fields = Json.object(delta);
        String text = fields.get("text");
        if (text != null && text.length() > 0) {
            emitDelta(text, handle, listener);
        }
        String toolUse = fields.get("toolUse");
        if (toolUse != null && toolUse.startsWith("{")) {
            String input = Json.object(toolUse).get("input");
            String key = key(event.get("contentBlockIndex"));
            ToolCallAccumulator accumulator = tools.get(key);
            if (accumulator == null) {
                accumulator = new ToolCallAccumulator();
                accumulator.setIndex(key);
                tools.put(key, accumulator);
                order.add(key);
            }
            accumulator.appendJson(input);
        }
    }

    private String streamErrorKey(Map<String, String> root) throws IOException {
        for (int index = 0; index < STREAM_ERRORS.length; index++) {
            if (root.containsKey(STREAM_ERRORS[index])) {
                return STREAM_ERRORS[index];
            }
        }
        String error = root.get("error");
        if (error != null && error.startsWith("{")) {
            Map<String, String> fields = Json.object(error);
            String code = fields.get("code");
            if (code == null || code.length() == 0) {
                code = fields.get("type");
            }
            return code == null ? "" : code;
        }
        return "";
    }

    private ProviderErrorKind errorKind(String code) {
        if ("throttlingException".equals(code)) {
            return ProviderErrorKind.RATE_LIMIT;
        }
        if ("accessDeniedException".equals(code)) {
            return ProviderErrorKind.AUTH;
        }
        if ("validationException".equals(code) || "resourceNotFoundException".equals(code)) {
            return ProviderErrorKind.INVALID_REQUEST;
        }
        if ("internalServerException".equals(code) || "serviceUnavailableException".equals(code)
                || "modelTimeoutException".equals(code)
                || "modelStreamErrorException".equals(code)) {
            return ProviderErrorKind.UNAVAILABLE;
        }
        return ProviderErrorKind.fromCode(code);
    }

    private String mapStopReason(String reason) {
        if (reason == null || reason.length() == 0) {
            return "";
        }
        if ("end_turn".equals(reason) || "stop_sequence".equals(reason)) {
            return "stop";
        }
        if ("tool_use".equals(reason)) {
            return "tool_calls";
        }
        if ("max_tokens".equals(reason)) {
            return "length";
        }
        if ("content_filtered".equals(reason) || "guardrail_intervened".equals(reason)) {
            return "content_filter";
        }
        return reason;
    }

    private void emitUsage(String usageJson, HttpInferenceHandle handle,
                           StreamListener listener) throws IOException {
        if (usageJson == null || !usageJson.startsWith("{")) {
            return;
        }
        Map<String, String> fields = Json.object(usageJson);
        TokenUsage usage = new TokenUsage();
        usage.setPromptTokens(Json.number(fields.get("inputTokens"), 0));
        usage.setCompletionTokens(Json.number(fields.get("outputTokens"), 0));
        usage.setCachedTokens(Json.number(fields.get("cacheReadInputTokens"), 0));
        usage.setCacheCreationTokens(Json.number(fields.get("cacheWriteInputTokens"), 0));
        InferenceChunk chunk = new InferenceChunk();
        chunk.setType(InferenceChunk.USAGE);
        chunk.setUsage(usage);
        emit(chunk, handle, listener);
    }

    private void emitDelta(String text, HttpInferenceHandle handle, StreamListener listener) {
        InferenceChunk chunk = new InferenceChunk();
        chunk.setType(InferenceChunk.DELTA);
        chunk.setText(text);
        emit(chunk, handle, listener);
    }

    private void emit(InferenceChunk chunk, HttpInferenceHandle handle, StreamListener listener) {
        if (!handle.isCancellationRequested()) {
            listener.onChunk(chunk);
        }
    }

    private String key(String index) {
        return index == null || index.length() == 0 ? "0" : index;
    }

    private AwsSignatureV4 signer(ProviderAccount account) throws IOException {
        AwsSigV4Config config = AwsSigV4Config.fromMetadata(descriptor.getMetadataJson());
        if (!config.isEnabled()) {
            throw new IOException("Bedrock profile is not configured for AWS SigV4 signing");
        }
        String region = resolveRegion(config.getRegion(), account);
        String service = config.getService().length() > 0 ? config.getService() : SERVICE;
        if (region.equals(config.getRegion()) && service.equals(config.getService())) {
            return config.signer(credentials);
        }
        String accessKey = credential(config.getAccessKeyRef(), "access key");
        String secretKey = credential(config.getSecretKeyRef(), "secret key");
        String sessionToken = config.getSessionTokenRef().length() == 0
                ? "" : credential(config.getSessionTokenRef(), "session token");
        return new AwsSignatureV4(accessKey, secretKey, sessionToken, region, service);
    }

    private String resolveRegion(String configured, ProviderAccount account) {
        String endpoint = endpoint(account);
        String marker = "bedrock-runtime.";
        int start = endpoint.indexOf(marker);
        if (start >= 0) {
            int regionStart = start + marker.length();
            int regionEnd = endpoint.indexOf(".amazonaws.com", regionStart);
            if (regionEnd > regionStart) {
                return endpoint.substring(regionStart, regionEnd);
            }
        }
        return configured.length() > 0 ? configured : DEFAULT_REGION;
    }

    private String endpoint(ProviderAccount account) {
        if (account != null && account.getEndpoint() != null && account.getEndpoint().length() > 0) {
            return account.getEndpoint();
        }
        return descriptor.getBaseUrl() == null ? "" : descriptor.getBaseUrl();
    }

    private String credential(String reference, String label) throws IOException {
        if (reference.length() == 0) {
            throw new IOException("AWS SigV4 " + label + " reference is missing");
        }
        String value = credentials.read(reference);
        if (value == null || value.length() == 0) {
            throw new IOException("AWS SigV4 " + label + " is empty");
        }
        return value;
    }

    /** Lists foundation models through the signed control-plane endpoint. */
    private final class DiscoverSupplier implements Supplier<List<ModelDescriptor>> {

        private final ProviderAccount account;

        DiscoverSupplier(ProviderAccount value) {
            this.account = value;
        }

        public List<ModelDescriptor> get() {
            try {
                return discover();
            } catch (IOException error) {
                throw new CompletionException(error);
            }
        }

        private List<ModelDescriptor> discover() throws IOException {
            String base = ProviderHttp.base(null, descriptor, account);
            String target = ProviderHttp.url(controlPlane(base), "/foundation-models");
            AwsSignatureV4 signer = signer(account);
            HttpRequest.Builder builder = ProviderHttp.awsSigned(target, "GET", new byte[0],
                new HashMap<String, String>(), signer);
            builder.GET();
            HttpResponse<InputStream> response = ProviderHttp.send(builder.build());
            InputStream stream = response.body();
            try {
                if (response.statusCode() >= 400) {
                    throw ProviderHttp.httpError(response.statusCode());
                }
                return parseModels(ProviderHttp.limitedText(stream, MAX_RESPONSE_BYTES));
            } finally {
                stream.close();
            }
        }
    }

    /** The runtime host is bedrock-runtime.<region>; discovery lives on bedrock.<region>. */
    private static String controlPlane(String base) {
        int marker = base.indexOf("bedrock-runtime.");
        if (marker < 0) {
            return base;
        }
        return base.substring(0, marker) + "bedrock." + base.substring(marker + "bedrock-runtime.".length());
    }

    private List<ModelDescriptor> parseModels(String json) throws IOException {
        ArrayList<ModelDescriptor> models = new ArrayList<ModelDescriptor>();
        Map<String, String> root = Json.object(json);
        String summaries = root.get("modelSummaries");
        if (summaries == null || !summaries.startsWith("[")) {
            return models;
        }
        List<String> entries = Json.elements(summaries);
        for (int index = 0; index < entries.size(); index++) {
            Map<String, String> fields = Json.object(entries.get(index));
            String id = fields.get("modelId");
            if (id == null || id.length() == 0) {
                continue;
            }
            ModelDescriptor model = new ModelDescriptor();
            model.setId(id);
            String name = fields.get("modelName");
            model.setDisplayName(name == null || name.length() == 0 ? id : name);
            model.setProviderId(descriptor.getId());
            model.setCapabilities(ModelFactory.conservative());
            model.setMetadataJson(entries.get(index));
            models.add(model);
        }
        return models;
    }

    private final class ValidateSupplier implements Supplier<Void> {

        private final ProviderAccount account;

        ValidateSupplier(ProviderAccount value) {
            this.account = value;
        }

        public Void get() {
            try {
                ProviderHttp.base(null, descriptor, account);
                signer(account);
                return null; // why: the Void task has no value to return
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
                        ProviderHttp.base(request, descriptor, request.getAccount()),
                        requestPath(request));
                String body = requestBody(request);
                byte[] payload = body.getBytes(StandardCharsets.UTF_8);
                AwsSignatureV4 signer = signer(request.getAccount());
                HashMap<String, String> headers = new HashMap<String, String>();
                headers.put("content-type", "application/json");
                HttpRequest.Builder builder = ProviderHttp.awsSigned(
                        target, "POST", payload, headers, signer);
                builder.header("Content-Type", "application/json");
                builder.POST(HttpRequest.BodyPublishers.ofByteArray(payload));
                HttpResponse<InputStream> response = ProviderHttp.send(builder.build());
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
                    done.setFinishReason(finishReason);
                    emit(done, handle, listener);
                    listener.onComplete();
                }
            }
        }
    }
}
