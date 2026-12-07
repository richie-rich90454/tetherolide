package com.tetherolide.storage;

import com.tetherolide.knowledge.KnowledgeItem;
import com.tetherolide.knowledge.KnowledgeRepository;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verifies versioned migration behavior. */
public final class MigrationTest {

    private Path directory;
    private Database database;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = StorageTestSupport.tempDirectory("tetherolide-migration-");
        this.database = new Database(this.directory);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
        StorageTestSupport.deleteTree(this.directory);
    }

    @Test
    public void migrationRunsTwiceWithoutDuplicatingHistory() throws SQLException {
        this.database.migrate();
        this.database.migrate();

        Connection connection = this.database.connection();
        try {
            PreparedStatement history = JdbcSupport.prepare(connection,
                    "SELECT COUNT(*) FROM schema_version");
            try {
                ResultSet result = history.executeQuery();
                Assertions.assertTrue(result.next());
                Assertions.assertEquals(SchemaExpectations.versionCount(), result.getInt(1));
            } finally {
                history.close();
            }
            PreparedStatement tables = JdbcSupport.prepare(connection,
                    "SELECT COUNT(*) FROM conversations");
            try {
                ResultSet result = tables.executeQuery();
                Assertions.assertTrue(result.next());
                Assertions.assertEquals(0, result.getInt(1));
            } finally {
                tables.close();
            }
            PreparedStatement description = JdbcSupport.prepare(connection,
                    "SELECT description FROM projects WHERE 1 = 0");
            try {
                ResultSet result = description.executeQuery();
                try {
                    Assertions.assertFalse(result.next());
                } finally {
                    result.close();
                }
            } finally {
                description.close();
            }
        } finally {
            connection.close();
        }
    }

    @Test
    public void knowledgeLibraryMigrationPreservesExistingEntries() throws Exception {
        ClassLoader original = Thread.currentThread().getContextClassLoader();
        ClassLoader previousMigrations = new ClassLoader(original) {
            @Override
            public InputStream getResourceAsStream(String name) {
                if ("database/migrations/migrations.txt".equals(name)) {
                    String manifest = "V1__initial.sql\nV2__knowledge.sql\nV3__projects.sql\n";
                    return new ByteArrayInputStream(manifest.getBytes(StandardCharsets.UTF_8));
                }
                return super.getResourceAsStream(name);
            }
        };
        UUID id = UUID.randomUUID();
        long createdAt = 123456789L;
        try {
            Thread.currentThread().setContextClassLoader(previousMigrations);
            this.database.migrate();
            Connection connection = this.database.connection();
            try {
                PreparedStatement insert = JdbcSupport.prepare(connection,
                    "INSERT INTO knowledge_entries (id, title, source_type, source_id, text, "
                    + "tags_json, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)");
                try {
                    insert.setBytes(1, bytes(id));
                    insert.setString(2, "Legacy entry");
                    insert.setString(3, "file");
                    insert.setString(4, "notes/legacy.md");
                    insert.setString(5, "Existing knowledge content");
                    insert.setString(6, "[\"legacy\"]");
                    insert.setLong(7, createdAt);
                    insert.executeUpdate();
                } finally {
                    insert.close();
                }
            } finally {
                connection.close();
            }
        } finally {
            Thread.currentThread().setContextClassLoader(original);
        }

        this.database.migrate();
        KnowledgeItem item = new KnowledgeRepository(this.database).find(id);
        Assertions.assertNotNull(item);
        Assertions.assertEquals("Legacy entry", item.getTitle());
        Assertions.assertEquals("file", item.getSourceType());
        Assertions.assertEquals("notes/legacy.md", item.getSourceId());
        Assertions.assertEquals("Existing knowledge content", item.getText());
        Assertions.assertEquals("legacy", item.getTags().get(0));
        Assertions.assertEquals(createdAt, item.getUpdatedAt());
        Assertions.assertFalse(item.isFavorite());
        Assertions.assertFalse(item.isArchived());
    }

    private static byte[] bytes(UUID id) {
        ByteBuffer buffer = ByteBuffer.allocate(16);
        buffer.putLong(id.getMostSignificantBits());
        buffer.putLong(id.getLeastSignificantBits());
        return buffer.array();
    }
}

