package com.tetherolide.mcp;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;

/** Shared setup for MCP tests: a launchable fixture server and a config file. */
final class McpTestSupport {

    private McpTestSupport() {
    }

    static McpServerConfig stdioConfig(String id, String mode) {
        McpServerConfig config = new McpServerConfig();
        config.setId(id);
        config.setName(id);
        config.setTrusted(true);
        config.setCommand(Paths.get(System.getProperty("java.home"), "bin", "java").toString());
        String arguments = "-cp " + System.getProperty("java.class.path")
            + " com.tetherolide.mcp.TestMcpServer";
        if (mode != null && mode.length() > 0) {
            arguments = arguments + " " + mode;
        }
        config.setArguments(arguments);
        return config;
    }

    static McpServerConfig httpConfig(String id, String endpoint) {
        McpServerConfig config = new McpServerConfig();
        config.setId(id);
        config.setName(id);
        config.setTransport("http");
        config.setEndpoint(endpoint);
        config.setTrusted(true);
        return config;
    }

    static Path configFile(Path directory, McpServerConfig... values) throws IOException {
        ArrayList<McpServerConfig> configs = new ArrayList<McpServerConfig>();
        for (int index = 0; index < values.length; index++) {
            configs.add(values[index]);
        }
        Path file = directory.resolve("mcp-servers.json");
        Files.write(file, McpJson.serializeConfigs(configs).getBytes(StandardCharsets.UTF_8));
        return file;
    }
}
