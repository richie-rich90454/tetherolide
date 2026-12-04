package com.tetherolide.mcp;

import com.tetherolide.mcp.http.EmptyTokenSource;
import com.tetherolide.tool.SimpleToolRegistry;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Configuration add, update, remove and validation through the on-disk store. */
public final class McpManagerConfigTest {

    @Test
    public void addUpdateAndRemoveRoundTripThroughConfigFile() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-mcp-config-");
        try {
            Path path = directory.resolve("mcp-servers.json");
            McpManager manager = new McpManager(path, new SimpleToolRegistry(),
                new EmptyTokenSource());
            Assertions.assertTrue(manager.configs().isEmpty());

            McpServerConfig config = newServer("local-http");
            config.setName("Local HTTP");
            config.setTransport("http");
            config.setEndpoint("http://127.0.0.1:1/mcp");
            config.setTokenReference("mcp/local");
            manager.addOrUpdate(config);

            List<McpServerConfig> saved = manager.configs();
            Assertions.assertEquals(1, saved.size());
            Assertions.assertEquals("local-http", saved.get(0).getId());
            Assertions.assertEquals("Local HTTP", saved.get(0).getName());
            Assertions.assertEquals("http", saved.get(0).getTransport());
            Assertions.assertEquals("mcp/local", saved.get(0).getTokenReference());
            Assertions.assertTrue(saved.get(0).isTrusted());
            Assertions.assertTrue(Files.exists(path));

            McpServerConfig updated = newServer("local-http");
            updated.setName("Renamed");
            updated.setTransport("stdio");
            updated.setCommand("java");
            updated.setArguments("-jar server.jar");
            updated.setTokenReference("");
            manager.addOrUpdate(updated);

            saved = manager.configs();
            Assertions.assertEquals(1, saved.size());
            Assertions.assertEquals("Renamed", saved.get(0).getName());
            Assertions.assertEquals("stdio", saved.get(0).getTransport());
            Assertions.assertEquals("java", saved.get(0).getCommand());

            Assertions.assertTrue(manager.remove("local-http"));
            Assertions.assertTrue(manager.configs().isEmpty());
            String text = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
            Assertions.assertTrue(text.contains("[]"), text);
            Assertions.assertFalse(manager.remove("local-http"));
        } finally {
            deleteTree(directory);
        }
    }

    @Test
    public void invalidConfigurationsAreRejectedWithoutWriting() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-mcp-invalid-");
        try {
            Path path = directory.resolve("mcp-servers.json");
            McpManager manager = new McpManager(path, new SimpleToolRegistry(),
                new EmptyTokenSource());

            McpServerConfig untrusted = newServer("untrusted");
            untrusted.setCommand("java");
            untrusted.setTrusted(false);
            expectFailure(manager, untrusted, "Trust");

            McpServerConfig missingTarget = newServer("missing-target");
            missingTarget.setTransport("http");
            expectFailure(manager, missingTarget, "endpoint");

            McpServerConfig badId = newServer("bad id");
            expectFailure(manager, badId, "Server id");

            StringBuilder longName = new StringBuilder();
            for (int index = 0; index < 600; index++) {
                longName.append('x');
            }
            McpServerConfig oversized = newServer("oversized");
            oversized.setCommand("java");
            oversized.setName(longName.toString());
            expectFailure(manager, oversized, "size limit");

            Assertions.assertFalse(Files.exists(path));
            Assertions.assertTrue(manager.configs().isEmpty());
        } finally {
            deleteTree(directory);
        }
    }

    private static McpServerConfig newServer(String id) {
        McpServerConfig config = new McpServerConfig();
        config.setId(id);
        config.setName(id);
        config.setTrusted(true);
        return config;
    }

    private static void expectFailure(McpManager manager, McpServerConfig config, String marker) {
        try {
            manager.addOrUpdate(config);
            Assertions.fail("invalid configuration was accepted: " + marker);
        } catch (IOException error) {
            Assertions.assertTrue(error.getMessage().contains(marker), error.getMessage());
        }
    }

    private static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        Files.walkFileTree(root, new DeleteVisitor());
    }

    private static final class DeleteVisitor extends SimpleFileVisitor<Path> {

        @Override
        public FileVisitResult visitFile(Path file, BasicFileAttributes attributes)
                throws IOException {
            Files.delete(file);
            return FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult postVisitDirectory(Path directory, IOException error)
                throws IOException {
            Files.delete(directory);
            return FileVisitResult.CONTINUE;
        }
    }
}
