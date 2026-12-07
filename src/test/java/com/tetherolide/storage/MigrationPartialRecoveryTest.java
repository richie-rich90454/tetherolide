package com.tetherolide.storage;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verifies that a migration interrupted after committed DDL can run again. */
public final class MigrationPartialRecoveryTest {

    private Path directory;
    private Database database;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = StorageTestSupport.tempDirectory("tetherolide-migration-recovery-");
        this.database = new Database(this.directory);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
        StorageTestSupport.deleteTree(this.directory);
    }

    @Test
    public void rerunAfterPartialDdlSucceedsAndRecordsVersions() throws Exception {
        // Simulate H2 committing the first statement of V1 before the script failed.
        Connection connection = this.database.connection();
        try {
            Statement statement = connection.createStatement();
            try {
                statement.execute("CREATE TABLE settings ("
                        + "setting_key VARCHAR(256) PRIMARY KEY, setting_value CLOB)");
            } finally {
                statement.close();
            }
        } finally {
            connection.close();
        }

        this.database.migrate();
        this.database.migrate();

        Assertions.assertEquals(SchemaExpectations.versionCount(), this.versionRows());

        Connection check = this.database.connection();
        try {
            PreparedStatement statement = check.prepareStatement(
                    "SELECT COUNT(*) FROM conversations");
            try {
                ResultSet result = statement.executeQuery();
                Assertions.assertTrue(result.next());
                Assertions.assertEquals(0, result.getInt(1));
            } finally {
                statement.close();
            }
        } finally {
            check.close();
        }
    }

    private int versionRows() throws Exception {
        Connection connection = this.database.connection();
        try {
            PreparedStatement statement = connection.prepareStatement(
                    "SELECT COUNT(*) FROM schema_version");
            try {
                ResultSet result = statement.executeQuery();
                return result.next() ? result.getInt(1) : 0;
            } finally {
                statement.close();
            }
        } finally {
            connection.close();
        }
    }
}

