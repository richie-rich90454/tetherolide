package com.tetherolide.provider.auth;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** Builds application/x-www-form-urlencoded bodies and query strings without lambdas. */
final class OAuthForms {

    private final StringBuilder content = new StringBuilder();

    void add(String name, String value) {
        if (content.length() > 0) {
            content.append('&');
        }
        content.append(encode(name));
        content.append('=');
        content.append(encode(value));
    }

    String body() {
        return content.toString();
    }

    private static String encode(String value) {
        if (value == null) {
            return "";
        }
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
