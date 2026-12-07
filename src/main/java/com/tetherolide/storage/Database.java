package com.tetherolide.storage;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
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
    private static final String DB_NAME = "tetherolide";

    private final Path dataDirectory;
    private final String jdbcUrl;
    private final String user;
    private final String password;
    private final Semaphore connectionPermits;
    private final Set<Connection> openConnections;
    private final ReentrantLock writerLock;
    private final Object migrationLock;
    private volatile boolean closed;

    public Database(Path dataDirectory) {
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
        this.jdbcUrl = "jdbc:h2:file:" + filePath
            + ";DB_CLOSE_ON_EXIT=FALSE;WRITE_DELAY=1000;LOCK_TIMEOUT=10000";
        this.user = "tetherolide";
        this.password = "";
        this.connectionPermits = new Semaphore(MAX_CONNECTIONS, true);
        this.openConnections = ConcurrentHashMap.newKeySet();
        this.writerLock = new ReentrantLock(true);
        this.migrationLock = new Object();
        this.closed = false;
    }

    /** Runs all pending versioned migrations exactly once. */
    public void migrate() {
        synchronized (this.migrationLock) {
            if (this.closed) {
                throw new IllegalStateException("Database is closed");
            }
            new MigrationRunner().migrate(this);
        }
    }

    /** Returns a connection whose close releases its pool permit; callers must close it. */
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
            int checkedOut = MAX_CONNECTIONS - this.connectionPermits.availablePermits();
            throw new SQLException("Timed out after " + timeoutSeconds
                + "s waiting for a database connection; " + checkedOut + " of "
                + MAX_CONNECTIONS + " connection(s) are checked out (possible leak)");
        }
        Connection physical = null;
        try {
            physical = DriverManager.getConnection(this.jdbcUrl, this.user, this.password);
            this.openConnections.add(physical);
            PooledConnection handler = new PooledConnection(physical, this.connectionPermits, this.openConnections);
            return (Connection) Proxy.newProxyInstance(
                    Connection.class.getClassLoader(),
                    new Class<?>[] { Connection.class },
                    handler);
        } catch (SQLException error) {
            if (acquired) {
                this.connectionPermits.release();
            }
            throw error;
        }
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
            List<Connection> snapshot = new ArrayList<Connection>(this.openConnections);
            for (int index = 0; index < snapshot.size(); index++) {
                try {
                    snapshot.get(index).close();
                } catch (SQLException ignored) {
                    // Shutdown continues when one connection is already broken.
                }
            }
            this.openConnections.clear();
        } finally {
            this.writerLock.unlock();
        }
    }
}
