package com.tetherolide.knowledge;

import com.tetherolide.storage.Database;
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

/** Verifies knowledge persistence, inverted-index search and bounded snippets on H2. */
public final class KnowledgeTest {

    private Path directory;
    private Database database;
    private KnowledgeRepository repository;
    private KnowledgeService service;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = Files.createTempDirectory("tetherolide-knowledge-");
        this.database = new Database(this.directory);
        this.database.migrate();
        this.repository = new KnowledgeRepository(this.database);
        this.service = new KnowledgeService(this.repository);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
        deleteTree(this.directory.toFile());
    }

    @Test
    public void crudAndIndexSearchWork() {
        ArrayList<String> tags = new ArrayList<String>();
        tags.add("java");
        tags.add("arrays");
        KnowledgeItem first = this.service.add("Java arrays", "note", "note-1",
            "Arrays store elements in contiguous memory and support indexed access.", tags);
        ArrayList<String> otherTags = new ArrayList<String>();
        otherTags.add("database");
        otherTags.add("search");
        KnowledgeItem second = this.service.add("H2 indexes", "file", "file-2",
            "An inverted index maps terms to document postings.", otherTags);

        KnowledgeItem found = this.service.find(first.getId());
        Assertions.assertNotNull(found);
        Assertions.assertEquals("Java arrays", found.getTitle());
        Assertions.assertEquals("note", found.getSourceType());
        Assertions.assertEquals("note-1", found.getSourceId());
        Assertions.assertEquals(2, found.getTags().size());
        Assertions.assertEquals("java", found.getTags().get(0));

        List<KnowledgeItem> all = this.service.list(10, 0);
        Assertions.assertEquals(2, all.size());
        List<KnowledgeItem> matched = this.service.search("inverted index", 10, 0);
        Assertions.assertEquals(1, matched.size());
        Assertions.assertEquals(second.getId(), matched.get(0).getId());
        Assertions.assertEquals(0, this.service.search("missingword", 10, 0).size());

        Assertions.assertEquals(1, this.service.delete(second.getId()));
        Assertions.assertNull(this.service.find(second.getId()));
        Assertions.assertEquals(0, this.service.search("inverted index", 10, 0).size());
        Assertions.assertEquals(1, this.service.list(10, 0).size());
    }

    @Test
    public void reindexesOnUpdate() {
        ArrayList<String> tags = new ArrayList<String>();
        tags.add("draft");
        KnowledgeItem item = this.service.add("Draft", "note", "note-9",
            "alpha beta gamma", tags);
        item.setText("delta epsilon");
        this.repository.save(item);

        Assertions.assertEquals(0, this.service.search("alpha beta", 10, 0).size());
        Assertions.assertEquals(1, this.service.search("delta epsilon", 10, 0).size());
    }

    @Test
    public void snippetIsBounded() {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < 100; index++) {
            builder.append("word").append(index).append(' ');
        }
        String snippet = this.service.snippet(builder.toString(), "word50", 40);
        Assertions.assertTrue(snippet.length() <= 40, "snippet length was " + snippet.length());
        Assertions.assertTrue(snippet.indexOf('\n') < 0);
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
