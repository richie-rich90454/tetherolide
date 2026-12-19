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

/**
 * Bounded on-disk history of comparison sides as a JSON array. The newest
 * {@link #MAX_ENTRIES} entries are kept and every write replaces the file atomically.
 */
public final class ComparisonStore {

    public static final int MAX_ENTRIES = 200;

    private static final JsonFactory FACTORY = new JsonFactory();

    private final Path path;
    private final int capacity;

    public ComparisonStore(Path filePath) {
        this(filePath, MAX_ENTRIES);
    }

    public ComparisonStore(Path filePath, int capacityValue) {
        if (filePath == null) {
            throw new IllegalArgumentException("Comparison file path is required");
        }
        this.path = filePath;
        this.capacity = capacityValue > 0 ? capacityValue : MAX_ENTRIES;
    }

    public Path getPath() {
        return this.path;
    }

    public int getCapacity() {
        return this.capacity;
    }

    public synchronized List<ComparisonEntry> load() throws IOException {
        ArrayList<ComparisonEntry> entries = new ArrayList<ComparisonEntry>();
        if (!Files.exists(this.path)) {
            return entries;
        }
        JsonParser parser = FACTORY.createParser(this.path.toFile());
        try {
            if (parser.nextToken() != JsonToken.START_ARRAY) {
                throw new IOException("Comparison file must contain a JSON array");
            }
            JsonToken token = parser.nextToken();
            while (token == JsonToken.START_OBJECT) {
                entries.add(this.readEntry(parser));
                token = parser.nextToken();
            }
        } finally {
            parser.close();
        }
        return entries;
    }

    public synchronized void save(List<ComparisonEntry> entries) throws IOException {
        if (entries == null) {
            throw new IllegalArgumentException("Comparison entry list is required");
        }
        Path parent = this.path.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        ArrayList<ComparisonEntry> bounded = this.bounded(entries);
        Path temporary = this.path.resolveSibling(this.path.getFileName().toString() + ".tmp");
        JsonGenerator generator = FACTORY.createGenerator(temporary.toFile(), JsonEncoding.UTF8);
        try {
            generator.writeStartArray();
            for (int index = 0; index < bounded.size(); index++) {
                this.writeEntry(generator, bounded.get(index));
            }
            generator.writeEndArray();
        } finally {
            generator.close();
        }
        this.replace(temporary);
    }

    /** Appends one entry, dropping the oldest when the bound is reached. */
    public synchronized List<ComparisonEntry> append(ComparisonEntry entry) throws IOException {
        if (entry == null) {
            throw new IllegalArgumentException("Comparison entry is required");
        }
        ArrayList<ComparisonEntry> entries = new ArrayList<ComparisonEntry>(this.load());
        entries.add(entry);
        ArrayList<ComparisonEntry> bounded = this.bounded(entries);
        this.save(bounded);
        return bounded;
    }

    public synchronized void clear() throws IOException {
        this.save(new ArrayList<ComparisonEntry>());
    }

    private ArrayList<ComparisonEntry> bounded(List<ComparisonEntry> entries) {
        ArrayList<ComparisonEntry> kept = new ArrayList<ComparisonEntry>(entries);
        while (kept.size() > this.capacity) {
            kept.remove(0);
        }
        return kept;
    }

    private void writeEntry(JsonGenerator generator, ComparisonEntry entry) throws IOException {
        generator.writeStartObject();
        generator.writeStringField("modelId", entry.getModelId());
        generator.writeStringField("providerId", entry.getProviderId());
        generator.writeNumberField("latencyMillis", entry.getLatencyMillis());
        generator.writeNumberField("promptTokens", entry.getPromptTokens());
        generator.writeNumberField("completionTokens", entry.getCompletionTokens());
        generator.writeNumberField("cachedTokens", entry.getCachedTokens());
        generator.writeStringField("finishReason", entry.getFinishReason());
        generator.writeStringField("output", entry.getOutput());
        generator.writeStringField("error", entry.getError());
        generator.writeNumberField("timestamp", entry.getTimestamp());
        generator.writeEndObject();
    }

    private ComparisonEntry readEntry(JsonParser parser) throws IOException {
        ComparisonEntry entry = new ComparisonEntry();
        JsonToken token = parser.nextToken();
        while (token != null && token != JsonToken.END_OBJECT) {
            String field = parser.currentName();
            JsonToken value = parser.nextToken();
            if (!readField(entry, parser, field, value)) {
                parser.skipChildren();
            }
            token = parser.nextToken();
        }
        return entry;
    }

    private static boolean readField(ComparisonEntry entry, JsonParser parser,
                                     String field, JsonToken value) throws IOException {
        if (value == JsonToken.VALUE_STRING) {
            return readStringField(entry, parser, field);
        }
        if (value == JsonToken.VALUE_NUMBER_INT) {
            return readNumberField(entry, parser, field);
        }
        return false;
    }

    private static boolean readStringField(ComparisonEntry entry, JsonParser parser,
                                           String field) throws IOException {
        if ("modelId".equals(field)) {
            entry.setModelId(parser.getText());
        } else if ("providerId".equals(field)) {
            entry.setProviderId(parser.getText());
        } else if ("finishReason".equals(field)) {
            entry.setFinishReason(parser.getText());
        } else if ("output".equals(field)) {
            entry.setOutput(parser.getText());
        } else if ("error".equals(field)) {
            entry.setError(parser.getText());
        } else {
            return false;
        }
        return true;
    }

    private static boolean readNumberField(ComparisonEntry entry, JsonParser parser,
                                           String field) throws IOException {
        if ("latencyMillis".equals(field)) {
            entry.setLatencyMillis(parser.getLongValue());
        } else if ("promptTokens".equals(field)) {
            entry.setPromptTokens(parser.getLongValue());
        } else if ("completionTokens".equals(field)) {
            entry.setCompletionTokens(parser.getLongValue());
        } else if ("cachedTokens".equals(field)) {
            entry.setCachedTokens(parser.getLongValue());
        } else if ("timestamp".equals(field)) {
            entry.setTimestamp(parser.getLongValue());
        } else {
            return false;
        }
        return true;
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
