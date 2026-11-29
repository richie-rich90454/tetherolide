package com.tetherolide.provider.auth;

import com.tetherolide.provider.Json;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

/** Shared POST handling and JSON parsing for OAuth token and device endpoints. */
final class TokenEndpoint {

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    private static final int MAX_BODY_BYTES = 16384;
    private static final String[] KNOWN_ERRORS = {
        "invalid_request", "invalid_client", "invalid_grant", "unauthorized_client",
        "unsupported_grant_type", "unsupported_response_type", "invalid_scope",
        "access_denied", "server_error", "temporarily_unavailable",
        "authorization_pending", "slow_down", "expired_token"
    };

    private TokenEndpoint() {
    }

    static TokenResponse post(String tokenUrl, String form) throws IOException {
        return parse(postForm(tokenUrl, form));
    }

    static String postForm(String url, String form) throws IOException {
        if (url == null || url.length() == 0) {
            throw new IOException("OAuth endpoint is not configured");
        }
        HttpRequest request = request(url, form);
        HttpResponse<InputStream> response = send(request);
        InputStream stream = response.body();
        String body;
        try {
            body = readBounded(stream);
        } finally {
            stream.close();
        }
        if (response.statusCode() < 200 || response.statusCode() > 299) {
            throw new OAuthException(normalizeCode(body),
                    "OAuth request rejected with HTTP " + response.statusCode());
        }
        return body;
    }

    private static HttpRequest request(String url, String form) throws IOException {
        URI target;
        HttpRequest request;
        try {
            target = URI.create(url);
            request = HttpRequest.newBuilder(target)
                    .timeout(REQUEST_TIMEOUT)
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                            form == null ? "" : form, StandardCharsets.UTF_8))
                    .build();
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid OAuth endpoint URL", invalid);
        }
        return request;
    }

    private static HttpResponse<InputStream> send(HttpRequest request) throws IOException {
        try {
            return CLIENT.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (InterruptedException interrupted) {
            // Restoring the flag lets callers observe cancellation of the worker thread.
            Thread.currentThread().interrupt();
            throw new IOException("OAuth request interrupted", interrupted);
        }
    }

    private static String readBounded(InputStream stream) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        while (true) {
            int count = stream.read(chunk);
            if (count < 0) {
                break;
            }
            if (output.size() + count > MAX_BODY_BYTES) {
                throw new IOException("OAuth response exceeds 16384 bytes");
            }
            output.write(chunk, 0, count);
        }
        return new String(output.toByteArray(), StandardCharsets.UTF_8);
    }

    private static TokenResponse parse(String body) throws IOException {
        Map<String, String> fields = Json.object(body);
        String accessToken = value(fields.get("access_token"));
        if (accessToken.length() == 0) {
            throw new OAuthException("invalid_response",
                    "OAuth token response has no access token");
        }
        long expiresIn = Json.number(value(fields.get("expires_in")), 0L);
        return new TokenResponse(accessToken, value(fields.get("refresh_token")),
                value(fields.get("token_type")), expiresIn);
    }

    private static String normalizeCode(String body) {
        String code = "";
        try {
            Map<String, String> fields = Json.object(body);
            code = value(fields.get("error"));
        } catch (IOException malformed) {
            // Error bodies can echo token material, so never include them in messages.
            return "";
        }
        for (int index = 0; index < KNOWN_ERRORS.length; index++) {
            if (KNOWN_ERRORS[index].equals(code)) {
                return code;
            }
        }
        return "";
    }

    private static String value(String text) {
        return text == null ? "" : text;
    }
}
