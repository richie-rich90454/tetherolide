package com.tetherolide.storage;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/** Owns the embedded H2 database and bounds all JDBC access. */
public final class Database implements AutoCloseable {

    private static final int MAX_CONNECTIONS = 4;
    private static final long DEFAULT_ACQUIRE_TIMEOUT_SECONDS = 30L;
    private static final int DEFAULT_QUERY_TIMEOUT_SECONDS = 30;
    private static final String DB_NAME = "tetherolide";
    private static final String MIGRATION_LOCK_FILE = "migration.lock";
    private static final long DEFAULT_MIGRATION_LOCK_TIMEOUT_SECONDS = 30L;
    private static final long MIGRATION_LOCK_POLL_MILLIS = 50L;

    /*
     * WRITE_DELAY batches H2 page writes for about one second, so a crash can lose
     * recently committed transactions even though they returned success. The trade
     * is throughput for a small durability window. close() issues SHUTDOWN, which
     * checkpoints and flushes every committed page before the database goes away.
     */
    private static final String JDBC_OPTIONS =
        ";DB_CLOSE_ON_EXIT=FALSE;WRITE_DELAY=1000;LOCK_TIMEOUT=10000";

    private final Path dataDirectory;
    private final String jdbcUrl;
    private final String user;
    private final String password;
    private final DatabaseKey key;
    private final Semaphore connectionPermits;
    private final ArrayDeque<Connection> idleConnections;
    private final Object poolLock;
    private final Set<Connection> openConnections;
    private final Set<ConnectionLease> activeLeases;
    private final ReentrantLock writerLock;
    private final Object migrationLock;
    /* guarded by migrationLock: true while this thread runs a migration */
    private boolean migrating;
    private volatile boolean closed;

    public Database(Path dataDirectory) {
        this(dataDirectory, null);
    }

