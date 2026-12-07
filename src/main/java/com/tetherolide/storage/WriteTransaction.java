package com.tetherolide.storage;

import java.sql.Connection;
import java.sql.SQLException;

/** Serializes writers and owns one explicit database transaction. */
final class WriteTransaction {

    private final Database database;
    private Connection connection;

    WriteTransaction(Database database) throws SQLException {
        this(database, false);
    }

    private WriteTransaction(Database database, boolean synchronous) throws SQLException {
        this.database = database;
        this.database.lockWriter();
        boolean started = false;
        try {
            this.connection = this.database.connection();
            this.connection.setAutoCommit(false);
            started = true;
        } finally {
            if (!started) {
                if (this.connection != null) {
                    try {
                        this.connection.close();
                    } catch (SQLException ignored) {
                        // The pool still releases the permit when the driver reports a close error.
                    }
                }
                this.database.unlockWriter();
            }
        }
    }

    Connection connection() {
        return this.connection;
    }

    void flush() throws SQLException {
        this.connection.commit();
    }

    void commit() throws SQLException {
        this.connection.commit();
    }

    void rollback() {
        try {
            this.connection.rollback();
        } catch (SQLException ignored) {
            // A failed rollback cannot make the transaction succeed.
        }
    }

    void close() {
        try {
            this.connection.close();
        } catch (SQLException ignored) {
            // The pool releases its permit even when the driver reports a close error.
        } finally {
            this.database.unlockWriter();
        }
    }
}
