package com.tetherolide.provider;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Records every request header and replays one canned vendor payload. */
final class VendorProbeHandler implements HttpHandler {

    volatile int status = 200;
    volatile String responseBody = "";
    volatile String path = "";

    private final Map<String, String> headers =
            new TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER);

    public void handle(HttpExchange exchange) throws IOException {
        path = exchange.getRequestURI().getPath();
        headers.clear();
        for (Map.Entry<String, List<String>> entry : exchange.getRequestHeaders().entrySet()) {
            if (!entry.getValue().isEmpty()) {
                headers.put(entry.getKey(), entry.getValue().get(0));
            }
        }
        drain(exchange);
        byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        OutputStream output = exchange.getResponseBody();
        try {
            output.write(bytes);
        } finally {
            output.close();
        }
        exchange.close();
    }

    String header(String name) {
        String value = headers.get(name);
        return value == null ? "" : value;
    }

    private static void drain(HttpExchange exchange) throws IOException {
        byte[] chunk = new byte[4096];
        while (exchange.getRequestBody().read(chunk) >= 0) {
            // The request body is not asserted here; discard it to keep the exchange healthy.
        }
    }
}
