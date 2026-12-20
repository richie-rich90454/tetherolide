package com.tetherolide.provider;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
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
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Supplier;

/**
 * Replicate prediction protocol.
 *
 * <p>A prediction is created with {@code POST /v1/predictions} (a version id or
 * an {@code owner/name} model plus an {@code input} object), then polled with a
 * bounded number of requests and bounded backoff until it reaches a terminal
 * state. When the request is streaming and the prediction exposes a stream URL,
 * the documented prediction event stream is read instead. Output is a string or
 * an array of strings; token counts are mapped only when the prediction reports
 * them. Cancellation issues {@code DELETE} on the prediction.</p>
 *
 * <p>The profile is a documented endpoint, not a verified integration: model
 * input schemas are arbitrary, so only a {@code prompt} input is sent.</p>
 */
public final class ReplicateAdapter implements ProviderAdapter, ProviderHealthCheck {

    private static final String DEFAULT_PREDICTIONS_PATH = "/v1/predictions";
    private static final int MAX_POLLS = 60;
    private static final long INITIAL_BACKOFF_MILLIS = 250L;
    private static final long MAX_BACKOFF_MILLIS = 2000L;
    private static final long POLL_DEADLINE_MILLIS = 120000L;
    private static final long CREATE_TIMEOUT_SECONDS = 90L;
    private static final long POLL_TIMEOUT_SECONDS = 30L;
    private static final long CANCEL_TIMEOUT_SECONDS = 10L;
    private static final int MAX_RESPONSE_BYTES = 8 * 1024 * 1024;
    private static final int MAX_MODELS_BYTES = 32 * 1024 * 1024;
    private static final int MAX_PROMPT_CHARS = 4 * 1024 * 1024;

    private static final String[] USAGE_INPUT = {
        "input_token_count", "prompt_tokens", "input_tokens", "tokens_in"
    };
    private static final String[] USAGE_OUTPUT = {
        "output_token_count", "completion_tokens", "output_tokens", "tokens_out"
    };

    private final ProviderDescriptor descriptor;
    private final CredentialStore credentials;
    private final String predictionsPath;

