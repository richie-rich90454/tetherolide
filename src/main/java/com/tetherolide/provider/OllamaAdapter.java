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

/** Ollama native chat protocol with newline-delimited JSON streaming. */
public final class OllamaAdapter implements ProviderAdapter, ProviderHealthCheck {

    private static final String TAGS_PATH = "/api/tags";
    private static final String CHAT_PATH = "/api/chat";
    private static final String[] FUNCTION_FIELDS = {"name", "arguments"};

    private final ProviderDescriptor descriptor;
    private final CredentialStore credentials;

    public OllamaAdapter(ProviderDescriptor provider, CredentialStore store) {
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
        String target = ProviderHttp.url(ProviderHttp.base(null, descriptor, account), TAGS_PATH);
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
            writeMessages(generator, request, mediaNotes);
            String system = request.getSystemInstruction();
            if (system != null && system.length() > 0) {
                generator.writeStringField("system", system);
            }
            String tools = request.getToolsJson();
            if (tools != null && tools.length() > 0) {
                generator.writeFieldName("tools");
                generator.writeRawValue(tools);
            }
            writeFormat(generator, request);
            writeOptions(generator, request);
            generator.writeBooleanField("stream", request.isStreaming());
            generator.writeEndObject();
        } finally {
            generator.close();
        }
        return output.toString();
    }

    private void writeMessages(JsonGenerator generator, InferenceRequest request,
            List<String> mediaNotes) throws IOException {
        generator.writeArrayFieldStart("messages");
        RequestMessage.MediaBudget mediaBudget = new RequestMessage.MediaBudget();
        List<RequestMessage> messages = request.getMessages();
        for (int index = 0; index < messages.size(); index++) {
            RequestMessage message = messages.get(index);
            generator.writeStartObject();
            generator.writeStringField("role", message.getRole());
            generator.writeStringField("content", message.getContent());
            writeImages(generator, message, mediaBudget, mediaNotes);
            writeToolCalls(generator, message);
            if ("tool".equals(message.getRole())) {
                if (message.getToolName().length() > 0) {
                    generator.writeStringField("name", message.getToolName());
                }
            }
            generator.writeEndObject();
        }
        generator.writeEndArray();
    }

    private void writeToolCalls(JsonGenerator generator, RequestMessage message)
            throws IOException {
        if (message.getToolCalls().size() == 0) {
            return;
        }
        generator.writeArrayFieldStart("tool_calls");
        for (int callIndex = 0; callIndex < message.getToolCalls().size(); callIndex++) {
            ToolCall call = message.getToolCalls().get(callIndex);
            generator.writeStartObject();
            generator.writeStringField("id", call.getId());
            generator.writeObjectFieldStart("function");
            generator.writeStringField("name", call.getName());
            generator.writeFieldName("arguments");
            generator.writeRawValue(call.getArguments());
            generator.writeEndObject();
            generator.writeEndObject();
        }
        generator.writeEndArray();
    }

    private void writeFormat(JsonGenerator generator, InferenceRequest request) throws IOException {
        if (request.hasResponseSchema()) {
            generator.writeFieldName("format");
            generator.writeRawValue(request.getResponseSchemaJson());
        } else if (request.hasStructuredOutput()) {
            generator.writeStringField("format", "json");
        }
    }

    private void writeOptions(JsonGenerator generator, InferenceRequest request)
            throws IOException {
        generator.writeObjectFieldStart("options");
        generator.writeNumberField("temperature", request.getTemperature());
        if (request.getMaxTokens() > 0) {
            generator.writeNumberField("num_predict", request.getMaxTokens());
        }
        generator.writeEndObject();
    }

    /** Ollama carries images only, as base64 strings next to the text content. */
    private void writeImages(JsonGenerator generator, RequestMessage message,
            RequestMessage.MediaBudget budget, List<String> notes) throws IOException {
        List<RequestMessage.MediaPart> accepted = RequestMessage.planMedia(
                message.getMediaParts(), RequestMessage.MEDIA_IMAGE, "ollama", budget, notes);
        ArrayList<RequestMessage.MediaPart> images = new ArrayList<RequestMessage.MediaPart>();
        for (int index = 0; index < accepted.size(); index++) {
            RequestMessage.MediaPart part = accepted.get(index);
            if (part.hasData()) {
                images.add(part);
            } else {
                notes.add(RequestMessage.skippedNote(part,
                        "ollama images need inline data"));
            }
        }
        if (images.size() == 0) {
            return;
        }
        generator.writeArrayFieldStart("images");
        for (int index = 0; index < images.size(); index++) {
            generator.writeString(images.get(index).base64());
        }
        generator.writeEndArray();
    }

    private String decodeNdjson(InputStream stream, HttpInferenceHandle handle,
                                StreamListener listener) throws IOException {
        BoundedLineReader lines = new BoundedLineReader(stream);
        StructuredTextStream structuredText = new StructuredTextStream(StructuredOutput.TEXT_SCHEMA);
        String finish = "";
        String line;
        while ((line = lines.readLine()) != null) {
            if (handle.isCancellationRequested()) {
                return finish;
            }
            if (line.trim().length() == 0) {
                continue;
            }
            Map<String, String> root = Json.object(line);
            String message = root.get("message");
            if (message != null && message.length() > 0) {
                Map<String, String> fields = Json.object(message);
                String content = fields.get("content");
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
                String toolCalls = fields.get("tool_calls");
                if (toolCalls != null && toolCalls.startsWith("[")) {
                    List<String> calls = Json.elements(toolCalls);
                    for (int index = 0; index < calls.size(); index++) {
                        Map<String, String> call = Json.object(calls.get(index));
                        String function = call.get("function");
                        if (function != null && function.startsWith("{")) {
                            Map<String, String> functionFields = Json.object(function);
                            HashMap<String, String> normalized = new HashMap<String, String>();
                            normalized.put("name", functionFields.get("name"));
                            normalized.put("arguments", functionFields.get("arguments"));
                            String arguments = functionFields.get("arguments");
                            if (arguments != null && arguments.length() > 0) {
                                emit(StructuredOutput.delta(
                                        StructuredOutput.TOOL_ARGUMENTS_SCHEMA, arguments,
                                        functionFields, FUNCTION_FIELDS), handle, listener);
                            }
                            InferenceChunk chunk = new InferenceChunk();
                            chunk.setType(InferenceChunk.TOOL_CALL);
                            chunk.setToolCallJson(Json.stringify(normalized));
                            emit(chunk, handle, listener);
                        }
                    }
                }
            }
            if ("true".equalsIgnoreCase(root.get("done"))) {
                emitUsage(root, handle, listener);
                String reason = root.get("done_reason");
                return reason == null ? "" : reason;
            }
        }
        return finish;
    }

    private void emitUsage(Map<String, String> fields, HttpInferenceHandle handle,
                           StreamListener listener) {
        TokenUsage usage = new TokenUsage();
        usage.setPromptTokens(Json.number(fields.get("prompt_eval_count"), 0));
        usage.setCompletionTokens(Json.number(fields.get("eval_count"), 0));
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
                String target = ProviderHttp.url(ProviderHttp.base(request, descriptor,
                        request.getAccount()), CHAT_PATH);
                String secret = ProviderHttp.secret(credentials, request.getAccount());
                HttpRequest.Builder builder = ProviderHttp.authorized(target, secret, "Authorization")
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(
                                requestBody(request, mediaNotes), StandardCharsets.UTF_8));
                HttpResponse<InputStream> response = ProviderHttp.send(builder.build());
                InputStream stream = response.body();
                handle.setResponseStream(stream);
                try {
                    if (response.statusCode() >= 400) {
                        throw ProviderHttp.httpError(response.statusCode());
                    }
                    finishReason = decodeNdjson(stream, handle, listener);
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
