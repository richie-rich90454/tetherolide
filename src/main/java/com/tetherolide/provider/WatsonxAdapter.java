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
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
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
 * IBM watsonx.ai text chat protocol.
 *
 * <p>Chat calls go to {@code POST https://{region}.ml.cloud.ibm.com/ml/v1/text/chat}
 * with a {@code version} query, an IAM bearer token and a {@code project_id} or
 * {@code space_id} in the body. The account credential is an IAM API key: it is
 * exchanged once at the IAM token endpoint and the token is cached until shortly
 * before it expires. The token is never logged and never placed in an error.</p>
 *
 * <p>The region host is user-specific, so the profile requires an endpoint. The
 * profile is a documented endpoint, not a verified integration.</p>
 */
public final class WatsonxAdapter implements ProviderAdapter, ProviderHealthCheck {

    private static final String DEFAULT_VERSION = "2024-10-01";
    private static final String DEFAULT_CHAT_PATH = "/ml/v1/text/chat";
    private static final String DEFAULT_IAM_URL = "https://iam.cloud.ibm.com/identity/token";
    private static final String IAM_GRANT =
            "urn:ibm:params:oauth:grant-type:apikey";
    private static final int MAX_RESPONSE_BYTES = 32 * 1024 * 1024;
    private static final int MAX_TOKEN_RESPONSE_BYTES = 1024 * 1024;
    private static final int MAX_ACCESS_TOKEN_CHARS = 16 * 1024;
    private static final long CHAT_TIMEOUT_SECONDS = 180L;
    private static final long TOKEN_TIMEOUT_SECONDS = 30L;
    private static final long TOKEN_EXPIRY_MARGIN_MILLIS = 60000L;
    private static final int MAX_CACHED_TOKENS = 16;

    private static final Object TOKEN_LOCK = new Object();
    private static final HashMap<String, CachedToken> TOKEN_CACHE =
            new HashMap<String, CachedToken>();

    private final ProviderDescriptor descriptor;
    private final CredentialStore credentials;
    private final String version;
    private final String iamTokenUrl;
    private final String chatPath;

    public WatsonxAdapter(ProviderDescriptor provider, CredentialStore store) {
        if (provider == null || store == null) {
            throw new IllegalArgumentException("Provider descriptor and credential store are required");
        }
        this.descriptor = provider;
        this.credentials = store;
        String metadata = provider.getMetadataJson();
        String configuredVersion = ProviderHttp.metadataField(metadata, "version");
        this.version = configuredVersion.length() > 0 ? configuredVersion : DEFAULT_VERSION;
        String configuredIam = ProviderHttp.metadataField(metadata, "iamTokenUrl");
        this.iamTokenUrl = configuredIam.length() > 0 ? configuredIam : DEFAULT_IAM_URL;
        String configuredChat = ProviderHttp.metadataField(metadata, "chatPath");
        this.chatPath = configuredChat.length() > 0 ? configuredChat : DEFAULT_CHAT_PATH;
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

    /** A value from the account metadata, falling back to the profile metadata. */
    private String setting(ProviderAccount account, String name) throws IOException {
        if (account != null) {
            String value = Json.field(account.getMetadataJson(), name);
            if (value.length() > 0) {
                return value;
            }
        }
        return ProviderHttp.metadataField(descriptor.getMetadataJson(), name);
    }

    private String versionQuery() {
        return "?version=" + URLEncoder.encode(version, StandardCharsets.UTF_8);
    }

    /**
     * Resolves a live IAM token for the account credential. The cache key is the
     * IAM endpoint plus the credential reference, so a rotated secret is picked
     * up at the next expiry at the latest.
     */
    private String iamToken(ProviderAccount account) throws IOException {
        String reference = account == null || account.getCredentialRef() == null
                ? "" : account.getCredentialRef();
        if (reference.length() == 0) {
            throw new ProviderFailure(ProviderErrorKind.AUTH);
        }
        String apiKey = credentials.read(reference);
        if (apiKey == null || apiKey.length() == 0) {
            throw new ProviderFailure(ProviderErrorKind.AUTH);
        }
        String cacheKey = iamTokenUrl + "|" + reference;
        long now = System.currentTimeMillis();
        synchronized (TOKEN_LOCK) {
            CachedToken cached = TOKEN_CACHE.get(cacheKey);
            if (cached != null && cached.isValid(now)) {
                return cached.getToken();
            }
            TOKEN_CACHE.remove(cacheKey);
        }
        CachedToken fresh = exchangeToken(apiKey);
        synchronized (TOKEN_LOCK) {
            if (TOKEN_CACHE.size() >= MAX_CACHED_TOKENS) {
                // why: the cache is only an optimization; dropping all entries keeps it bounded
                TOKEN_CACHE.clear();
            }
            TOKEN_CACHE.put(cacheKey, fresh);
        }
        return fresh.getToken();
    }

    private CachedToken exchangeToken(String apiKey) throws IOException {
        String body = "grant_type=" + URLEncoder.encode(IAM_GRANT, StandardCharsets.UTF_8)
                + "&apikey=" + URLEncoder.encode(apiKey, StandardCharsets.UTF_8);
        HttpRequest call = HttpRequest.newBuilder(URI.create(iamTokenUrl))
                .timeout(Duration.ofSeconds(TOKEN_TIMEOUT_SECONDS))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        HttpResponse<InputStream> response = ProviderHttp.send(call);
        String payload;
        try {
            if (response.statusCode() >= 400) {
                throw tokenError(response.statusCode());
            }
            payload = ProviderHttp.limitedText(response.body(), MAX_TOKEN_RESPONSE_BYTES);
        } finally {
            response.body().close();
        }
        Map<String, String> fields = Json.object(payload);
        String token = fields.get("access_token");
        if (token == null || token.length() == 0) {
            throw new ProviderFailure(ProviderErrorKind.AUTH);
        }
        if (token.length() > MAX_ACCESS_TOKEN_CHARS) {
            throw new ProviderFailure(ProviderErrorKind.AUTH);
        }
        long expiresIn = Json.number(fields.get("expires_in"), 0);
        long expiration = Json.number(fields.get("expiration"), 0);
        long now = System.currentTimeMillis();
        long expiresAt = expiration > 0 ? expiration * 1000L : now + expiresIn * 1000L;
        if (expiresAt <= now) {
            expiresAt = now + expiresIn * 1000L;
        }
        return new CachedToken(token, expiresAt - TOKEN_EXPIRY_MARGIN_MILLIS);
    }

    private static ProviderFailure tokenError(int status) {
        if (status == 400 || status == 401 || status == 403) {
            // IAM reports an invalid API key as 400; treat it as an authentication failure.
            return new ProviderFailure(ProviderErrorKind.AUTH, status);
        }
        return ProviderHttp.httpError(status);
    }

    private List<ModelDescriptor> fetchModels(ProviderAccount account) throws IOException {
        String target = ProviderHttp.url(ProviderHttp.base(null, descriptor, account),
                descriptor.getModelsPath()) + versionQuery();
        String token = iamToken(account);
        HttpRequest request = ProviderHttp.authorized(target, token, "Authorization")
                .timeout(Duration.ofSeconds(CHAT_TIMEOUT_SECONDS)).GET().build();
        HttpResponse<InputStream> response = ProviderHttp.send(request);
        try {
            if (response.statusCode() >= 400) {
                throw ProviderHttp.httpError(response.statusCode());
            }
            return parseModels(ProviderHttp.limitedText(response.body(), MAX_RESPONSE_BYTES),
                    account);
        } finally {
            response.body().close();
        }
    }

    /** Foundation model specs arrive under {@code resources}, not {@code data}. */
    private List<ModelDescriptor> parseModels(String body, ProviderAccount account)
            throws IOException {
        ArrayList<ModelDescriptor> models = new ArrayList<ModelDescriptor>();
        Map<String, String> root = Json.object(body);
        String resources = root.get("resources");
        if (resources == null || resources.length() == 0) {
            return models;
        }
        List<String> entries = Json.elements(resources);
        for (int index = 0; index < entries.size(); index++) {
            String raw = entries.get(index);
            Map<String, String> fields = Json.object(raw);
            String id = fields.get("model_id");
            if (id == null || id.length() == 0) {
                id = fields.get("id");
            }
            if (id == null || id.length() == 0 || !ModelFactory.validModelId(id)) {
                continue;
            }
            ModelDescriptor model = new ModelDescriptor();
            model.setId(id);
            String label = fields.get("label");
            model.setDisplayName(label == null || label.length() == 0 ? id : label);
            model.setProviderId(descriptor.getId());
            if (account != null && account.getId() != null) {
                model.setAccountId(account.getId().toString());
            }
            model.setMetadataJson(raw);
            model.setCapabilities(ModelFactory.conservative());
            models.add(model);
        }
        return models;
    }

    private String requestBody(InferenceRequest request, List<String> mediaNotes)
            throws IOException {
        String projectId = setting(request.getAccount(), "projectId");
        String spaceId = setting(request.getAccount(), "spaceId");
        if (projectId.length() == 0 && spaceId.length() == 0) {
            throw new IOException("watsonx project or space id is not configured");
        }
        String modelId = request.getModelId() == null ? "" : request.getModelId();
        if (modelId.length() == 0) {
            throw new IOException("watsonx needs a model id");
        }
        StringWriter output = new StringWriter();
        JsonGenerator generator = Json.factory().createGenerator(output);
        try {
            generator.writeStartObject();
            generator.writeStringField("model_id", modelId);
            if (projectId.length() > 0) {
                generator.writeStringField("project_id", projectId);
            } else {
                generator.writeStringField("space_id", spaceId);
            }
            writeMessages(generator, request, mediaNotes);
            if (request.getMaxTokens() > 0) {
                generator.writeNumberField("max_tokens", request.getMaxTokens());
            }
            generator.writeNumberField("temperature", request.getTemperature());
            generator.writeBooleanField("stream", request.isStreaming());
            String tools = request.getToolsJson();
            if (tools != null && tools.length() > 0) {
                generator.writeFieldName("tools");
                generator.writeRawValue(tools);
            }
            if (request.hasStructuredOutput()) {
                generator.writeObjectFieldStart("response_format");
                generator.writeStringField("type", "json_object");
                generator.writeEndObject();
            }
            generator.writeEndObject();
        } finally {
            generator.close();
        }
        return output.toString();
    }

    private void writeMessages(JsonGenerator generator, InferenceRequest request,
            List<String> mediaNotes) throws IOException {
        generator.writeArrayFieldStart("messages");
        String system = request.getSystemInstruction();
        String instruction = request.structuredInstruction();
        if (instruction.length() > 0) {
            system = system == null || system.length() == 0
                    ? instruction : system + "\n" + instruction;
        }
        if (system != null && system.length() > 0) {
            generator.writeStartObject();
            generator.writeStringField("role", "system");
            generator.writeStringField("content", system);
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
            writeToolCalls(generator, message);
            for (int mediaIndex = 0; mediaIndex < message.getMediaParts().size();
                    mediaIndex++) {
                mediaNotes.add(RequestMessage.skippedNote(message.getMediaParts().get(mediaIndex),
                        "watsonx chat carries text only"));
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
        for (int index = 0; index < message.getToolCalls().size(); index++) {
            ToolCall call = message.getToolCalls().get(index);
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

    private String runChat(InferenceRequest request, String token, HttpInferenceHandle handle,
            StreamListener listener, List<String> mediaNotes) throws IOException {
        String target = ProviderHttp.url(ProviderHttp.base(request, descriptor,
                request.getAccount()), chatPath) + versionQuery();
        HttpRequest call = ProviderHttp.authorized(target, token, "Authorization")
                .header("Content-Type", "application/json")
                .header("Accept", request.isStreaming() ? "text/event-stream" : "application/json")
                .timeout(Duration.ofSeconds(CHAT_TIMEOUT_SECONDS))
                .POST(HttpRequest.BodyPublishers.ofString(requestBody(request, mediaNotes),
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
        String payload = ProviderHttp.limitedText(stream, MAX_RESPONSE_BYTES);
        String content = JsonPath.resolve(payload, "choices.0.message.content");
        emitText(content, handle, listener);
        emitUsage(payload, handle, listener);
        return JsonPath.resolve(payload, "choices.0.finish_reason");
    }

    private String decodeSse(InputStream stream, HttpInferenceHandle handle,
            StreamListener listener) throws IOException {
        SseEventReader reader = new SseEventReader(stream);
        String finish = "";
        SseEvent event;
        while ((event = reader.nextEvent()) != null) {
            if (handle.isCancellationRequested()) {
                break;
            }
            String data = event.getData().trim();
            if (data.length() == 0 || "[DONE]".equals(data)) {
                continue;
            }
            String delta = JsonPath.resolve(data, "choices.0.delta.content");
            emitText(delta, handle, listener);
            String reason = JsonPath.resolve(data, "choices.0.finish_reason");
            if (reason.length() > 0) {
                finish = reason;
            }
            emitUsage(data, handle, listener);
        }
        return finish;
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

    private static void emitUsage(String payload, HttpInferenceHandle handle,
            StreamListener listener) throws IOException {
        String prompt = JsonPath.resolve(payload, "usage.prompt_tokens");
        String completion = JsonPath.resolve(payload, "usage.completion_tokens");
        if (prompt.length() == 0 && completion.length() == 0) {
            return;
        }
        TokenUsage usage = new TokenUsage();
        usage.setPromptTokens(Json.number(prompt, 0));
        usage.setCompletionTokens(Json.number(completion, 0));
        InferenceChunk chunk = new InferenceChunk();
        chunk.setType(InferenceChunk.USAGE);
        chunk.setUsage(usage);
        if (!handle.isCancellationRequested()) {
            listener.onChunk(chunk);
        }
    }

    /** One cached IAM access token; the secret stays in memory only. */
    private static final class CachedToken {

        private final String token;
        private final long expiresAt;

        CachedToken(String tokenValue, long expiresAtValue) {
            this.token = tokenValue;
            this.expiresAt = expiresAtValue;
        }

        boolean isValid(long now) {
            return now < expiresAt;
        }

        String getToken() {
            return token;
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
                String token = iamToken(request.getAccount());
                finishReason = runChat(request, token, handle, listener, mediaNotes);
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
