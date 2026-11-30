package com.tetherolide.storage;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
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
                Assertions.assertEquals(3, result.getInt(1));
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
}
