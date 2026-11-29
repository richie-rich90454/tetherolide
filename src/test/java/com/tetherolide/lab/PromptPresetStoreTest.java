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

/** Verifies prompt preset JSON round trips through Jackson Core streaming. */
public final class PromptPresetStoreTest {

    private Path directory;

    @BeforeEach
    public void setUp() throws IOException {
        this.directory = Files.createTempDirectory("tetherolide-presets-");
    }

    @AfterEach
    public void tearDown() {
        deleteTree(this.directory.toFile());
    }

    @Test
    public void roundTripPreservesEveryField() throws IOException {
        PromptPreset first = new PromptPreset();
        first.setId("preset-one");
        first.setName("Explain code");
        first.setPrompt("Explain this code");
        first.setCreatedAt(1234L);
        PromptPreset second = new PromptPreset();
        second.setId("preset-two");
        second.setName("Quote and newline");
        second.setPrompt("Say \"hello\"\nthen stop");
        second.setCreatedAt(9876543210L);
        ArrayList<PromptPreset> saved = new ArrayList<PromptPreset>();
        saved.add(first);
        saved.add(second);

        PromptPresetStore store = new PromptPresetStore(this.directory.resolve("presets.json"));
        store.save(saved);
        List<PromptPreset> loaded = store.load();

        Assertions.assertEquals(2, loaded.size());
        PromptPreset restoredFirst = loaded.get(0);
        Assertions.assertEquals("preset-one", restoredFirst.getId());
        Assertions.assertEquals("Explain code", restoredFirst.getName());
        Assertions.assertEquals("Explain this code", restoredFirst.getPrompt());
        Assertions.assertEquals(1234L, restoredFirst.getCreatedAt());
        PromptPreset restoredSecond = loaded.get(1);
        Assertions.assertEquals("preset-two", restoredSecond.getId());
        Assertions.assertEquals("Say \"hello\"\nthen stop", restoredSecond.getPrompt());
        Assertions.assertEquals(9876543210L, restoredSecond.getCreatedAt());
    }

    @Test
    public void missingFileLoadsEmptyList() throws IOException {
        PromptPresetStore store = new PromptPresetStore(this.directory.resolve("absent.json"));
        Assertions.assertEquals(0, store.load().size());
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
