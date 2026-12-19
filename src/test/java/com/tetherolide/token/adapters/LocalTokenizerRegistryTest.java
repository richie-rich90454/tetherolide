package com.tetherolide.token.adapters;

import com.tetherolide.token.TokenCount;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Tests local tokenizer registration priority inside the registry. */
public class LocalTokenizerRegistryTest {

    private static String tinyTokenizer() {
        return "{\n"
            + "  \"model\": {\n"
            + "    \"type\": \"BPE\",\n"
            + "    \"unk_token\": \"<unk>\",\n"
            + "    \"vocab\": {\"<unk>\": 0, \"a\": 1, \"b\": 2, \"ab\": 3},\n"
            + "    \"merges\": [[\"a\", \"b\"]]\n"
            + "  }\n"
            + "}\n";
    }

    private static Path writeTemp(String content) throws Exception {
        Path file = Files.createTempFile("tokenizer", ".json");
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
        return file;
    }

    @Test
    public void absentConfigurationKeepsHeuristicBehavior() {
        TokenizerRegistry registry = new TokenizerRegistry(null);
        Assertions.assertFalse(registry.adapterFor("generic").isExact());
        Assertions.assertFalse(registry.adapterFor("gpt-4o").isExact());
        Assertions.assertEquals(1, registry.adapterFor("generic").count("abcd").getCount());
    }

    @Test
    public void configuredLocalTokenizerWinsForItsFamily() throws Exception {
        Path file = writeTemp(tinyTokenizer());
        try {
            TokenizerRegistry registry = new TokenizerRegistry(null, file.toString(), "generic");
            TokenizerAdapter adapter = registry.adapterFor("generic");
            Assertions.assertTrue(adapter instanceof LocalBpeAdapter);
            Assertions.assertTrue(adapter.isExact());
            Assertions.assertEquals(1, adapter.count("ab").getCount());
        } finally {
            Files.deleteIfExists(file);
        }
    }

    @Test
    public void localTokenizerIsTheFallbackForANamedFamily() throws Exception {
        Path file = writeTemp(tinyTokenizer());
        try {
            TokenizerRegistry registry = new TokenizerRegistry(null, file.toString(), "llama");
            TokenCount count = registry.adapterFor("llama-3").count("ab");
            Assertions.assertEquals(1, count.getCount());
            Assertions.assertTrue(count.isExact());
        } finally {
            Files.deleteIfExists(file);
        }
    }

    @Test
    public void arbitraryTokenizerIdIsAnExactKey() throws Exception {
        Path file = writeTemp(tinyTokenizer());
        try {
            TokenizerRegistry registry = new TokenizerRegistry(null, file.toString(), "my-tokenizer");
            TokenizerAdapter adapter = registry.adapterFor("my-tokenizer");
            Assertions.assertTrue(adapter instanceof LocalBpeAdapter);
            Assertions.assertEquals("my-tokenizer", adapter.familyId());
        } finally {
            Files.deleteIfExists(file);
        }
    }

    @Test
    public void officialCountStillBeatsTheLocalTokenizer() throws Exception {
        Path file = writeTemp(tinyTokenizer());
        try {
            TokenizerRegistry registry =
                new TokenizerRegistry(new FixedCountSource(7), file.toString(), "gpt");
            TokenCount count = registry.adapterFor("gpt-4o").count("ab");
            Assertions.assertEquals(7, count.getCount());
            Assertions.assertTrue(count.isExact());
        } finally {
            Files.deleteIfExists(file);
        }
    }

    @Test
    public void missingLocalFileIsReported() {
        Path missing = Path.of("does-not-exist", "tokenizer.json");
        try {
            new TokenizerRegistry(null, missing.toString(), "generic");
            Assertions.fail("expected a missing tokenizer file to be reported");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }
}
