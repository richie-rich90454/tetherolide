package com.tetherolide.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tetherolide.domain.ProviderDescriptor;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * Serialized media payloads per adapter: present parts, honestly omitted parts
 * and the bounded note recorded on the finish reason. Local fixtures only.
 */
class AdapterMediaSerializationTest {

    private static final byte[] BYTES = new byte[] {1, 2, 3};
    private static final String BASE64 = "AQID";

    private static final String OPENAI_RESPONSE =
            "{\"choices\":[{\"message\":{\"content\":\"ok\"},\"finish_reason\":\"stop\"}]}";
    private static final String ANTHROPIC_RESPONSE =
            "{\"content\":[{\"type\":\"text\",\"text\":\"ok\"}],\"stop_reason\":\"end_turn\"}";
    private static final String GEMINI_RESPONSE =
            "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"ok\"}]},"
            + "\"finishReason\":\"STOP\"}]}";
    private static final String RESPONSES_RESPONSE =
            "{\"status\":\"completed\",\"output\":[{\"type\":\"message\",\"content\":"
            + "[{\"type\":\"output_text\",\"text\":\"ok\"}]}]}";
    private static final String OLLAMA_RESPONSE =
            "{\"message\":{\"content\":\"ok\"},\"done_reason\":\"stop\",\"done\":true}\n";
    private static final String GENERIC_RESPONSE =
            "{\"choices\":[{\"message\":{\"content\":\"ok\"}}]}";

    @Test
    void openAiCompatibleSendsImageAndDocumentAndOmitsTheRest() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = OPENAI_RESPONSE;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            OpenAiCompatibleAdapter adapter = new OpenAiCompatibleAdapter(
                    descriptor("openai-test", "openai-compatible", server.baseUrl(),
                            "/v1/models"), new MemoryCredentialStore());
            InferenceRequest request = request("test-model");
            RequestMessage message = request.getMessages().get(0);
            assertEquals("", message.addMediaPart(media(RequestMessage.MediaPart.IMAGE,
                    "image/png", "pixel.png")));
            assertEquals("", message.addMediaPart(media(RequestMessage.MediaPart.DOCUMENT,
                    "application/pdf", "notes.pdf")));
            assertEquals("", message.addMediaPart(media(RequestMessage.MediaPart.VIDEO,
                    "video/mp4", "clip.mp4")));
            RequestMessage.MediaPart reference = new RequestMessage.MediaPart(
                    RequestMessage.MediaPart.IMAGE, "image/png", "stored.png");
            reference.setReference("attachment-42");
            assertEquals("", message.addMediaPart(reference));