    public ReplicateAdapter(ProviderDescriptor provider, CredentialStore store) {
        if (provider == null || store == null) {
            throw new IllegalArgumentException("Provider descriptor and credential store are required");
        }
        this.descriptor = provider;
        this.credentials = store;
        String configured = ProviderHttp.metadataField(
                provider.getMetadataJson(), "predictionsPath");
        this.predictionsPath = configured.length() > 0 ? configured : DEFAULT_PREDICTIONS_PATH;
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
            return parseModels(ProviderHttp.limitedText(response.body(), MAX_MODELS_BYTES),
                    account);
        } finally {
            response.body().close();
        }
    }

    /**
     * Replicate lists models under {@code results}; the shared factory reads
     * {@code data} or {@code models}, so the array is wrapped before parsing.
     */
    private List<ModelDescriptor> parseModels(String body, ProviderAccount account)
            throws IOException {
        Map<String, String> root = Json.object(body);
        String results = root.get("results");
        if (results == null || results.length() == 0) {
            results = root.get("data");
        }
        if (results == null || results.length() == 0) {
            return new ArrayList<ModelDescriptor>();
        }
        String wrapped = "{\"data\":" + results + "}";
        List<ModelDescriptor> models = ModelFactory.fromArray(wrapped, descriptor, account);
        for (int index = 0; index < models.size(); index++) {
            ModelDescriptor model = models.get(index);
            String owner = Json.field(model.getMetadataJson(), "owner");
            if (owner.length() > 0 && model.getId().indexOf('/') < 0) {
                model.setId(owner + "/" + model.getId());
            }
        }
        return models;
    }

    private String prompt(InferenceRequest request) {
        StringBuilder text = new StringBuilder();
        String system = request.getSystemInstruction();
        if (system != null && system.length() > 0) {
            text.append("System: ").append(system).append('\n');
        }
        List<RequestMessage> messages = request.getMessages();
        for (int index = 0; index < messages.size(); index++) {
            RequestMessage message = messages.get(index);
            text.append(message.getRole()).append(": ").append(message.getContent()).append('\n');
            for (int callIndex = 0; callIndex < message.getToolCalls().size(); callIndex++) {
                ToolCall call = message.getToolCalls().get(callIndex);
                text.append("tool ").append(call.getName()).append(' ')
                        .append(call.getArguments()).append('\n');
            }
        }
        if (text.length() > MAX_PROMPT_CHARS) {
            text.setLength(MAX_PROMPT_CHARS);
        }
        return text.toString();
    }

    private String requestBody(InferenceRequest request) throws IOException {
        String modelId = request.getModelId() == null ? "" : request.getModelId().trim();
        if (modelId.length() == 0) {
            throw new IOException("Replicate needs a model id or version");
        }
        StringWriter output = new StringWriter();
        JsonGenerator generator = Json.factory().createGenerator(output);
        try {
            generator.writeStartObject();
            int colon = modelId.indexOf(':');
            if (colon >= 0) {
                generator.writeStringField("version", modelId.substring(colon + 1));
            } else if (modelId.indexOf('/') >= 0) {
                generator.writeStringField("model", modelId);
            } else {
                generator.writeStringField("version", modelId);
            }
            generator.writeObjectFieldStart("input");
            generator.writeStringField("prompt", prompt(request));
            generator.writeEndObject();
            generator.writeEndObject();
        } finally {
            generator.close();
        }
        return output.toString();
    }

    private String runPrediction(InferenceRequest request, String secret,
            HttpInferenceHandle handle, StreamListener listener, ExecuteJob job)
            throws IOException {
        String base = ProviderHttp.base(request, descriptor, request.getAccount());
        String target = ProviderHttp.url(base, predictionsPath);
        HttpRequest call = ProviderHttp.authorized(target, secret, "Authorization")
                .header("Content-Type", "application/json")
                .header("Prefer", "wait")
                .timeout(Duration.ofSeconds(CREATE_TIMEOUT_SECONDS))
                .POST(HttpRequest.BodyPublishers.ofString(requestBody(request),
                        StandardCharsets.UTF_8))
                .build();
        HttpResponse<InputStream> response = ProviderHttp.send(call);
        String current;
        try {
            if (response.statusCode() >= 400) {
                throw ProviderHttp.httpError(response.statusCode());
            }
            current = ProviderHttp.limitedText(response.body(), MAX_RESPONSE_BYTES);
        } finally {
            response.body().close();
        }
        job.remember(current, base);
        if (request.isStreaming()) {
            String streamUrl = JsonPath.resolve(current, "urls.stream");
            if (streamUrl.length() > 0 && streamUrl.startsWith(base)) {
                return streamPrediction(streamUrl, secret, handle, listener);
            }
        }
        return pollUntilTerminal(current, base, secret, handle, listener, job);
    }

    private String pollUntilTerminal(String created, String base, String secret,
            HttpInferenceHandle handle, StreamListener listener, ExecuteJob job)
            throws IOException {
        String current = created;
        String status = JsonPath.resolve(current, "status");
        long backoff = INITIAL_BACKOFF_MILLIS;
        long deadline = System.currentTimeMillis() + POLL_DEADLINE_MILLIS;
        int polls = 0;
        while (!isTerminal(status)) {
            if (handle.isCancellationRequested()) {
                return "";
            }
            if (polls >= MAX_POLLS || System.currentTimeMillis() > deadline) {
                throw new ProviderFailure(ProviderErrorKind.UNAVAILABLE);
            }
            try {
                Thread.sleep(backoff);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return "";
            }
            backoff = Math.min(backoff * 2, MAX_BACKOFF_MILLIS);
            polls++;
            String getUrl = JsonPath.resolve(current, "urls.get");
            if (getUrl.length() == 0) {
                getUrl = ProviderHttp.url(base, predictionsPath + "/"
                        + JsonPath.resolve(current, "id"));
            }
            HttpRequest call = ProviderHttp.authorized(getUrl, secret, "Authorization")
                    .timeout(Duration.ofSeconds(POLL_TIMEOUT_SECONDS))
                    .GET().build();
            HttpResponse<InputStream> response = ProviderHttp.send(call);
            try {
                if (response.statusCode() >= 400) {
                    throw ProviderHttp.httpError(response.statusCode());
                }
                current = ProviderHttp.limitedText(response.body(), MAX_RESPONSE_BYTES);
            } finally {
                response.body().close();
            }
            job.remember(current, base);
            status = JsonPath.resolve(current, "status");
        }
        return finishPrediction(current, handle, listener);
    }

    private String finishPrediction(String prediction, HttpInferenceHandle handle,
            StreamListener listener) throws IOException {
        String status = JsonPath.resolve(prediction, "status");
        if ("failed".equals(status)) {
            String error = JsonPath.resolve(prediction, "error");
            throw new ProviderFailure(ProviderErrorKind.fromCode(error));
        }
        if ("canceled".equals(status) || "cancelled".equals(status)) {
            if (handle.isCancellationRequested()) {
                return "";
            }
            throw new ProviderFailure(ProviderErrorKind.UNKNOWN);
        }
        String text = outputText(JsonPath.resolve(prediction, "output"));
        emitText(text, handle, listener);
        emitUsage(JsonPath.resolve(prediction, "metrics"), handle, listener);
        return status;
    }

    private String streamPrediction(String streamUrl, String secret,
            HttpInferenceHandle handle, StreamListener listener) throws IOException {
        HttpRequest call = ProviderHttp.authorized(streamUrl, secret, "Authorization")
                .timeout(Duration.ofSeconds(POLL_TIMEOUT_SECONDS))
                .header("Accept", "text/event-stream")
                .GET().build();
        HttpResponse<InputStream> response = ProviderHttp.send(call);
        InputStream stream = response.body();
        handle.setResponseStream(stream);
        try {
            if (response.statusCode() >= 400) {
                throw ProviderHttp.httpError(response.statusCode());
            }
            SseEventReader reader = new SseEventReader(stream);
            SseEvent event;
            while ((event = reader.nextEvent()) != null) {
                if (handle.isCancellationRequested()) {
                    break;
                }
                String type = event.getType();
                String data = event.getData().trim();
                if ("done".equals(type)) {
                    emitUsage(JsonPath.resolve(data, "metrics"), handle, listener);
                    break;
                }
                if ("error".equals(type)) {
                    throw new ProviderFailure(ProviderErrorKind.UNKNOWN);
                }
                if (data.length() > 0) {
                    emitText(outputText(data), handle, listener);
                }
            }
            return "succeeded";
        } finally {
            handle.clearResponseStream(stream);
            stream.close();
        }
    }

    /**
     * Normalizes a prediction output: a string, an array of strings (joined in
     * order, as text models stream token pieces), or an object with a text field.
     * Non-text values are ignored instead of being stringified.
     */
    private static String outputText(String outputJson) throws IOException {
        if (outputJson == null) {
            return "";
        }
        String trimmed = outputJson.trim();
        if (trimmed.length() == 0) {
            return "";
        }
        if (trimmed.charAt(0) == '{') {
            Map<String, String> fields = Json.object(trimmed);
            String text = fields.get("text");
            return text == null ? "" : text;
        }
        JsonParser parser = Json.factory().createParser(trimmed);
        try {
            JsonToken token = parser.nextToken();
            if (token == JsonToken.VALUE_STRING) {
                return parser.getText();
            }
            if (token != JsonToken.START_ARRAY) {
                return "";
            }
            StringBuilder text = new StringBuilder();
            token = parser.nextToken();
            while (token != null && token != JsonToken.END_ARRAY) {
                if (token == JsonToken.VALUE_STRING) {
                    text.append(parser.getText());
                } else if (token == JsonToken.START_OBJECT || token == JsonToken.START_ARRAY) {
                    parser.skipChildren();
                }
                token = parser.nextToken();
            }
            return text.toString();
        } finally {
            parser.close();
        }
    }

    private static void emitText(String text, HttpInferenceHandle handle,
            StreamListener listener) {
        if (text == null || text.length() == 0 || handle.isCancellationRequested()) {
            return;
        }
        InferenceChunk chunk = new InferenceChunk();
        chunk.setType(InferenceChunk.DELTA);
        chunk.setText(text);
        listener.onChunk(chunk);
    }

    private static void emitUsage(String metricsJson, HttpInferenceHandle handle,
            StreamListener listener) throws IOException {
        if (metricsJson == null || !metricsJson.startsWith("{")) {
            return;
        }
        Map<String, String> metrics = Json.object(metricsJson);
        long input = firstNumber(metrics, USAGE_INPUT);
        long output = firstNumber(metrics, USAGE_OUTPUT);
        if (input <= 0 && output <= 0) {
            return;
        }
        TokenUsage usage = new TokenUsage();
        usage.setPromptTokens(input);
        usage.setCompletionTokens(output);
        InferenceChunk chunk = new InferenceChunk();
        chunk.setType(InferenceChunk.USAGE);
        chunk.setUsage(usage);
        if (!handle.isCancellationRequested()) {
            listener.onChunk(chunk);
        }
    }

    private static long firstNumber(Map<String, String> fields, String[] names) {
        for (int index = 0; index < names.length; index++) {
            String value = fields.get(names[index]);
            if (value != null && value.length() > 0) {
                return Json.number(value, 0);
            }
        }
        return 0;
    }

    private static boolean isTerminal(String status) {
        return "succeeded".equals(status) || "failed".equals(status)
                || "canceled".equals(status) || "cancelled".equals(status);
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
        private String predictionId = "";
        private String cancelUrl = "";
        private String finishReason = "";

        ExecuteJob(HttpInferenceHandle value, InferenceRequest inference, StreamListener output) {
            this.handle = value;
            this.request = inference;
            this.listener = output;
        }

        void remember(String predictionJson, String base) throws IOException {
            String id = JsonPath.resolve(predictionJson, "id");
            if (id.length() > 0) {
                this.predictionId = id;
            }
            String cancel = JsonPath.resolve(predictionJson, "urls.cancel");
            if (cancel.length() > 0 && cancel.startsWith(base)) {
                this.cancelUrl = cancel;
            }
        }

        private void cancelPrediction(String secret) {
            if (predictionId.length() == 0) {
                return;
            }
            boolean interrupted = Thread.interrupted();
            try {
                String target = cancelUrl;
                if (target.length() == 0) {
                    target = ProviderHttp.url(ProviderHttp.base(request, descriptor,
                            request.getAccount()), predictionsPath + "/" + predictionId);
                }
                HttpRequest call = ProviderHttp.authorized(target, secret, "Authorization")
                        .timeout(Duration.ofSeconds(CANCEL_TIMEOUT_SECONDS))
                        .DELETE().build();
                HttpResponse<InputStream> response = ProviderHttp.send(call);
                response.body().close();
            } catch (IOException ignored) {
                // why: cancellation is best effort; the prediction may already be gone
            } finally {
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }

        public void run() {
            boolean succeeded = false;
            String secret = "";
            try {
                secret = ProviderHttp.secret(credentials, request.getAccount());
                finishReason = runPrediction(request, secret, handle, listener, this);
                succeeded = true;
            } catch (Throwable error) {
                if (!handle.isCancellationRequested()) {
                    handle.markFailed(error);
                    listener.onError(error);
                }
            } finally {
                if (handle.isCancellationRequested()) {
                    cancelPrediction(secret);
                }
                handle.markDone();
                if (succeeded && !handle.isCancellationRequested()) {
                    InferenceChunk done = new InferenceChunk();
                    done.setType(InferenceChunk.DONE);
                    done.setFinishReason(finishReason);
                    listener.onChunk(done);
                    listener.onComplete();
                }
            }
        }
    }
}
