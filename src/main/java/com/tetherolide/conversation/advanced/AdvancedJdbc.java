package com.tetherolide.conversation.advanced;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

/** JDBC helpers shared by the advanced conversation features. */
final class AdvancedJdbc {

    private static final int TIMEOUT_SECONDS = 30;

    private AdvancedJdbc() {
    }

    static PreparedStatement prepare(Connection connection, String sql) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(sql);
        statement.setQueryTimeout(TIMEOUT_SECONDS);
        return statement;
    }

    static void rollbackQuietly(Connection connection) {
        if (connection == null) {
            return;
        }
        try {
            connection.rollback(); // Why: a failed rollback must not hide the original error.
        } catch (SQLException ignored) {
            // The original failure is the one callers need to see.
        }
    }

    static void closeQuietly(Connection connection) {
        if (connection == null) {
            return;
        }
        try {
            connection.close(); // Why: the pool releases its permit even when close fails.
        } catch (SQLException ignored) {
            // No useful recovery action exists here.
        }
    }
}
