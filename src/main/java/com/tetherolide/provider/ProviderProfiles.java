package com.tetherolide.provider;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.tetherolide.domain.ProviderDescriptor;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/** Loads built-in provider profiles from the classpath. */
public final class ProviderProfiles {

    private static final String RESOURCE = "provider-profiles/profiles.json";

    private ProviderProfiles() {
    }

    public static List<ProviderDescriptor> load() throws IOException {
        InputStream stream = ProviderProfiles.class.getClassLoader().getResourceAsStream(RESOURCE);
        if (stream == null) {
            throw new IOException("Provider profile resource is missing: " + RESOURCE);
        }
        try {
            return parse(stream);
        } finally {
            stream.close();
        }
    }

    /** Expected O(1) HashMap lookup after building the index. */
    public static ProviderDescriptor find(String id) throws IOException {
        List<ProviderDescriptor> profiles = load();
        HashMap<String, ProviderDescriptor> index = new HashMap<String, ProviderDescriptor>();
        for (int position = 0; position < profiles.size(); position++) {
            ProviderDescriptor profile = profiles.get(position);
            index.put(profile.getId(), profile);
        }
        return index.get(id);
    }

    private static List<ProviderDescriptor> parse(InputStream stream) throws IOException {
        ArrayList<ProviderDescriptor> profiles = new ArrayList<ProviderDescriptor>();
        JsonParser parser = Json.factory().createParser(stream);
        try {
            if (parser.nextToken() != JsonToken.START_ARRAY) {
                throw new IOException("Provider profiles must be a JSON array");
            }
            JsonToken token = parser.nextToken();
            while (token != null && token != JsonToken.END_ARRAY) {
                if (token != JsonToken.START_OBJECT) {
                    throw new IOException("Each provider profile must be a JSON object");
                }
                profiles.add(readProfile(parser));
                token = parser.nextToken();
            }
            if (token == null) {
                throw new IOException("Truncated provider profiles");
            }
            return profiles;
        } finally {
            parser.close();
        }
    }

    private static ProviderDescriptor readProfile(JsonParser parser) throws IOException {
        ProviderDescriptor profile = new ProviderDescriptor();
        JsonToken token = parser.nextToken();
        while (token != null && token != JsonToken.END_OBJECT) {
            String name = parser.getCurrentName();
            JsonToken value = parser.nextToken();
            if ("id".equals(name)) {
                profile.setId(readText(parser, value));
            } else if ("displayName".equals(name)) {
                profile.setDisplayName(readText(parser, value));
            } else if ("protocol".equals(name)) {
                profile.setProtocol(readText(parser, value));
            } else if ("baseUrl".equals(name)) {
                profile.setBaseUrl(readText(parser, value));
            } else if ("authType".equals(name)) {
                profile.setAuthType(readText(parser, value));
            } else if ("modelsPath".equals(name)) {
                profile.setModelsPath(readText(parser, value));
            } else if ("metadataJson".equals(name)) {
                profile.setMetadataJson(readText(parser, value));
            } else if ("builtIn".equals(name)) {
                profile.setBuiltIn(value == JsonToken.VALUE_TRUE);
            } else {
                parser.skipChildren();
            }
            token = parser.nextToken();
        }
        if (token == null) {
            throw new IOException("Truncated provider profile");
        }
        return profile;
    }

    private static String readText(JsonParser parser, JsonToken token) throws IOException {
        if (token == JsonToken.VALUE_NULL || token == null) {
            return "";
        }
        return parser.getText();
    }
}
