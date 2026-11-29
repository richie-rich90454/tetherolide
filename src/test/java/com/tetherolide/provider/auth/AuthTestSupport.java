package com.tetherolide.provider.auth;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Decodes form bodies and query strings for assertions without stream pipelines. */
final class AuthTestSupport {

    private AuthTestSupport() {
    }

    static String value(String encoded, String name) {
        Map<String, String> values = parse(encoded);
        String result = values.get(name);
        return result == null ? "" : result;
    }

    static boolean contains(String encoded, String name) {
        return parse(encoded).containsKey(name);
    }

    private static Map<String, String> parse(String encoded) {
        HashMap<String, String> values = new HashMap<String, String>();
        if (encoded == null || encoded.length() == 0) {
            return values;
        }
        String[] pairs = encoded.split("&");
        for (int index = 0; index < pairs.length; index++) {
            int separator = pairs[index].indexOf('=');
            if (separator < 0) {
                values.put(URLDecoder.decode(pairs[index], StandardCharsets.UTF_8), "");
            } else {
                String name = pairs[index].substring(0, separator);
                String text = pairs[index].substring(separator + 1);
                values.put(URLDecoder.decode(name, StandardCharsets.UTF_8),
                        URLDecoder.decode(text, StandardCharsets.UTF_8));
            }
        }
        return values;
    }
}
