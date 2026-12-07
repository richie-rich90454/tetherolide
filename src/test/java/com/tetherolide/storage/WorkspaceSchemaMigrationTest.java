package com.tetherolide.storage;

import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Guards the V8 workspace tables that later features depend on. */
public final class WorkspaceSchemaMigrationTest {

    @TempDir
    Path directory;

    private Database database;

    @BeforeEach
    public void setUp() {
        this.database = new Database(this.directory);
        this.database.migrate();
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
    }

    @Test
    public void workspaceTablesExistAfterMigration() throws Exception {
        String[] tables = {
            "conversation_collections",
            "conversation_collection_members",
            "workspace_files",
            "agent_artifacts",
            "agent_relationships",
            "provider_auth_sessions"
        };
        java.sql.Connection connection = this.database.connection();
        try {
            for (int index = 0; index < tables.length; index++) {
                java.sql.PreparedStatement statement = JdbcSupport.prepare(connection,
                    "SELECT 1 FROM " + tables[index] + " WHERE 1 = 0");
                try {
                    statement.executeQuery().close();
                } finally {
                    statement.close();
                }
            }
            java.sql.PreparedStatement version = JdbcSupport.prepare(connection,
                "SELECT COUNT(*) FROM schema_version WHERE version = 8");
            try {
                java.sql.ResultSet result = version.executeQuery();
                Assertions.assertTrue(result.next());
                Assertions.assertEquals(1, result.getInt(1));
                result.close();
            } finally {
                version.close();
            }
        } finally {
            connection.close();
        }
    }
}
