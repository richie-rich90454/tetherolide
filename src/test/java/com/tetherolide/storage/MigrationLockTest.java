package com.tetherolide.storage;

import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Verifies the cross-process migration lock is exclusive, bounded, and released. */
public final class MigrationLockTest {

    private static final String TIMEOUT_PROPERTY =
            "tetherolide.database.migrationLockTimeoutSeconds";

    @TempDir
    Path directory;

    private Database database;

    @BeforeEach
    public void setUp() {
        this.database = new Database(this.directory);
    }

    @AfterEach
    public void tearDown() {
        System.clearProperty(TIMEOUT_PROPERTY);
        this.database.close();
    }

    @Test
    public void migrationWaitsForAnotherHolderWithABoundedTimeout() throws Exception {
        System.setProperty(TIMEOUT_PROPERTY, "1");
        FileChannel channel = FileChannel.open(this.directory.resolve("migration.lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock held = channel.lock();
        IllegalStateException failure = null;
        long started = System.nanoTime();
        try {
            this.database.migrate();
        } catch (IllegalStateException error) {
            failure = error;
        } finally {
            held.release();
            channel.close();
        }
        long elapsedMillis = (System.nanoTime() - started) / 1000000L;

        Assertions.assertNotNull(failure, "migration must not run while another holder has the lock");
        Assertions.assertTrue(failure.getMessage().contains("migration lock"),
                "message must name the lock: " + failure.getMessage());
        Assertions.assertTrue(failure.getMessage().contains("Timed out"),
                "message must say it timed out: " + failure.getMessage());
        Assertions.assertTrue(elapsedMillis >= 900L,
                "must wait for the configured timeout, waited " + elapsedMillis + "ms");

        this.database.migrate();
        Assertions.assertEquals(SchemaExpectations.versionCount(), this.versionRows(), "migration must succeed after release");
    }

    @Test
    public void migrationReleasesTheLockWhenItFinishes() throws Exception {
        this.database.migrate();

        FileChannel channel = FileChannel.open(this.directory.resolve("migration.lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            FileLock probe = channel.tryLock();
            Assertions.assertNotNull(probe, "the migration lock was left held");
            probe.release();
        } finally {
            channel.close();
        }
    }

    private int versionRows() throws Exception {
        Connection connection = this.database.connection();
        try {
            PreparedStatement statement = JdbcSupport.prepare(connection,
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


