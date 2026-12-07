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

/** Verifies paged previews and honest bulk-operation counts. */
public final class KnowledgeServiceTest {

    @TempDir
    Path directory;

    private Database database;
    private KnowledgeService service;

    @BeforeEach
    public void setUp() throws Exception {
        this.database = new Database(this.directory);
        this.database.migrate();
        this.service = new KnowledgeService(new KnowledgeRepository(this.database));
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
    }

    @Test
    public void previewPagesLargeItems() {
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < 45; index++) {
            text.append("0123456789");
        }
        KnowledgeItem item = this.service.add("Long", "note", "", text.toString(),
            new ArrayList<String>());

        KnowledgePage first = this.service.page(item.getId(), 0, 100);
        Assertions.assertEquals(100, first.getText().length());
        Assertions.assertEquals(1, first.getPageNumber());
        Assertions.assertEquals(5, first.getPageCount());
        Assertions.assertFalse(first.hasPrevious());
        Assertions.assertTrue(first.hasNext());

        KnowledgePage second = this.service.page(item.getId(), 100, 100);
        Assertions.assertEquals(2, second.getPageNumber());
        Assertions.assertTrue(second.hasPrevious());

        KnowledgePage last = this.service.page(item.getId(), 400, 100);
        Assertions.assertEquals(50, last.getText().length());
        Assertions.assertFalse(last.hasNext());

        KnowledgePage clamped = this.service.page(item.getId(), 10000, 100);
        Assertions.assertEquals(0, clamped.getText().length());
        Assertions.assertEquals(450, clamped.getOffset());

        KnowledgePage missing = this.service.page(UUID.randomUUID(), 0, 100);
        Assertions.assertEquals(0, missing.getTotalLength());
        Assertions.assertEquals(0, missing.getText().length());
    }

    @Test
    public void bulkOperationsReportRealCounts() {
        KnowledgeItem first = this.service.add("First", "note", "", "one",
            Arrays.asList("shared"));
        KnowledgeItem second = this.service.add("Second", "note", "", "two",
            new ArrayList<String>());
        KnowledgeItem third = this.service.add("Third", "note", "", "three",
            new ArrayList<String>());

        ArrayList<UUID> ids = new ArrayList<UUID>();
        ids.add(first.getId());
        ids.add(second.getId());
        ids.add(UUID.randomUUID());

        Assertions.assertEquals(2, this.service.archiveAll(ids, true));
        Assertions.assertTrue(this.service.find(first.getId()).isArchived());
        Assertions.assertTrue(this.service.find(second.getId()).isArchived());
        Assertions.assertFalse(this.service.find(third.getId()).isArchived());

        Assertions.assertEquals(1, this.service.addTagAll(ids, "shared"));
        Assertions.assertTrue(this.service.find(second.getId()).getTags()
            .contains("shared"));
        Assertions.assertEquals(0, this.service.addTagAll(ids, "shared"));

        Assertions.assertEquals(2, this.service.deleteAll(ids));
        Assertions.assertNull(this.service.find(first.getId()));
        Assertions.assertNull(this.service.find(second.getId()));
        Assertions.assertNotNull(this.service.find(third.getId()));
        Assertions.assertEquals(0, this.service.deleteAll(null));
    }
}
