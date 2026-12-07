package com.tetherolide.knowledge;

import com.tetherolide.provider.Json;
import java.io.StringWriter;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies the streaming JSON and Markdown exporters. */
public final class KnowledgeExporterTest {

    @Test
    public void jsonStreamsEveryItemAsValidJson() throws Exception {
        StringWriter output = new StringWriter();
        KnowledgeExporter exporter = KnowledgeExporter.json(output);
        exporter.sink().accept(item("First", "alpha", "one"));
        exporter.sink().accept(item("Second", "beta", "two"));

        Assertions.assertEquals(2, exporter.finish());
        String json = output.toString();
        String items = Json.field(json, "items");
        List<String> elements = Json.elements(items);
        Assertions.assertEquals(2, elements.size());
        Assertions.assertEquals("First", Json.field(elements.get(0), "title"));
        Assertions.assertEquals("beta", Json.field(elements.get(1), "text"));
    }

    @Test
    public void emptyJsonExportIsStillValid() throws Exception {
        StringWriter output = new StringWriter();
        KnowledgeExporter exporter = KnowledgeExporter.json(output);
        Assertions.assertEquals(0, exporter.finish());
        Assertions.assertEquals(0, Json.elements(Json.field(output.toString(), "items")).size());
    }

    @Test
    public void markdownWritesTitleTagsAndBody() throws Exception {
        StringWriter output = new StringWriter();
        KnowledgeExporter exporter = KnowledgeExporter.markdown(output);
        exporter.sink().accept(item("Reading list", "the body", "book", "notes"));
        Assertions.assertEquals(1, exporter.finish());
        String markdown = output.toString();
        Assertions.assertTrue(markdown.contains("# Reading list"), markdown);
        Assertions.assertTrue(markdown.contains("- Tags: book, notes"), markdown);
        Assertions.assertTrue(markdown.contains("the body"), markdown);
    }

    private static KnowledgeItem item(String title, String text, String... tags) {
        KnowledgeItem item = new KnowledgeItem();
        item.setTitle(title);
        item.setText(text);
        item.setTags(Arrays.asList(tags));
        return item;
    }
}
