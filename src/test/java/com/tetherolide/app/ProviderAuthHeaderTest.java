package com.tetherolide.app;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.security.CredentialStore;
import com.tetherolide.storage.AccountRepository;
import com.tetherolide.storage.Database;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Profile-declared authentication header reaches the HTTP request. */
public final class ProviderAuthHeaderTest {

    @Test
    public void geminiProfileSendsItsDeclaredHeaderInsteadOfBearer() throws Exception {
        HeaderHandler handler = new HeaderHandler();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", handler);
        server.start();
        Database database = new Database(Files.createTempDirectory("tetherolide-auth-header-"));
        try {
            database.migrate();
            ProviderService service = new ProviderService(new AccountRepository(database),
                    new StoredCredentials());
            String endpoint = "http://127.0.0.1:" + server.getAddress().getPort();
            ProviderAccount account =
                    service.addAccount("google-gemini-native", "Gemini", endpoint, "gem-key");

            service.discover(account.getId());

            Assertions.assertEquals("gem-key", handler.apiKey);
            Assertions.assertNull(handler.authorization);
            Assertions.assertTrue(handler.path.startsWith("/v1beta/models"));
        } finally {
            database.close();
            server.stop(0);
        }
    }

    private static final class HeaderHandler implements HttpHandler {

        private volatile String apiKey;
        private volatile String authorization;
        private volatile String path = "";

        public void handle(HttpExchange exchange) throws IOException {
            this.path = exchange.getRequestURI().getPath();
            this.apiKey = exchange.getRequestHeaders().getFirst("x-goog-api-key");
            this.authorization = exchange.getRequestHeaders().getFirst("Authorization");
            byte[] body = "{\"models\":[]}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            OutputStream output = exchange.getResponseBody();
            try {
                output.write(body);
            } finally {
                output.close();
            }
            exchange.close();
        }
    }

    private static final class StoredCredentials implements CredentialStore {

        private final HashMap<String, String> secrets = new HashMap<String, String>();

        public void store(String reference, String secret) {
            secrets.put(reference, secret);
        }

        public String read(String reference) {
            return secrets.get(reference);
        }

        public void delete(String reference) {
            secrets.remove(reference);
        }

        public List<String> list() {
            return new ArrayList<String>(secrets.keySet());
        }
    }
}
