package com.tetherolide.knowledge;

import com.tetherolide.storage.Database;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Verifies collection persistence, membership filters, counts and streaming export. */
public final class KnowledgeCollectionTest {

    @TempDir
    Path directory;

    private Database database;
    private KnowledgeRepository knowledge;
    private KnowledgeCollectionRepository collections;

    @BeforeEach
    public void setUp() throws Exception {
        this.database = new Database(this.directory);
        this.database.migrate();
        this.knowledge = new KnowledgeRepository(this.database);
        this.collections = new KnowledgeCollectionRepository(this.database);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
    }

    @Test
    public void collectionCrudAndCachedCounts() {
        KnowledgeCollection reading = this.collections.create("Reading");
        KnowledgeCollection research = this.collections.create("Research");
        Assertions.assertEquals(2, this.collections.count());
        Assertions.assertEquals("Reading", this.collections.list(10, 0).get(0).getName());

        Assertions.assertTrue(this.collections.rename(reading.getId(), "Reading list"));
        Assertions.assertEquals("Reading list",
            this.collections.list(10, 0).get(0).getName());
        Assertions.assertFalse(this.collections.rename(UUID.randomUUID(), "Missing"));

        Assertions.assertTrue(this.collections.delete(research.getId()));
        Assertions.assertEquals(1, this.collections.count());
        Assertions.assertFalse(this.collections.delete(research.getId()));
        Assertions.assertThrows(IllegalArgumentException.class,
            new org.junit.jupiter.api.function.Executable() {
                public void execute() {
                    collections.create("  ");
                }
            });
    }

    @Test
    public void membershipTagAndTextFilters() {
        KnowledgeItem first = item("Java notes", "arrays and memory", "java", "cs");
        KnowledgeItem second = item("Database notes", "inverted index", "database");
        KnowledgeCollection collection = this.collections.create("Study");

        Assertions.assertTrue(this.collections.addItem(collection.getId(), first.getId()));
        Assertions.assertFalse(this.collections.addItem(collection.getId(), first.getId()));
        Assertions.assertTrue(this.collections.addItem(collection.getId(), second.getId()));
        Assertions.assertEquals(2, this.collections.countItems(collection.getId()));

        Assertions.assertEquals(2,
            this.collections.items(collection.getId(), null, null, 10, 0).size());
        Assertions.assertEquals(1,
            this.collections.items(collection.getId(), null, "java", 10, 0).size());
        Assertions.assertEquals(1,
            this.collections.items(collection.getId(), "inverted", null, 10, 0).size());
        Assertions.assertEquals(1,
            this.collections.countItems(collection.getId(), "inverted", null));

        Assertions.assertTrue(this.collections.removeItem(collection.getId(), second.getId()));
        Assertions.assertEquals(1, this.collections.countItems(collection.getId()));
        Assertions.assertEquals(1,
            this.collections.collectionsForItem(first.getId()).size());
        Assertions.assertEquals(0,
            this.collections.collectionsForItem(second.getId()).size());
    }

    @Test
    public void exportCollectionStreamsEveryMember() {
        KnowledgeCollection collection = this.collections.create("Export me");
        for (int index = 0; index < 3; index++) {
            KnowledgeItem item = item("Title " + index, "body " + index);
            this.collections.addItem(collection.getId(), item.getId());
        }
        final ArrayList<KnowledgeItem> collected = new ArrayList<KnowledgeItem>();
        this.collections.exportCollection(collection.getId(), 2,
            new KnowledgeRepository.ExportSink() {
                public void accept(KnowledgeItem item) {
                    collected.add(item);
                }
            });
        Assertions.assertEquals(3, collected.size());
    }

    @Test
    public void queriesAreBounded() {
        KnowledgeCollection collection = this.collections.create("Bounded");
        Assertions.assertEquals(0, this.collections.list(0, 0).size());
        Assertions.assertEquals(0,
            this.collections.items(collection.getId(), null, null, -5, 0).size());
        Assertions.assertEquals(0, this.collections.countItems(null));
        Assertions.assertEquals(0,
            this.collections.items(null, null, null, 10, 0).size());
    }

    private KnowledgeItem item(String title, String text, String... tags) {
        KnowledgeItem item = new KnowledgeItem();
        item.setTitle(title);
        item.setText(text);
        item.setTags(Arrays.asList(tags));
        this.knowledge.save(item);
        return item;
    }
}
