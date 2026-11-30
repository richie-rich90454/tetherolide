package com.tetherolide.plugin;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Immutable description of one out-of-process plugin. */
public final class PluginManifest {

    public static final String SUPPORTED_PROTOCOL_VERSION = "1";

    private final String id;
    private final String name;
    private final String version;
    private final String protocolVersion;
    private final List<String> capabilities;
    private final List<String> permissions;
    private final String executable;
    private final String entrypoint;
    private final List<String> arguments;
    private final List<String> dependencies;
    private final String publisher;
    private final String license;
    private final String integrity;
    private final boolean trusted;
    private final String transport;
    private final String endpoint;
    private final String tokenReference;

    private PluginManifest(ManifestFields fields) {
        this.id = fields.id;
        this.name = fields.name;
        this.version = fields.version;
        this.protocolVersion = fields.protocolVersion;
        this.capabilities = Collections.unmodifiableList(
            new ArrayList<String>(fields.capabilities));
        this.permissions = Collections.unmodifiableList(
            new ArrayList<String>(fields.permissions));
        this.executable = fields.executable;
        this.entrypoint = fields.entrypoint;
        this.arguments = Collections.unmodifiableList(
            new ArrayList<String>(fields.arguments));
        this.dependencies = Collections.unmodifiableList(
            new ArrayList<String>(fields.dependencies));
        this.publisher = fields.publisher;
        this.license = fields.license;
        this.integrity = fields.integrity;
        this.trusted = fields.trusted;
        this.transport = fields.transport;
        this.endpoint = fields.endpoint;
        this.tokenReference = fields.tokenReference;
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getVersion() {
        return version;
    }

    public String getProtocolVersion() {
        return protocolVersion;
    }

    public List<String> getCapabilities() {
        return capabilities;
    }

    public List<String> getPermissions() {
        return permissions;
    }

    public String getExecutable() {
        return executable;
    }

    public String getEntrypoint() {
        return entrypoint;
    }

    public List<String> getArguments() {
        return arguments;
    }

    public List<String> getDependencies() {
        return dependencies;
    }

    public String getPublisher() {
        return publisher;
    }

    public String getLicense() {
        return license;
    }

    public String getIntegrity() {
        return integrity;
    }

    public boolean isTrusted() {
        return trusted;
    }

    public String getTransport() {
        return transport;
    }

    public String getEndpoint() {
        return endpoint;
    }

    public String getTokenReference() {
        return tokenReference;
    }

    /** Parses and validates a manifest with Jackson Core streaming only. */
    public static PluginManifest parse(String json) throws IOException {
        if (json == null || json.trim().length() == 0) {
            throw new IOException("Plugin manifest is empty");
        }
        ManifestFields fields = new ManifestFields();
        JsonParser parser = new JsonFactory().createParser(json);
        try {
            if (parser.nextToken() != JsonToken.START_OBJECT) {
                throw new IOException("Plugin manifest must be a JSON object");
            }
            String fieldName = "";
            while (parser.nextToken() != null) {
                JsonToken token = parser.currentToken();
                if (token == JsonToken.END_OBJECT) {
                    break;
                } else if (token == JsonToken.FIELD_NAME) {
                    fieldName = parser.currentName();
                } else if (token == JsonToken.START_ARRAY) {
                    applyArray(fields, fieldName, readStringArray(parser));
                } else if (token == JsonToken.START_OBJECT) {
                    parser.skipChildren(); // why: unknown structured fields stay forward compatible
                } else if (token == JsonToken.VALUE_STRING) {
                    applyString(fields, fieldName, parser.getText());
                } else if (token == JsonToken.VALUE_TRUE) {
                    applyBoolean(fields, fieldName, true);
                } else if (token == JsonToken.VALUE_FALSE) {
                    applyBoolean(fields, fieldName, false);
                }
            }
        } finally {
            parser.close();
        }
        validate(fields);
        return new PluginManifest(fields);
    }

    private static ArrayList<String> readStringArray(JsonParser parser) throws IOException {
        ArrayList<String> values = new ArrayList<String>();
        JsonToken token = parser.nextToken();
        while (token != null && token != JsonToken.END_ARRAY) {
            if (token == JsonToken.VALUE_STRING) {
                values.add(parser.getText());
            } else if (token == JsonToken.START_OBJECT || token == JsonToken.START_ARRAY) {
                parser.skipChildren(); // why: non-string entries are ignored rather than misread
            }
            token = parser.nextToken();
        }
        if (token == null) {
            throw new IOException("Unterminated array in plugin manifest");
        }
        return values;
    }

    private static void applyString(ManifestFields fields, String name, String value) {
        if ("id".equals(name)) {
            fields.id = value;
        } else if ("name".equals(name)) {
            fields.name = value;
        } else if ("version".equals(name)) {
            fields.version = value;
        } else if ("protocolVersion".equals(name)) {
            fields.protocolVersion = value;
        } else if ("executable".equals(name)) {
            fields.executable = value;
        } else if ("entrypoint".equals(name)) {
            fields.entrypoint = value;
        } else if ("publisher".equals(name)) {
            fields.publisher = value;
        } else if ("license".equals(name)) {
            fields.license = value;
        } else if ("integrity".equals(name)) {
            fields.integrity = value;
        } else if ("transport".equals(name)) {
            fields.transport = value;
        } else if ("endpoint".equals(name)) {
            fields.endpoint = value;
        } else if ("tokenReference".equals(name)) {
            fields.tokenReference = value;
        }
    }

    private static void applyBoolean(ManifestFields fields, String name, boolean value) {
        if ("trusted".equals(name)) {
            fields.trusted = value;
        }
    }

    private static void applyArray(ManifestFields fields, String name, ArrayList<String> values) {
        if ("capabilities".equals(name)) {
            fields.capabilities = values;
        } else if ("permissions".equals(name)) {
            fields.permissions = values;
        } else if ("arguments".equals(name)) {
            fields.arguments = values;
        } else if ("dependencies".equals(name)) {
            fields.dependencies = values;
        }
    }

    private static void validate(ManifestFields fields) throws IOException {
        require(fields.id, "id");
        require(fields.name, "name");
        require(fields.version, "version");
        require(fields.protocolVersion, "protocolVersion");
        require(fields.executable, "executable");
        require(fields.entrypoint, "entrypoint");
        require(fields.publisher, "publisher");
        require(fields.license, "license");
        require(fields.integrity, "integrity");
        if (!SUPPORTED_PROTOCOL_VERSION.equals(fields.protocolVersion)) {
            throw new IOException("Unsupported plugin protocol version '"
                + fields.protocolVersion + "'; expected '" + SUPPORTED_PROTOCOL_VERSION + "'");
        }
        if (!PluginIntegrity.isSha256Hex(fields.integrity)) {
            throw new IOException("Plugin integrity must be a 64-character SHA-256 hex digest");
        }
        if (!"stdio".equals(fields.transport) && !"http".equals(fields.transport)
                && !"websocket".equals(fields.transport)) {
            throw new IOException("Unsupported plugin transport '" + fields.transport
                + "'; expected stdio, http or websocket");
        }
    }

    private static void require(String value, String fieldName) throws IOException {
        if (value == null || value.trim().length() == 0) {
            throw new IOException("Missing required plugin manifest field: " + fieldName);
        }
    }

    private static final class ManifestFields {

        public String id = "";
        public String name = "";
        public String version = "";
        public String protocolVersion = "";
        public ArrayList<String> capabilities = new ArrayList<String>();
        public ArrayList<String> permissions = new ArrayList<String>();
        public String executable = "";
        public String entrypoint = "";
        public ArrayList<String> arguments = new ArrayList<String>();
        public ArrayList<String> dependencies = new ArrayList<String>();
        public String publisher = "";
        public String license = "";
        public String integrity = "";
        public boolean trusted;
        public String transport = "stdio";
        public String endpoint = "";
        public String tokenReference = "";
    }
}
