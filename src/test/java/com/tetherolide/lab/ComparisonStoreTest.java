package com.tetherolide.lab;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verifies the bounded comparison history round trips through JSON on disk. */
public final class ComparisonStoreTest {

    private Path directory;

    @BeforeEach
    public void setUp() throws IOException {
        this.directory = Files.createTempDirectory("tetherolide-comparisons-");
    }

    @AfterEach
    public void tearDown() {
        deleteTree(this.directory.toFile());
    }

    @Test
    public void roundTripPreservesEveryField() throws IOException {
        ComparisonEntry entry = new ComparisonEntry();
        entry.setModelId("model-a");
        entry.setProviderId("provider-a");
        entry.setLatencyMillis(123L);
        entry.setPromptTokens(10L);
        entry.setCompletionTokens(5L);
        entry.setCachedTokens(2L);
        entry.setFinishReason("stop");
        entry.setOutput("Say \"hello\"\nthen stop");
        entry.setError("none");
        entry.setTimestamp(9876543210L);
        ArrayList<ComparisonEntry> saved = new ArrayList<ComparisonEntry>();
        saved.add(entry);

        ComparisonStore store = new ComparisonStore(this.directory.resolve("comparisons.json"));
        store.save(saved);
        List<ComparisonEntry> loaded = store.load();

        Assertions.assertEquals(1, loaded.size());
        ComparisonEntry restored = loaded.get(0);
        Assertions.assertEquals("model-a", restored.getModelId());
        Assertions.assertEquals("provider-a", restored.getProviderId());
        Assertions.assertEquals(123L, restored.getLatencyMillis());
        Assertions.assertEquals(10L, restored.getPromptTokens());
        Assertions.assertEquals(5L, restored.getCompletionTokens());
        Assertions.assertEquals(2L, restored.getCachedTokens());
        Assertions.assertEquals(15L, restored.getTotalTokens());
        Assertions.assertEquals("stop", restored.getFinishReason());
        Assertions.assertEquals("Say \"hello\"\nthen stop", restored.getOutput());
        Assertions.assertEquals("none", restored.getError());
        Assertions.assertEquals(9876543210L, restored.getTimestamp());
    }

    @Test
    public void appendKeepsNewestEntriesWithinBound() throws IOException {
        ComparisonStore store = new ComparisonStore(this.directory.resolve("bounded.json"), 3);
        for (int index = 0; index < 5; index++) {
            ComparisonEntry entry = new ComparisonEntry();
            entry.setModelId("model-" + index);
            store.append(entry);
        }

        List<ComparisonEntry> loaded = store.load();
        Assertions.assertEquals(3, loaded.size());
        Assertions.assertEquals("model-2", loaded.get(0).getModelId());
        Assertions.assertEquals("model-3", loaded.get(1).getModelId());
        Assertions.assertEquals("model-4", loaded.get(2).getModelId());
        Assertions.assertFalse(Files.exists(this.directory.resolve("bounded.json.tmp")));
    }

    @Test
    public void defaultCapacityIsTwoHundred() {
        Assertions.assertEquals(200, ComparisonStore.MAX_ENTRIES);
        ComparisonStore store = new ComparisonStore(this.directory.resolve("default.json"));
        Assertions.assertEquals(200, store.getCapacity());
    }

    @Test
    public void missingFileLoadsEmptyList() throws IOException {
        ComparisonStore store = new ComparisonStore(this.directory.resolve("absent.json"));
        Assertions.assertEquals(0, store.load().size());
    }

    @Test
    public void storedOutputIsBounded() {
        StringBuilder longText = new StringBuilder();
        for (int index = 0; index < 3000; index++) {
            longText.append('x');
        }
        ComparisonEntry entry = new ComparisonEntry();
        entry.setOutput(longText.toString());
        Assertions.assertEquals(ComparisonEntry.MAX_OUTPUT_CHARS, entry.getOutput().length());
    }

    @Test
    public void corruptFileIsRejected() throws IOException {
        Path file = this.directory.resolve("corrupt.json");
        Files.write(file, "not json".getBytes("UTF-8"));
        ComparisonStore store = new ComparisonStore(file);
        try {
            store.load();
            Assertions.fail("A corrupt comparison file must not load silently");
        } catch (IOException expected) {
            Assertions.assertTrue(expected.getMessage().length() > 0);
        }
    }

    private static void deleteTree(File file) {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (int index = 0; index < children.length; index++) {
                    deleteTree(children[index]);
                }
            }
        }
        file.delete();
    }
}