            RecordingListener listener = new RecordingListener();
            adapter.execute(request, listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));

            String body = handler.requestBody;
            assertTrue(body.contains("\"type\":\"image_url\""), body);
            assertTrue(body.contains("\"url\":\"data:image/png;base64," + BASE64 + "\""), body);
            assertTrue(body.contains("\"type\":\"file\""), body);
            assertTrue(body.contains("\"file_data\":\"data:application/pdf;base64,"
                    + BASE64 + "\""), body);
            assertFalse(body.contains("\"type\":\"video\""), body);
            String finish = first(listener, InferenceChunk.DONE).getFinishReason();
            assertTrue(finish.contains("media:"), finish);
            assertTrue(finish.contains("video"), finish);
            assertTrue(finish.contains("image has no inline data or URL"), finish);
        } finally {
            server.stop();
        }
    }

    @Test
    void anthropicSendsImageAndDocumentBlocks() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = ANTHROPIC_RESPONSE;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            AnthropicAdapter adapter = new AnthropicAdapter(
                    descriptor("anthropic-test", "anthropic", server.baseUrl(), "/v1/models"),
                    new MemoryCredentialStore());
            InferenceRequest request = request("claude-test");
            RequestMessage message = request.getMessages().get(0);
            assertEquals("", message.addMediaPart(media(RequestMessage.MediaPart.IMAGE,
                    "image/png", "pixel.png")));
            assertEquals("", message.addMediaPart(media(RequestMessage.MediaPart.DOCUMENT,
                    "application/pdf", "notes.pdf")));
            assertEquals("", message.addMediaPart(media(RequestMessage.MediaPart.AUDIO,
                    "audio/wav", "clip.wav")));

            RecordingListener listener = new RecordingListener();
            adapter.execute(request, listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));

            String body = handler.requestBody;
            assertTrue(body.contains("\"type\":\"image\""), body);
            assertTrue(body.contains("\"type\":\"document\""), body);
            assertTrue(body.contains("\"source\":{\"type\":\"base64\",\"media_type\":"
                    + "\"image/png\",\"data\":\"" + BASE64 + "\"}"), body);
            String finish = first(listener, InferenceChunk.DONE).getFinishReason();
            assertTrue(finish.contains("media:"), finish);
            assertTrue(finish.contains("audio"), finish);
        } finally {
            server.stop();
        }
    }

    @Test
    void geminiSendsInlineDataAndFileData() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = GEMINI_RESPONSE;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            GeminiAdapter adapter = new GeminiAdapter(
                    descriptor("gemini-test", "gemini", server.baseUrl(), "/v1beta/models"),
                    new MemoryCredentialStore());
            InferenceRequest request = request("gemini-test");
            RequestMessage message = request.getMessages().get(0);
            assertEquals("", message.addMediaPart(media(RequestMessage.MediaPart.IMAGE,
                    "image/png", "pixel.png")));
            RequestMessage.MediaPart video = new RequestMessage.MediaPart(
                    RequestMessage.MediaPart.VIDEO, "video/mp4", "clip.mp4");
            video.setReference("https://example.test/clip.mp4");
            assertEquals("", message.addMediaPart(video));

            RecordingListener listener = new RecordingListener();
            adapter.execute(request, listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));

            String body = handler.requestBody;
            assertTrue(body.contains("\"inlineData\":{\"mimeType\":\"image/png\",\"data\":\""
                    + BASE64 + "\"}"), body);
            assertTrue(body.contains("\"fileData\":{\"mimeType\":\"video/mp4\","
                    + "\"fileUri\":\"https://example.test/clip.mp4\"}"), body);
        } finally {
            server.stop();
        }
    }

    @Test
    void responsesSendsImageAndFileItems() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = RESPONSES_RESPONSE;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            OpenAiResponsesAdapter adapter = new OpenAiResponsesAdapter(
                    descriptor("responses-test", "openai-responses", server.baseUrl(),
                            "/v1/models"), new MemoryCredentialStore());
            InferenceRequest request = request("test-model");
            RequestMessage message = request.getMessages().get(0);
            assertEquals("", message.addMediaPart(media(RequestMessage.MediaPart.IMAGE,
                    "image/png", "pixel.png")));
            assertEquals("", message.addMediaPart(media(RequestMessage.MediaPart.DOCUMENT,
                    "application/pdf", "notes.pdf")));
            assertEquals("", message.addMediaPart(media(RequestMessage.MediaPart.AUDIO,
                    "audio/wav", "clip.wav")));

            RecordingListener listener = new RecordingListener();
            adapter.execute(request, listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));

            String body = handler.requestBody;
            assertTrue(body.contains("\"type\":\"input_image\""), body);
            assertTrue(body.contains("\"image_url\":\"data:image/png;base64,"
                    + BASE64 + "\""), body);
            assertTrue(body.contains("\"type\":\"input_file\""), body);
            assertTrue(body.contains("\"file_data\":\"" + BASE64 + "\""), body);
            String finish = first(listener, InferenceChunk.DONE).getFinishReason();
            assertTrue(finish.contains("media:"), finish);
            assertTrue(finish.contains("audio"), finish);
        } finally {
            server.stop();
        }
    }

    @Test
    void ollamaSendsImagesOnly() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = OLLAMA_RESPONSE;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            OllamaAdapter adapter = new OllamaAdapter(
                    descriptor("ollama-test", "ollama", server.baseUrl(), "/api/tags"),
                    new MemoryCredentialStore());
            InferenceRequest request = request("llama3:latest");
            RequestMessage message = request.getMessages().get(0);
            assertEquals("", message.addMediaPart(media(RequestMessage.MediaPart.IMAGE,
                    "image/png", "pixel.png")));
            assertEquals("", message.addMediaPart(media(RequestMessage.MediaPart.DOCUMENT,
                    "application/pdf", "notes.pdf")));
            RequestMessage.MediaPart reference = new RequestMessage.MediaPart(
                    RequestMessage.MediaPart.IMAGE, "image/png", "stored.png");
            reference.setReference("attachment-42");
            assertEquals("", message.addMediaPart(reference));

            RecordingListener listener = new RecordingListener();
            adapter.execute(request, listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));

            String body = handler.requestBody;
            assertTrue(body.contains("\"images\":[\"" + BASE64 + "\"]"), body);
            String finish = first(listener, InferenceChunk.DONE).getFinishReason();
            assertTrue(finish.contains("media:"), finish);
            assertTrue(finish.contains("document"), finish);
            assertTrue(finish.contains("ollama images need inline data"), finish);
        } finally {
            server.stop();
        }
    }

    @Test
    void genericMediaFollowsTheDeclarativeTemplate() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = GENERIC_RESPONSE;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            HashMap<String, String> fields = new HashMap<String, String>();
            fields.put("text", "choices.0.message.content");
            GenericHttpAdapter adapter = new GenericHttpAdapter(
                    genericDescriptor(server.baseUrl(),
                            "{\"model\":${model},\"messages\":${messages},\"media\":${media}}",
                            fields), new MemoryCredentialStore());
            InferenceRequest request = request("test-model");
            assertEquals("", request.getMessages().get(0).addMediaPart(media(
                    RequestMessage.MediaPart.IMAGE, "image/png", "pixel.png")));

            RecordingListener listener = new RecordingListener();
            adapter.execute(request, listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));

            String body = handler.requestBody;
            assertTrue(body.contains("\"media\":[{"), body);
            assertTrue(body.contains("\"messageIndex\":0"), body);
            assertTrue(body.contains("\"type\":\"image\""), body);
            assertTrue(body.contains("\"dataUrl\":\"data:image/png;base64,"
                    + BASE64 + "\""), body);
        } finally {
            server.stop();
        }
    }

    @Test
    void genericAdapterNotesMediaWhenTheTemplateHasNoMediaPlaceholder() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = GENERIC_RESPONSE;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            HashMap<String, String> fields = new HashMap<String, String>();
            fields.put("text", "choices.0.message.content");
            GenericHttpAdapter adapter = new GenericHttpAdapter(
                    genericDescriptor(server.baseUrl(),
                            "{\"model\":${model},\"messages\":${messages}}", fields),
                    new MemoryCredentialStore());
            InferenceRequest request = request("test-model");
            assertEquals("", request.getMessages().get(0).addMediaPart(media(
                    RequestMessage.MediaPart.IMAGE, "image/png", "pixel.png")));

            RecordingListener listener = new RecordingListener();
            adapter.execute(request, listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));

            String finish = first(listener, InferenceChunk.DONE).getFinishReason();
            assertTrue(finish.contains("media:"), finish);
            assertTrue(finish.contains("no ${media} placeholder"), finish);
            assertFalse(handler.requestBody.contains("dataUrl"), handler.requestBody);
        } finally {
            server.stop();
        }
    }

    private static RequestMessage.MediaPart media(String kind, String mediaType, String name) {
        RequestMessage.MediaPart part = new RequestMessage.MediaPart(kind, mediaType, name);
        part.setData(BYTES);
        return part;
    }

    private static InferenceRequest request(String model) {
        InferenceRequest request = new InferenceRequest();
        request.setModelId(model);
        request.setTemperature(0.2);
        request.getMessages().add(new RequestMessage("user", "Look at this"));
        return request;
    }

    private static ProviderDescriptor descriptor(String id, String protocol, String baseUrl,
            String modelsPath) {
        ProviderDescriptor descriptor = new ProviderDescriptor();
        descriptor.setId(id);
        descriptor.setProtocol(protocol);
        descriptor.setBaseUrl(baseUrl);
        descriptor.setModelsPath(modelsPath);
        return descriptor;
    }

    private static ProviderDescriptor genericDescriptor(String baseUrl, String template,
            Map<String, String> fields) {
        HashMap<String, String> metadata = new HashMap<String, String>();
        metadata.put("requestTemplate", template);
        metadata.put("responseType", "json");
        metadata.put("fields", Json.stringify(fields));
        ProviderDescriptor descriptor = descriptor("generic-test", "generic-http", baseUrl,
                "/v1/models");
        descriptor.setMetadataJson(Json.stringify(metadata));
        return descriptor;
    }

    private static InferenceChunk first(RecordingListener listener, String type) {
        for (int index = 0; index < listener.chunks.size(); index++) {
            InferenceChunk chunk = listener.chunks.get(index);
            if (type.equals(chunk.getType())) {
                return chunk;
            }
        }
        throw new AssertionError("Missing chunk type: " + type);
    }
}
