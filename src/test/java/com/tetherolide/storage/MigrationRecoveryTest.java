package com.tetherolide.storage;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Verifies interrupted-migration detection and concurrent migrator safety. */
public final class MigrationRecoveryTest {

    @TempDir
    Path directory;

    private Database database;

    @BeforeEach
    public void setUp() {
        this.database = new Database(this.directory);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
    }

    @Test
    public void partialSchemaWithoutVersionRowIsDetectedAndRetriedOnce() throws Exception {
        // Simulate H2 committing the first table of V1 before the process died.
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

        Assertions.assertEquals(SchemaExpectations.versionCount(), this.versionRows());
        Assertions.assertEquals(1, this.interruptedEvents(1),
                "the partial V1 state must record one diagnostic event");

        // Deterministic retry: a second run has nothing pending and records nothing new.
        this.database.migrate();
        Assertions.assertEquals(1, this.interruptedEvents(1));
    }

    @Test
    public void laterPartialMigrationIsDetectedFromItsObjects() throws Exception {
        this.database.migrate();
        Connection connection = this.database.connection();
        try {
            PreparedStatement delete = JdbcSupport.prepare(connection,
                    "DELETE FROM schema_version WHERE version = 7");
            try {
                delete.executeUpdate();
            } finally {
                delete.close();
            }
        } finally {
            connection.close();
        }

        this.database.migrate();

        Assertions.assertEquals(SchemaExpectations.versionCount(), this.versionRows());
        Assertions.assertEquals(1, this.interruptedEvents(7),
                "V7's existing index without a version row must be detected");
    }

    @Test
    public void concurrentMigratorsApplyEachVersionOnce() throws Exception {
        List<Throwable> failures = new ArrayList<Throwable>();
        CountDownLatch start = new CountDownLatch(1);
        Thread first = new Thread(new Migrator(this.database, start, failures), "migrator-1");
        Thread second = new Thread(new Migrator(this.database, start, failures), "migrator-2");

        first.start();
        second.start();
        start.countDown();
        first.join(30000L);
        second.join(30000L);

        Assertions.assertFalse(first.isAlive(), "first migrator did not finish");
        Assertions.assertFalse(second.isAlive(), "second migrator did not finish");
        Assertions.assertEquals(0, failures.size(), "migrator failed: " + failures);
        Assertions.assertEquals(SchemaExpectations.versionCount(), this.versionRows());
        Assertions.assertEquals(0, this.interruptedEvents(1),
                "a clean concurrent run must not look interrupted");
    }

    private int versionRows() throws Exception {
        return this.count("SELECT COUNT(*) FROM schema_version");
    }

    private int interruptedEvents(int version) throws Exception {
        return this.count("SELECT COUNT(*) FROM schema_migration_events "
                + "WHERE version = " + version + " AND event = 'INTERRUPTED'");
    }

    private int count(String sql) throws Exception {
        Connection connection = this.database.connection();
        try {
            PreparedStatement statement = JdbcSupport.prepare(connection, sql);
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

    private static final class Migrator implements Runnable {

        private final Database database;
        private final CountDownLatch start;
        private final List<Throwable> failures;

        Migrator(Database databaseValue, CountDownLatch startValue, List<Throwable> failuresValue) {
            this.database = databaseValue;
            this.start = startValue;
            this.failures = failuresValue;
        }

        @Override
        public void run() {
            try {
                this.start.await();
                this.database.migrate();
            } catch (Throwable error) {
                synchronized (this.failures) {
                    this.failures.add(error);
                }
            }
        }
    }
}