    /**
     * Opens the embedded database, optionally with AES encryption.
     *
     * <p>When a key is given, the JDBC URL uses CIPHER=AES and the H2 password
     * is the key followed by a space and the (empty) user password. The
     * database takes ownership of the key and zeroes it on close.</p>
     */
    public Database(Path dataDirectory, DatabaseKey keyValue) {
        if (dataDirectory == null) {
            throw new IllegalArgumentException("Data directory is required");
        }
        this.dataDirectory = dataDirectory.toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.dataDirectory);
        } catch (Exception error) {
            throw new IllegalStateException("Could not create data directory: " + this.dataDirectory, error);
        }
        String filePath = this.dataDirectory.resolve(DB_NAME).toString().replace('\\', '/');
        this.key = keyValue;
        this.jdbcUrl = "jdbc:h2:file:" + filePath + JDBC_OPTIONS
                + (keyValue == null ? "" : ";CIPHER=AES");
        this.user = "tetherolide";
        this.password = "";
        this.connectionPermits = new Semaphore(MAX_CONNECTIONS, true);
        this.idleConnections = new ArrayDeque<Connection>();
        this.poolLock = new Object();
        this.openConnections = ConcurrentHashMap.newKeySet();
        this.activeLeases = ConcurrentHashMap.newKeySet();
        this.writerLock = new ReentrantLock(true);
        this.migrationLock = new Object();
        this.closed = false;
    }

    /**
     * Runs all pending versioned migrations exactly once.
     *
     * <p>The in-process lock serializes callers of this instance. The file lock on
     * migration.lock extends that exclusion to other processes sharing the data
     * directory, so two processes cannot apply the same migration concurrently.</p>
     */
    public void migrate() {
        synchronized (this.migrationLock) {
            if (this.closed) {
                throw new IllegalStateException("Database is closed");
            }
            if (this.migrating) {
                // why: a migration that itself calls migrate() runs on the outer locks
                new MigrationRunner().migrate(this);
                return;
            }
            this.migrating = true;
            Path lockFile = this.dataDirectory.resolve(MIGRATION_LOCK_FILE);
            FileChannel channel = null;
            FileLock fileLock = null;
            try {
                channel = FileChannel.open(lockFile,
                        StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                fileLock = acquireMigrationLock(channel, lockFile);
                new MigrationRunner().migrate(this);
            } catch (IOException error) {
                throw new IllegalStateException("Could not use the database migration lock "
                        + lockFile + ": " + error.getMessage(), error);
            } finally {
                releaseMigrationLock(fileLock, channel);
                this.migrating = false;
            }
        }
    }

    private static FileLock acquireMigrationLock(FileChannel channel, Path lockFile)
            throws IOException {
        long timeoutSeconds = migrationLockTimeoutSeconds();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds);
        while (true) {
            FileLock lock;
            try {
                lock = channel.tryLock();
            } catch (OverlappingFileLockException heldByThisProcess) {
                // why: the JVM reports a second lock as an exception instead of blocking
                lock = null;
            }
            if (lock != null) {
                return lock;
            }
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                throw new IllegalStateException("Timed out after " + timeoutSeconds
                        + "s waiting for the database migration lock; another process is migrating "
                        + lockFile + " (set tetherolide.database.migrationLockTimeoutSeconds to wait longer)");
            }
            long sleepNanos = Math.min(remaining,
                    TimeUnit.MILLISECONDS.toNanos(MIGRATION_LOCK_POLL_MILLIS));
            try {
                TimeUnit.NANOSECONDS.sleep(sleepNanos);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while waiting for the migration lock", error);
            }
        }
    }

    private static void releaseMigrationLock(FileLock fileLock, FileChannel channel) {
        if (fileLock != null) {
            try {
                fileLock.release();
            } catch (IOException ignored) {
                // why: closing the channel below also releases the lock
            }
        }
        if (channel != null) {
            try {
                channel.close();
            } catch (IOException ignored) {
                // why: a failed close must not hide the migration result
            }
        }
    }

    private static long migrationLockTimeoutSeconds() {
        String configured = System.getProperty("tetherolide.database.migrationLockTimeoutSeconds");
        if (configured != null) {
            try {
                long parsed = Long.parseLong(configured.trim());
                if (parsed > 0) {
                    return parsed;
                }
            } catch (NumberFormatException error) {
                // why: fall back to the default when the override is malformed
            }
        }
        return DEFAULT_MIGRATION_LOCK_TIMEOUT_SECONDS;
    }

    /**
     * Returns a connection whose close returns it to the pool and releases its permit
     * exactly once; callers must close it.
     */
    public Connection connection() throws SQLException {
        if (this.closed) {
            throw new SQLException("Database is closed");
        }
        long timeoutSeconds = acquireTimeoutSeconds();
        boolean acquired = false;
        try {
            acquired = this.connectionPermits.tryAcquire(timeoutSeconds, TimeUnit.SECONDS);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new SQLException("Interrupted while waiting for a database connection", error);
        }
        if (!acquired) {
            throw new SQLException(timeoutMessage(timeoutSeconds));
        }
        if (this.closed) {
            this.connectionPermits.release();
            throw new SQLException("Database is closed");
        }
        Connection physical = null;
        ConnectionLease lease = null;
        try {
            physical = takeIdleOrOpen();
            lease = new ConnectionLease();
            this.activeLeases.add(lease);
            PooledConnection handler = new PooledConnection(
                    physical, this, lease, queryTimeoutSeconds());
            return (Connection) Proxy.newProxyInstance(
                    Connection.class.getClassLoader(),
                    new Class<?>[] { Connection.class },
                    handler);
        } catch (SQLException error) {
            if (lease != null) {
                this.activeLeases.remove(lease);
            }
            if (physical != null) {
                this.openConnections.remove(physical);
                closeQuietly(physical);
            }
            this.connectionPermits.release();
            throw error;
        }
    }

    private String timeoutMessage(long timeoutSeconds) {
        int checkedOut = checkedOutConnections();
        long longestMillis = longestCheckoutMillis();
        return "Timed out after " + timeoutSeconds
            + "s waiting for a database connection; " + checkedOut + " of "
            + MAX_CONNECTIONS + " connection(s) are checked out; longest hold "
            + longestMillis + "ms (possible leak)";
    }

    private Connection takeIdleOrOpen() throws SQLException {
        synchronized (this.poolLock) {
            Connection reused = this.idleConnections.pollFirst();
            if (reused != null) {
                return reused;
            }
        }
        Connection physical = DriverManager.getConnection(this.jdbcUrl, this.user, jdbcPassword());
        this.openConnections.add(physical);
        return physical;
    }

    /** Builds the H2 password only when a connection is opened, so it is short-lived. */
    private String jdbcPassword() {
        if (this.key == null) {
            return this.password;
        }
        return this.key.h2Password("");
    }

    /** True when this database was opened with AES encryption. */
    public boolean isEncrypted() {
        return this.key != null;
    }

    /** Non-secret identifier of the live key, or an empty string when plaintext. */
    public String encryptionKeyId() {
        return this.key == null ? "" : this.key.keyId();
    }

    /** Independent copy of the live key for a staging database, or null. */
    DatabaseKey duplicateKey() {
        return this.key == null ? null : this.key.duplicate();
    }

    /** Returns a physical connection to the pool after restoring its session state. */
    void releaseConnection(Connection physical, ConnectionLease lease) {
        synchronized (this.poolLock) {
            boolean reusable = !this.closed && resetConnection(physical);
            if (reusable) {
                this.idleConnections.addLast(physical);
            } else {
                this.openConnections.remove(physical);
                closeQuietly(physical);
            }
        }
        this.activeLeases.remove(lease);
        this.connectionPermits.release();
    }

    private static boolean resetConnection(Connection connection) {
        try {
            if (!connection.getAutoCommit()) {
                try {
                    connection.rollback();
                } catch (SQLException rollbackError) {
                    // why: setAutoCommit(true) after a failed rollback could commit a partial transaction
                    return false;
                }
                connection.setAutoCommit(true);
            }
            if (connection.getTransactionIsolation() != Connection.TRANSACTION_READ_COMMITTED) {
                connection.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            }
            if (connection.isReadOnly()) {
                connection.setReadOnly(false);
            }
            connection.clearWarnings();
            return true;
        } catch (SQLException error) {
            return false;
        }
    }

    private static int queryTimeoutSeconds() {
        String configured = System.getProperty("tetherolide.database.queryTimeoutSeconds");
        if (configured != null) {
            try {
                int parsed = Integer.parseInt(configured.trim());
                if (parsed >= 0) {
                    return parsed;
                }
            } catch (NumberFormatException error) {
                // why: fall back to the default when the override is malformed
            }
        }
        return DEFAULT_QUERY_TIMEOUT_SECONDS;
    }

    private static long acquireTimeoutSeconds() {
        String configured = System.getProperty("tetherolide.database.acquireTimeoutSeconds");
        if (configured != null) {
            try {
                long parsed = Long.parseLong(configured.trim());
                if (parsed > 0) {
                    return parsed;
                }
            } catch (NumberFormatException error) {
                // why: fall back to the default when the override is malformed
            }
        }
        return DEFAULT_ACQUIRE_TIMEOUT_SECONDS;
    }

    /** Number of connections currently handed out to callers. */
    public int checkedOutConnections() {
        return MAX_CONNECTIONS - this.connectionPermits.availablePermits();
    }

    /** Time the oldest checked-out connection has been held, in milliseconds. */
    public long longestCheckoutMillis() {
        long now = System.nanoTime();
        long longestNanos = 0L;
        for (ConnectionLease lease : this.activeLeases) {
            long heldNanos = now - lease.startedNanos();
            if (heldNanos > longestNanos) {
                longestNanos = heldNanos;
            }
        }
        return TimeUnit.NANOSECONDS.toMillis(longestNanos);
    }

    public Path dataDirectory() {
        return this.dataDirectory;
    }

    void lockWriter() {
        this.writerLock.lock();
    }

    void unlockWriter() {
        this.writerLock.unlock();
    }

    @Override
    public void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        this.writerLock.lock();
        try {
            List<Connection> snapshot;
            Connection shutdownTarget;
            synchronized (this.poolLock) {
                snapshot = new ArrayList<Connection>(this.openConnections);
                shutdownTarget = this.idleConnections.pollFirst();
            }
            if (shutdownTarget == null && snapshot.size() > 0) {
                shutdownTarget = snapshot.get(0);
            }
            if (shutdownTarget != null) {
                shutdown(shutdownTarget);
            }
            for (int index = 0; index < snapshot.size(); index++) {
                closeQuietly(snapshot.get(index));
            }
            synchronized (this.poolLock) {
                this.idleConnections.clear();
                this.openConnections.clear();
            }
        } finally {
            this.writerLock.unlock();
            if (this.key != null) {
                // The key is zeroed only after SHUTDOWN flushed every encrypted page.
                this.key.close();
            }
        }
    }

    private static void shutdown(Connection connection) {
        try {
            Statement statement = connection.createStatement();
            try {
                statement.execute("SHUTDOWN");
            } finally {
                statement.close();
            }
        } catch (SQLException ignored) {
            // why: the database may already be closed or this connection may be broken
        }
    }

    private static void closeQuietly(Connection connection) {
        try {
            connection.close();
        } catch (SQLException ignored) {
            // Shutdown continues when one connection is already broken.
        }
    }
}
