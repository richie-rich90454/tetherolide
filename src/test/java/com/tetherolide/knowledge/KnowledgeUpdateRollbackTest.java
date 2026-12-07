package com.tetherolide.knowledge;

import com.tetherolide.storage.Database;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verifies that a runtime failure during an update rolls back rows and postings. */
public final class KnowledgeUpdateRollbackTest {

    private Path directory;
    private Database database;
    private KnowledgeRepository repository;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = Files.createTempDirectory("tetherolide-knowledge-rollback-");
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
    public void runtimeFailureMidUpdateLeavesNoPartialChange() {
        KnowledgeItem original = new KnowledgeItem();
        original.setTitle("Original");
        original.setText("alpha content");
        this.repository.save(original);

        FailingTitleItem failing = new FailingTitleItem();
        failing.setId(original.getId());
        failing.setTitle("Changed");
        failing.setText("beta content");

        try {
            this.repository.update(failing);
            Assertions.fail("The injected runtime failure should propagate");
        } catch (IllegalStateException expected) {
            Assertions.assertEquals("injected failure", expected.getMessage());
        }

        KnowledgeItem stored = this.repository.find(original.getId());
        Assertions.assertNotNull(stored);
        Assertions.assertEquals("Original", stored.getTitle(),
                "the row update must be rolled back");
        Assertions.assertEquals("alpha content", stored.getText());
        Assertions.assertEquals(1, this.repository.search("alpha", 10, 0).size());
        Assertions.assertEquals(0, this.repository.search("beta", 10, 0).size(),
                "index changes from the failed update must be rolled back");

        // A later write must still work, proving auto-commit was restored.
        stored.setText("gamma content");
        Assertions.assertTrue(this.repository.update(stored));
        Assertions.assertEquals(1, this.repository.search("gamma", 10, 0).size());
    }

    /** Fails on the second title read, after the UPDATE statement ran. */
    private static final class FailingTitleItem extends KnowledgeItem {

        private int titleReads;

        @Override
        public String getTitle() {
            this.titleReads++;
            if (this.titleReads >= 2) {
                throw new IllegalStateException("injected failure");
            }
            return super.getTitle();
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
