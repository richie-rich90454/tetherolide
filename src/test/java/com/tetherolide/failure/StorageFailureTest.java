package com.tetherolide.failure;

import com.tetherolide.domain.Conversation;
import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.storage.Database;
import com.tetherolide.storage.MigrationRunner;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** Database failure injection against a temporary H2 database. */
public class StorageFailureTest {

    @Test
    public void closedDatabaseRejectsWriteWithoutPartialRow() throws Exception {
        Path directory = FailureFiles.newDirectory("tetherolide-failure-db-");
        Database database = null;
        Database reopened = null;
        try {
            database = new Database(directory);
            database.migrate();
            ConversationRepository repository = new ConversationRepository(database);
            Conversation kept = new Conversation();
            kept.setTitle("kept");
            repository.save(kept);
            Conversation rejected = new Conversation();
            rejected.setTitle("rejected");
            database.close();

            IllegalStateException failure = Assertions.assertThrows(IllegalStateException.class,
                new SaveConversation(repository, rejected));
            Assertions.assertTrue(failure.getMessage().contains("Could not save conversation"),
                failure.getMessage());

            reopened = new Database(directory);
            ConversationRepository verify = new ConversationRepository(reopened);
            Assertions.assertNull(verify.find(rejected.getId()));
            Assertions.assertNotNull(verify.find(kept.getId()));
            Assertions.assertEquals(1, count(reopened, "SELECT COUNT(*) FROM conversations"));
        } finally {
            if (reopened != null) {
                reopened.close();
            }
            if (database != null) {
                database.close();
            }
            FailureFiles.delete(directory);
        }
    }

    @Test
    public void failedMigrationLeavesNoPartialSchemaVersionRow() throws Exception {
        Path directory = FailureFiles.newDirectory("tetherolide-failure-migration-");
        Database database = null;
        try {
            database = new Database(directory);
            database.migrate();
            Object script = brokenScript();
            IllegalStateException failure = Assertions.assertThrows(IllegalStateException.class,
                new ApplyMigration(new MigrationRunner(), database, script));
            Assertions.assertTrue(failure.getMessage().contains("Migration V999__broken.sql failed"),
                failure.getMessage());

            // H2 commits DDL implicitly; only the schema_version row is transactional.
            Assertions.assertEquals(0, count(database,
                "SELECT COUNT(*) FROM schema_version WHERE version = 999"));
        } finally {
            if (database != null) {
                database.close();
            }
            FailureFiles.delete(directory);
        }
    }

    private static Object brokenScript() throws Exception {
        Class<?> type = Class.forName("com.tetherolide.storage.MigrationScript");
        Constructor<?> constructor = type.getDeclaredConstructor(
            int.class, String.class, String.class, String.class);
        constructor.setAccessible(true);
        // The second statement fails after the first DDL so rollback must undo both.
        return constructor.newInstance(999, "V999__broken.sql",
            "CREATE TABLE failure_probe (id INT); INSERT INTO missing_table (id) VALUES (1);",
            "test-checksum");
    }

    private static int count(Database database, String sql) throws SQLException {
        Connection connection = database.connection();
        try {
            PreparedStatement statement = connection.prepareStatement(sql);
            try {
                ResultSet result = statement.executeQuery();
                return result.next() ? result.getInt(1) : -1;
            } finally {
                statement.close();
            }
        } finally {
            connection.close();
        }
    }

    private static final class SaveConversation implements Executable {

        private final ConversationRepository repository;
        private final Conversation conversation;

        SaveConversation(ConversationRepository value, Conversation target) {
            this.repository = value;
            this.conversation = target;
        }

        public void execute() {
            this.repository.save(this.conversation);
        }
    }

    private static final class ApplyMigration implements Executable {

        private final MigrationRunner runner;
        private final Database database;
        private final Object script;
        private final Method apply;

        ApplyMigration(MigrationRunner value, Database target, Object migrationScript)
                throws NoSuchMethodException {
            this.runner = value;
            this.database = target;
            this.script = migrationScript;
            this.apply = MigrationRunner.class.getDeclaredMethod(
                "apply", Database.class, migrationScript.getClass());
            this.apply.setAccessible(true);
        }

        public void execute() throws Throwable {
            try {
                this.apply.invoke(this.runner, this.database, this.script);
            } catch (InvocationTargetException error) {
                throw error.getCause();
            }
        }
    }
}
