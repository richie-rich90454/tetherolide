package com.tetherolide.knowledge;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Verifies bounded imports of text, Markdown, JSON, CSV and PDF files. */
public final class KnowledgeImporterTest {

    @TempDir
    Path directory;

    @Test
    public void importsEachSupportedFormat() throws Exception {
        KnowledgeImporter importer = new KnowledgeImporter();
        Path text = write("notes.txt", "plain text body");
        Path markdown = write("readme.md", "# Heading\n\nSome **markdown**.");
        Path json = write("items.json",
            "{\"items\":[{\"title\":\"One\",\"text\":\"alpha\",\"tags\":[\"x\"]},"
            + "{\"title\":\"Two\",\"text\":\"beta\"}]}");
        Path csv = write("table.csv", "name,value\nalpha,1\nbeta,2\n");
        Path pdf = writeBytes("sample.pdf", simplePdf("Imported PDF text"));

        List<KnowledgeItem> textItems = importer.importFile(text);
        Assertions.assertEquals(1, textItems.size());
        Assertions.assertEquals("text", textItems.get(0).getSourceType());
        Assertions.assertEquals("plain text body", textItems.get(0).getText());

        List<KnowledgeItem> markdownItems = importer.importFile(markdown);
        Assertions.assertEquals(1, markdownItems.size());
        Assertions.assertEquals("markdown", markdownItems.get(0).getSourceType());

        List<KnowledgeItem> jsonItems = importer.importFile(json);
        Assertions.assertEquals(2, jsonItems.size());
        Assertions.assertEquals("One", jsonItems.get(0).getTitle());
        Assertions.assertEquals("x", jsonItems.get(0).getTags().get(0));

        List<KnowledgeItem> csvItems = importer.importFile(csv);
        Assertions.assertEquals(1, csvItems.size());
        Assertions.assertEquals("csv", csvItems.get(0).getSourceType());
        Assertions.assertTrue(csvItems.get(0).getText().contains("alpha,1"));

        List<KnowledgeItem> pdfItems = importer.importFile(pdf);
        Assertions.assertEquals(1, pdfItems.size());
        Assertions.assertEquals("pdf", pdfItems.get(0).getSourceType());
        Assertions.assertTrue(pdfItems.get(0).getText().contains("Imported PDF text"),
            "text was: " + pdfItems.get(0).getText());
    }

    @Test
    public void rejectsFilesOverTheSizeLimit() throws Exception {
        Path big = directory.resolve("big.txt");
        Files.write(big, new byte[(int) KnowledgeImporter.MAX_FILE_BYTES + 1]);
        final KnowledgeImporter importer = new KnowledgeImporter();
        IOException error = Assertions.assertThrows(IOException.class,
            new org.junit.jupiter.api.function.Executable() {
                public void execute() throws Throwable {
                    importer.importFile(big);
                }
            });
        Assertions.assertTrue(error.getMessage().contains("limit"),
            "message was: " + error.getMessage());
    }

    @Test
    public void rejectsMoreItemsThanTheLimit() throws Exception {
        StringBuilder json = new StringBuilder("{\"items\":[");
        for (int index = 0; index <= KnowledgeImporter.MAX_ITEMS; index++) {
            if (index > 0) {
                json.append(',');
            }
            json.append("{\"title\":\"Item ").append(index).append("\",\"text\":\"body\"}");
        }
        json.append("]}");
        final Path file = write("many.json", json.toString());
        final KnowledgeImporter importer = new KnowledgeImporter();
        Assertions.assertThrows(IOException.class,
            new org.junit.jupiter.api.function.Executable() {
                public void execute() throws Throwable {
                    importer.importFile(file);
                }
            });
    }

    @Test
    public void boundedImportFilesAggregatesResults() throws Exception {
        ArrayList<Path> files = new ArrayList<Path>();
        files.add(write("one.txt", "first"));
        files.add(write("two.md", "second"));
        List<KnowledgeItem> imported = new KnowledgeImporter().importFiles(files);
        Assertions.assertEquals(2, imported.size());
    }

    private Path write(String name, String contents) throws IOException {
        return writeBytes(name, contents.getBytes(StandardCharsets.UTF_8));
    }

    private Path writeBytes(String name, byte[] contents) throws IOException {
        Path file = this.directory.resolve(name);
        Files.write(file, contents);
        return file;
    }

    private static byte[] simplePdf(String text) {
        StringBuilder document = new StringBuilder();
        document.append("%PDF-1.4\n");
        document.append("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");
        document.append("2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n");
        document.append("3 0 obj\n<< /Type /Page /Parent 2 0 R /Contents 4 0 R >>\nendobj\n");
        String content = "BT (" + text + ") Tj ET";
        document.append("4 0 obj\n<< /Length ").append(content.length()).append(" >>\n");
        document.append("stream\n").append(content);
        document.append("\nendstream\nendobj\ntrailer << /Root 1 0 R >>\n%%EOF\n");
        return document.toString().getBytes(StandardCharsets.ISO_8859_1);
    }
}
