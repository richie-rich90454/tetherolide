package com.tetherolide.knowledge;

import com.tetherolide.provider.Json;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Turns local files into knowledge items.
 *
 * <p>Plain text, Markdown, JSON and CSV are stored as text; PDFs are read with
 * {@link PdfTextExtractor}. Every import is bounded by a maximum file size and
 * a maximum item count so a large or hostile file cannot exhaust memory.</p>
 */
public final class KnowledgeImporter {

    public static final long MAX_FILE_BYTES = 8L * 1024 * 1024;
    public static final int MAX_ITEMS = 1000;

    private final PdfTextExtractor pdf;

    public KnowledgeImporter() {
        this.pdf = new PdfTextExtractor();
    }

    /** Imports one file, producing one or more bounded items. */
    public List<KnowledgeItem> importFile(Path file) throws IOException {
        if (file == null) {
            throw new IllegalArgumentException("File is required");
        }
        String name = file.getFileName() == null ? "import" : file.getFileName().toString();
        String lower = name.toLowerCase(Locale.ROOT);
        byte[] data = readBounded(file, name);
        ArrayList<KnowledgeItem> items = new ArrayList<KnowledgeItem>();
        if (lower.endsWith(".pdf")) {
            String text = this.pdf.extract(data);
            items.add(item(stripExtension(name), "pdf", file, text));
            return items;
        }
        String body = new String(data, StandardCharsets.UTF_8);
        if (lower.endsWith(".json")) {
            List<KnowledgeItem> parsed = parseJson(body, name, file);
            if (parsed.size() > 0) {
                return parsed;
            }
        }
        String sourceType;
        if (lower.endsWith(".md") || lower.endsWith(".markdown")) {
            sourceType = "markdown";
        } else if (lower.endsWith(".json")) {
            sourceType = "json";
        } else if (lower.endsWith(".csv")) {
            sourceType = "csv";
        } else {
            sourceType = "text";
        }
        items.add(item(stripExtension(name), sourceType, file, body));
        return items;
    }

    /** Imports many files while keeping the total item count bounded. */
    public List<KnowledgeItem> importFiles(List<Path> files) throws IOException {
        ArrayList<KnowledgeItem> all = new ArrayList<KnowledgeItem>();
        if (files == null) {
            return all;
        }
        for (int index = 0; index < files.size(); index++) {
            List<KnowledgeItem> imported = this.importFile(files.get(index));
            if (all.size() + imported.size() > MAX_ITEMS) {
                throw new IOException("The import would exceed the limit of " + MAX_ITEMS
                    + " items; select fewer or smaller files");
            }
            all.addAll(imported);
        }
        return all;
    }

    private static KnowledgeItem item(String title, String sourceType, Path file, String text) {
        KnowledgeItem item = new KnowledgeItem();
        item.setTitle(title);
        item.setSourceType(sourceType);
        item.setSourceId(file.toAbsolutePath().toString());
        item.setText(text);
        item.setTags(new ArrayList<String>());
        return item;
    }

    private List<KnowledgeItem> parseJson(String body, String name, Path file) throws IOException {
        ArrayList<KnowledgeItem> items = new ArrayList<KnowledgeItem>();
        String itemsJson;
        try {
            itemsJson = Json.field(body, "items");
        } catch (IOException notAnObject) {
            return items;
        }
        if (itemsJson.length() == 0) {
            return items;
        }
        List<String> elements = Json.elements(itemsJson);
        for (int index = 0; index < elements.size(); index++) {
            if (index >= MAX_ITEMS) {
                throw new IOException(name + " has more than " + MAX_ITEMS + " items");
            }
            Map<String, String> fields = Json.object(elements.get(index));
            KnowledgeItem item = new KnowledgeItem();
            String title = fields.get("title");
            item.setTitle(title == null || title.length() == 0 ? name : title);
            String sourceType = fields.get("sourceType");
            item.setSourceType(sourceType == null || sourceType.length() == 0
                ? "import" : sourceType);
            item.setSourceId(joinSource(file, fields.get("sourceId")));
            item.setText(fields.get("text"));
            item.setTags(parseTags(fields.get("tags")));
            item.setFavorite(Json.bool(fields.get("favorite")));
            item.setArchived(Json.bool(fields.get("archived")));
            item.setCreatedAt(Json.number(fields.get("createdAt"), System.currentTimeMillis()));
            items.add(item);
        }
        return items;
    }

    private static String joinSource(Path file, String sourceId) {
        String base = file.toAbsolutePath().toString();
        if (sourceId == null || sourceId.length() == 0) {
            return base;
        }
        return base + "#" + sourceId;
    }

    private static List<String> parseTags(String json) throws IOException {
        ArrayList<String> tags = new ArrayList<String>();
        if (json == null || json.length() == 0) {
            return tags;
        }
        tags.addAll(Json.elements(json));
        return tags;
    }

    private static byte[] readBounded(Path file, String name) throws IOException {
        long size = Files.size(file);
        if (size > MAX_FILE_BYTES) {
            throw new IOException(name + " is larger than the "
                + (MAX_FILE_BYTES / (1024 * 1024)) + " MB import limit");
        }
        InputStream input = Files.newInputStream(file);
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream((int) Math.max(32, size));
            byte[] buffer = new byte[8192];
            long total = 0;
            int read = input.read(buffer);
            while (read >= 0) {
                total += read;
                if (total > MAX_FILE_BYTES) {
                    throw new IOException(name + " is larger than the "
                        + (MAX_FILE_BYTES / (1024 * 1024)) + " MB import limit");
                }
                output.write(buffer, 0, read);
                read = input.read(buffer);
            }
            return output.toByteArray();
        } finally {
            input.close();
        }
    }

    private static String stripExtension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot <= 0 ? fileName : fileName.substring(0, dot);
    }
}
