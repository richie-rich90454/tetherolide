package com.tetherolide.token.adapters;

import com.tetherolide.token.TokenCount;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Tests the bounded tokenizer.json loader and exact BPE counting. */
public class LocalBpeAdapterTest {

    private static String tinyTokenizer() {
        return "{\n"
            + "  \"model\": {\n"
            + "    \"type\": \"BPE\",\n"
            + "    \"unk_token\": \"<unk>\",\n"
            + "    \"byte_fallback\": false,\n"
            + "    \"vocab\": {\"<unk>\": 0, \"a\": 1, \"b\": 2, \"ab\": 3, \"c\": 4, \"abc\": 5},\n"
            + "    \"merges\": [[\"a\", \"b\"], [\"ab\", \"c\"]]\n"
            + "  }\n"
            + "}\n";
    }

    private static String byteFallbackTokenizer() {
        return "{\n"
            + "  \"model\": {\n"
            + "    \"type\": \"BPE\",\n"
            + "    \"unk_token\": \"<unk>\",\n"
            + "    \"byte_fallback\": true,\n"
            + "    \"vocab\": {\"<unk>\": 0, \"a\": 1, \"<0xC3>\": 2, \"<0xA9>\": 3},\n"
            + "    \"merges\": []\n"
            + "  }\n"
            + "}\n";
    }

    private static Path writeTemp(String content) throws Exception {
        Path file = Files.createTempFile("tokenizer", ".json");
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
        return file;
    }

    private static LocalBpeAdapter load(String json) throws Exception {
        Path file = writeTemp(json);
        try {
            return LocalBpeAdapter.load(file, "generic");
        } finally {
            Files.deleteIfExists(file);
        }
    }

    @Test
    public void knownTextMergesToExpectedIds() throws Exception {
        LocalBpeAdapter adapter = load(tinyTokenizer());
        List<Integer> ids = adapter.encode("abc");
        Assertions.assertEquals(1, ids.size());
        Assertions.assertEquals(5, ids.get(0).intValue());
        TokenCount count = adapter.count("abc");
        Assertions.assertEquals(1, count.getCount());
        Assertions.assertTrue(count.isExact());
    }

    @Test
    public void partialMergeStopsAtMissingPair() throws Exception {
        LocalBpeAdapter adapter = load(tinyTokenizer());
        List<Integer> ids = adapter.encode("ab");
        Assertions.assertEquals(1, ids.size());
        Assertions.assertEquals(3, ids.get(0).intValue());
        Assertions.assertEquals(2, adapter.count("ac").getCount());
    }

    @Test
    public void unknownCharactersUseUnkToken() throws Exception {
        LocalBpeAdapter adapter = load(tinyTokenizer());
        List<Integer> ids = adapter.encode("x");
        Assertions.assertEquals(1, ids.size());
        Assertions.assertEquals(0, ids.get(0).intValue());
        Assertions.assertEquals(1, adapter.count("x").getCount());
    }

    @Test
    public void byteFallbackSplitsUnknownCharactersIntoBytes() throws Exception {
        LocalBpeAdapter adapter = load(byteFallbackTokenizer());
        List<Integer> ids = adapter.encode("\u00e9");
        Assertions.assertEquals(2, ids.size());
        Assertions.assertEquals(2, ids.get(0).intValue());
        Assertions.assertEquals(3, ids.get(1).intValue());
        TokenCount count = adapter.count("\u00e9");
        Assertions.assertEquals(2, count.getCount());
        Assertions.assertTrue(count.isExact());
    }

    @Test
    public void addedTokensAreCountedAsOneToken() throws Exception {
        String json = "{\n"
            + "  \"added_tokens\": [{\"id\": 9, \"content\": \"<|end|>\", \"special\": true}],\n"
            + "  \"model\": {\"type\": \"BPE\", \"vocab\": {\"a\": 0, \"b\": 1, \"ab\": 2},\n"
            + "    \"merges\": [[\"a\", \"b\"]]}\n"
            + "}\n";
        LocalBpeAdapter adapter = load(json);
        List<Integer> ids = adapter.encode("a<|end|>ab");
        Assertions.assertEquals(3, ids.size());
        Assertions.assertEquals(0, ids.get(0).intValue());
        Assertions.assertEquals(9, ids.get(1).intValue());
        Assertions.assertEquals(2, ids.get(2).intValue());
        Assertions.assertEquals(3, adapter.count("a<|end|>ab").getCount());
    }

    @Test
    public void emptyAndNullTextCountZero() throws Exception {
        LocalBpeAdapter adapter = load(tinyTokenizer());
        Assertions.assertEquals(0, adapter.count("").getCount());
        Assertions.assertEquals(0, adapter.count(null).getCount());
    }

    @Test
    public void oversizedFileIsRejectedBeforeParsing() throws Exception {
        Path file = Files.createTempFile("tokenizer", ".json");
        RandomAccessFile handle = new RandomAccessFile(file.toFile(), "rw");
        try {
            handle.setLength(LocalBpeAdapter.MAX_FILE_BYTES + 1L);
        } finally {
            handle.close();
        }
        try {
            LocalBpeAdapter.load(file, "generic");
            Assertions.fail("expected the oversized tokenizer to be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        } finally {
            Files.deleteIfExists(file);
        }
    }

    @Test
    public void malformedJsonIsRejected() throws Exception {
        Path file = writeTemp("{ \"model\": ");
        try {
            LocalBpeAdapter.load(file, "generic");
            Assertions.fail("expected malformed JSON to be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        } finally {
            Files.deleteIfExists(file);
        }
    }

    @Test
    public void unsupportedPreTokenizerFallsBackToEstimatedCount() throws Exception {
        String json = "{\n"
            + "  \"pre_tokenizer\": {\"type\": \"Split\", \"pattern\": {\"Regex\": \"\\\\s+\"},\n"
            + "    \"behavior\": \"Isolated\"},\n"
            + "  \"model\": {\"type\": \"BPE\", \"vocab\": {\"a\": 0, \"b\": 1, \"ab\": 2},\n"
            + "    \"merges\": [[\"a\", \"b\"]]}\n"
            + "}\n";
        LocalBpeAdapter adapter = load(json);
        Assertions.assertFalse(adapter.isExact());
        TokenCount count = adapter.count("ab ab");
        Assertions.assertEquals(2, count.getCount());
        Assertions.assertFalse(count.isExact());
    }

    @Test
    public void supportedWhitespacePreTokenizerStaysExact() throws Exception {
        String json = "{\n"
            + "  \"pre_tokenizer\": {\"type\": \"Whitespace\"},\n"
            + "  \"model\": {\"type\": \"BPE\", \"vocab\": {\"h\": 0, \"e\": 1, \"l\": 2,\n"
            + "    \"o\": 3, \"w\": 4, \"r\": 5, \"d\": 6}, \"merges\": []}\n"
            + "}\n";
        LocalBpeAdapter adapter = load(json);
        Assertions.assertTrue(adapter.isExact());
        TokenCount count = adapter.count("hello world");
        Assertions.assertEquals(10, count.getCount());
        Assertions.assertTrue(count.isExact());
    }
}
