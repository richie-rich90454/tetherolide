package com.tetherolide.knowledge;

import com.tetherolide.storage.Database;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verifies tag/count cache invalidation, paged export, and reused term rows. */
public final class KnowledgeCacheExportTest {

    private Path directory;
    private Database database;
    private KnowledgeRepository repository;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = Files.createTempDirectory("tetherolide-knowledge-cache-");
        this.database = new Database(this.directory);
        this.database.migrate();
        this.repository = new KnowledgeRepository(this.database);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
        deleteTree(this.directory.toFile());
    }

    @Test
    public void tagsCacheReflectsEveryWrite() {
        KnowledgeItem first = item("one", "First", "body", "Beta", "alpha");
        this.repository.save(first);
        Assertions.assertEquals(Arrays.asList("alpha", "Beta"), this.repository.tags());

        KnowledgeItem second = item("two", "Second", "body", "gamma");
        this.repository.save(second);
        Assertions.assertTrue(this.repository.tags().contains("gamma"));

        second.setTags(Arrays.asList("delta"));
        Assertions.assertTrue(this.repository.update(second));
        Assertions.assertTrue(this.repository.tags().contains("delta"));
        Assertions.assertFalse(this.repository.tags().contains("gamma"));

        Assertions.assertEquals(1, this.repository.delete(first.getId()));
        Assertions.assertFalse(this.repository.tags().contains("alpha"));
        Assertions.assertFalse(this.repository.tags().contains("beta"));
    }

    @Test
    public void countCacheReflectsSavesAndFlagChanges() {
        KnowledgeItem first = item("one", "First", "body", "alpha");
        this.repository.save(first);
        Assertions.assertEquals(1, this.repository.count(CountOptions.active(), null));

        KnowledgeItem second = item("two", "Second", "body", "beta");
        this.repository.save(second);
        Assertions.assertEquals(2, this.repository.count(CountOptions.active(), null));

        Assertions.assertTrue(this.repository.setArchived(second.getId(), true));
        Assertions.assertEquals(1, this.repository.count(CountOptions.active(), null));
        Assertions.assertEquals(1, this.repository.count(CountOptions.archived(), null));
    }

    @Test
    public void exportPagesMatchListAllOrderAndSkipArchived() {
        KnowledgeItem archived = null;
        for (int index = 0; index < 5; index++) {
            KnowledgeItem saved = item("item" + index, "Title " + index, "body " + index);
            this.repository.save(saved);
            if (index == 3) {
                archived = saved;
            }
        }
        this.repository.setArchived(archived.getId(), true);

        List<KnowledgeItem> expected =
            this.repository.list(false, false, null, "updated", false, Integer.MAX_VALUE, 0);
        final ArrayList<KnowledgeItem> collected = new ArrayList<KnowledgeItem>();
        this.repository.exportAll(2, new KnowledgeRepository.ExportSink() {
            public void accept(KnowledgeItem item) {
                collected.add(item);
            }
        });

        Assertions.assertEquals(4, expected.size());
        Assertions.assertEquals(expected.size(), collected.size());
        for (int index = 0; index < expected.size(); index++) {
            Assertions.assertEquals(expected.get(index).getId(), collected.get(index).getId());
        }
    }

    @Test
    public void sharedTermsReuseOneRowAndKeepPositions() throws Exception {
        KnowledgeItem first = item("one", "", "shared alpha");
        KnowledgeItem second = item("two", "", "shared beta");
        ArrayList<KnowledgeItem> batch = new ArrayList<KnowledgeItem>();
        batch.add(first);
        batch.add(second);
        this.repository.saveAll(batch);

        Assertions.assertEquals(1, this.termRows("shared"));
        Assertions.assertEquals(2, this.repository.search("shared", 10, 0).size());
        Assertions.assertEquals(Arrays.asList("alpha:1", "shared:0"),
            this.postings(first.getId()));
    }

    private static KnowledgeItem item(String idPart, String title, String text, String... tags) {
        KnowledgeItem item = new KnowledgeItem();
        item.setId(UUID.nameUUIDFromBytes(idPart.getBytes()));
        item.setTitle(title);
        item.setText(text);
        item.setTags(Arrays.asList(tags));
        return item;
    }

    private int termRows(String term) throws SQLException {
        Connection connection = this.database.connection();
        try {
            PreparedStatement statement = connection.prepareStatement(
                "SELECT COUNT(*) FROM search_terms WHERE term = ?");
            try {
                statement.setString(1, term);
                ResultSet result = statement.executeQuery();
                return result.next() ? result.getInt(1) : 0;
            } finally {
                statement.close();
            }
        } finally {
            connection.close();
        }
    }

    private List<String> postings(UUID documentId) throws SQLException {
        ArrayList<String> rows = new ArrayList<String>();
        Connection connection = this.database.connection();
        try {
            PreparedStatement statement = connection.prepareStatement(
                "SELECT t.term, p.position FROM search_postings p "
                + "JOIN search_terms t ON t.id = p.term_id "
                + "WHERE p.document_id = ? ORDER BY t.term, p.position");
            try {
                statement.setBytes(1, bytes(documentId));
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    rows.add(result.getString(1) + ":" + result.getInt(2));
                }
            } finally {
                statement.close();
            }
        } finally {
            connection.close();
        }
        return rows;
    }

    private static byte[] bytes(UUID id) {
        ByteBuffer buffer = ByteBuffer.allocate(16);
        buffer.putLong(id.getMostSignificantBits());
        buffer.putLong(id.getLeastSignificantBits());
        return buffer.array();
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
