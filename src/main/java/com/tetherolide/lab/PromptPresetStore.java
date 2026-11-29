package com.tetherolide.lab;

import com.fasterxml.jackson.core.JsonEncoding;
import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/** Reads and writes prompt presets as a JSON array at a caller-supplied path. */
public final class PromptPresetStore {

    private static final JsonFactory FACTORY = new JsonFactory();

    private final Path path;

    public PromptPresetStore(Path filePath) {
        if (filePath == null) {
            throw new IllegalArgumentException("Preset file path is required");
        }
        this.path = filePath;
    }

    public Path path() {
        return this.path;
    }

    public List<PromptPreset> load() throws IOException {
        ArrayList<PromptPreset> presets = new ArrayList<PromptPreset>();
        if (!Files.exists(this.path)) {
            return presets;
        }
        JsonParser parser = FACTORY.createParser(this.path.toFile());
        try {
            if (parser.nextToken() != JsonToken.START_ARRAY) {
                throw new IOException("Prompt preset file must contain a JSON array");
            }
            JsonToken token = parser.nextToken();
            while (token == JsonToken.START_OBJECT) {
                presets.add(this.readPreset(parser));
                token = parser.nextToken();
            }
        } finally {
            parser.close();
        }
        return presets;
    }

    public void save(List<PromptPreset> presets) throws IOException {
        if (presets == null) {
            throw new IllegalArgumentException("Preset list is required");
        }
        Path parent = this.path.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path temporary = this.path.resolveSibling(this.path.getFileName().toString() + ".tmp");
        JsonGenerator generator = FACTORY.createGenerator(temporary.toFile(), JsonEncoding.UTF8);
        try {
            generator.writeStartArray();
            for (int index = 0; index < presets.size(); index++) {
                PromptPreset preset = presets.get(index);
                generator.writeStartObject();
                generator.writeStringField("id", preset.getId());
                generator.writeStringField("name", preset.getName());
                generator.writeStringField("prompt", preset.getPrompt());
                generator.writeNumberField("createdAt", preset.getCreatedAt());
                generator.writeEndObject();
            }
            generator.writeEndArray();
        } finally {
            generator.close();
        }
        this.replace(temporary);
    }

    private PromptPreset readPreset(JsonParser parser) throws IOException {
        PromptPreset preset = new PromptPreset();
        JsonToken token = parser.nextToken();
        while (token != null && token != JsonToken.END_OBJECT) {
            String field = parser.getCurrentName();
            JsonToken value = parser.nextToken();
            if ("id".equals(field) && value == JsonToken.VALUE_STRING) {
                preset.setId(parser.getText());
            } else if ("name".equals(field) && value == JsonToken.VALUE_STRING) {
                preset.setName(parser.getText());
            } else if ("prompt".equals(field) && value == JsonToken.VALUE_STRING) {
                preset.setPrompt(parser.getText());
            } else if ("createdAt".equals(field) && value == JsonToken.VALUE_NUMBER_INT) {
                preset.setCreatedAt(parser.getLongValue());
            } else {
                parser.skipChildren();
            }
            token = parser.nextToken();
        }
        return preset;
    }

    private void replace(Path temporary) throws IOException {
        try {
            Files.move(temporary, this.path, StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException error) {
            Files.move(temporary, this.path, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
