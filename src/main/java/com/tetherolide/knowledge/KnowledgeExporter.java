package com.tetherolide.knowledge;

import com.tetherolide.provider.Json;
import java.io.IOException;
import java.io.Writer;

/**
 * Writes knowledge items to a {@link Writer} as they arrive.
 *
 * <p>It plugs into {@link KnowledgeRepository.ExportSink}, so a library or
 * collection export streams page by page instead of materializing every item
 * first. A write failure is remembered and rethrown from {@link #finish()}.</p>
 */
public final class KnowledgeExporter {

    private final Writer writer;
    private final boolean markdown;
    private int count;
    private IOException failure;

    private KnowledgeExporter(Writer writer, boolean markdown) {
        if (writer == null) {
            throw new IllegalArgumentException("Writer is required");
        }
        this.writer = writer;
        this.markdown = markdown;
        this.count = 0;
    }

    public static KnowledgeExporter json(Writer writer) {
        return new KnowledgeExporter(writer, false);
    }

    public static KnowledgeExporter markdown(Writer writer) {
        return new KnowledgeExporter(writer, true);
    }

    /** The sink to hand to an export method. */
    public KnowledgeRepository.ExportSink sink() {
        return new KnowledgeRepository.ExportSink() {
            public void accept(KnowledgeItem item) {
                writeItem(item);
            }
        };
    }

    /** Writes the closing document text, flushes, and returns the item count. */
    public int finish() throws IOException {
        if (!this.markdown) {
            write(this.count == 0 ? "{\"format\":1,\"items\":[]}" : "]}");
        }
        if (this.failure == null) {
            try {
                this.writer.flush();
            } catch (IOException error) {
                this.failure = error;
            }
        }
        if (this.failure != null) {
            throw this.failure;
        }
        return this.count;
    }

    private void writeItem(KnowledgeItem item) {
        if (item == null || this.failure != null) {
            return;
        }
        if (this.markdown) {
            writeMarkdown(item);
        } else {
            writeJson(item);
        }
        this.count++;
    }

    private void writeJson(KnowledgeItem item) {
        StringBuilder output = new StringBuilder();
        output.append(this.count == 0 ? "{\"format\":1,\"items\":[" : ",");
        output.append("{\"title\":").append(Json.quote(item.getTitle()));
        output.append(",\"sourceType\":").append(Json.quote(item.getSourceType()));
        output.append(",\"sourceId\":").append(Json.quote(item.getSourceId()));
        output.append(",\"text\":").append(Json.quote(item.getText()));
        output.append(",\"createdAt\":").append(item.getCreatedAt());
        output.append(",\"updatedAt\":").append(item.getUpdatedAt());
        output.append(",\"favorite\":").append(item.isFavorite());
        output.append(",\"archived\":").append(item.isArchived());
        output.append(",\"tags\":[");
        for (int index = 0; index < item.getTags().size(); index++) {
            if (index > 0) {
                output.append(',');
            }
            output.append(Json.quote(item.getTags().get(index)));
        }
        output.append("]}");
        write(output.toString());
    }

    private void writeMarkdown(KnowledgeItem item) {
        StringBuilder output = new StringBuilder();
        String title = item.getTitle().length() == 0 ? "Untitled" : item.getTitle();
        output.append("# ").append(title).append('\n').append('\n');
        output.append("- Source: ").append(item.getSourceType());
        if (item.getSourceId().length() > 0) {
            output.append(" (").append(item.getSourceId()).append(')');
        }
        output.append('\n');
        if (item.getTags().size() > 0) {
            output.append("- Tags: ");
            for (int index = 0; index < item.getTags().size(); index++) {
                if (index > 0) {
                    output.append(", ");
                }
                output.append(item.getTags().get(index));
            }
            output.append('\n');
        }
        output.append("- Updated: ").append(item.getUpdatedAt()).append('\n');
        output.append('\n').append(item.getText()).append('\n').append('\n');
        output.append("---").append('\n').append('\n');
        write(output.toString());
    }

    private void write(String text) {
        if (this.failure != null) {
            return;
        }
        try {
            this.writer.write(text);
        } catch (IOException error) {
            this.failure = error;
        }
    }
}
