package com.tetherolide.knowledge;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.Deflater;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies the dependency-free PDF text reader on generated documents. */
public final class PdfTextExtractorTest {

    @Test
    public void readsUncompressedContentStream() throws Exception {
        byte[] document = pdf("BT /F1 24 Tf 100 700 Td (Hello PDF) Tj ET", false);
        String text = new PdfTextExtractor().extract(document);
        Assertions.assertTrue(text.contains("Hello PDF"), "extracted: " + text);
    }

    @Test
    public void readsFlateEncodedContentStream() throws Exception {
        byte[] document = pdf("BT 72 720 Td (Compressed text) Tj ET", true);
        String text = new PdfTextExtractor().extract(document);
        Assertions.assertTrue(text.contains("Compressed text"), "extracted: " + text);
    }

    @Test
    public void decodesStringEscapes() throws Exception {
        byte[] document = pdf("BT (Line \\(one\\)\\nTwo) Tj ET", false);
        String text = new PdfTextExtractor().extract(document);
        Assertions.assertTrue(text.contains("Line (one)"), "extracted: " + text);
        Assertions.assertTrue(text.contains("Two"), "extracted: " + text);
    }

    @Test
    public void rejectsEncryptedPdfClearly() throws Exception {
        String encrypted = new String(pdf("BT (secret) Tj ET", false),
            StandardCharsets.ISO_8859_1)
            .replace("trailer << /Root 1 0 R >>",
                "trailer << /Root 1 0 R /Encrypt 5 0 R >>");
        byte[] document = encrypted.getBytes(StandardCharsets.ISO_8859_1);
        IOException error = Assertions.assertThrows(IOException.class,
            new org.junit.jupiter.api.function.Executable() {
                public void execute() throws Throwable {
                    new PdfTextExtractor().extract(document);
                }
            });
        Assertions.assertTrue(error.getMessage().contains("Encrypted"),
            "message was: " + error.getMessage());
    }

    @Test
    public void rejectsNonPdfInput() {
        final byte[] plain = "just some text".getBytes(StandardCharsets.UTF_8);
        Assertions.assertThrows(IOException.class,
            new org.junit.jupiter.api.function.Executable() {
                public void execute() throws Throwable {
                    new PdfTextExtractor().extract(plain);
                }
            });
    }

    @Test
    public void rejectsTooManyPages() {
        StringBuilder document = new StringBuilder("%PDF-1.4\n");
        for (int index = 0; index <= PdfTextExtractor.MAX_PAGES; index++) {
            document.append("<< /Type /Page >>\n");
        }
        final byte[] bytes = document.toString().getBytes(StandardCharsets.ISO_8859_1);
        IOException error = Assertions.assertThrows(IOException.class,
            new org.junit.jupiter.api.function.Executable() {
                public void execute() throws Throwable {
                    new PdfTextExtractor().extract(bytes);
                }
            });
        Assertions.assertTrue(error.getMessage().contains("pages"),
            "message was: " + error.getMessage());
    }

    private static byte[] pdf(String content, boolean compress) throws IOException {
        byte[] contentBytes = content.getBytes(StandardCharsets.ISO_8859_1);
        byte[] stored = compress ? deflate(contentBytes) : contentBytes;
        String filter = compress ? " /Filter /FlateDecode" : "";
        StringBuilder header = new StringBuilder();
        header.append("%PDF-1.4\n");
        header.append("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");
        header.append("2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n");
        header.append("3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] ")
            .append("/Contents 4 0 R >>\nendobj\n");
        header.append("4 0 obj\n<< /Length ").append(stored.length).append(filter)
            .append(" >>\nstream\n");
        String footer = "\nendstream\nendobj\ntrailer << /Root 1 0 R >>\n%%EOF\n";
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        output.write(header.toString().getBytes(StandardCharsets.ISO_8859_1));
        output.write(stored);
        output.write(footer.getBytes(StandardCharsets.ISO_8859_1));
        return output.toByteArray();
    }

    private static byte[] deflate(byte[] input) {
        Deflater deflater = new Deflater();
        deflater.setInput(input);
        deflater.finish();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[1024];
        while (!deflater.finished()) {
            int written = deflater.deflate(buffer);
            output.write(buffer, 0, written);
        }
        deflater.end();
        return output.toByteArray();
    }
}
