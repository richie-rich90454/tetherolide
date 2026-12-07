package com.tetherolide.storage;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Locale;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Covers connection reuse, permit accounting, timeouts, shutdown and transactions. */
public final class DatabasePoolLifecycleTest {

    private static final String ACQUIRE_TIMEOUT = "tetherolide.database.acquireTimeoutSeconds";
    private static final String QUERY_TIMEOUT = "tetherolide.database.queryTimeoutSeconds";

    @TempDir
    Path directory;

    @Test
    public void poolReusesTheSamePhysicalConnection() throws Exception {
        Database database = new Database(this.directory);
        try {
            long first = sessionId(database);
            long second = sessionId(database);
            Assertions.assertEquals(first, second,
                "a released connection must be handed out again instead of reopened");
        } finally {
            database.close();
        }
    }

    @Test
    public void permitIsReleasedExactlyOnceOnDoubleClose() throws Exception {
        Database database = new Database(this.directory);
        String previous = System.getProperty(ACQUIRE_TIMEOUT);
        System.setProperty(ACQUIRE_TIMEOUT, "1");
        ArrayList<Connection> held = new ArrayList<Connection>();
        try {
            for (int index = 0; index < 4; index++) {
                Connection connection = database.connection();
                connection.close();
                connection.close();
            }
            for (int index = 0; index < 4; index++) {
                held.add(database.connection());
            }
            Assertions.assertEquals(4, database.checkedOutConnections());
            try {
                database.connection();
                Assertions.fail("a double release would have allowed a fifth connection");
            } catch (SQLException expected) {
                Assertions.assertTrue(expected.getMessage().contains("Timed out"),
                    expected.getMessage());
            }
        } finally {
            closeAll(held);
            restore(ACQUIRE_TIMEOUT, previous);
            database.close();
        }
    }

    @Test
    public void acquireTimeoutNamesCheckedOutCountAndLongestHold() throws Exception {
        Database database = new Database(this.directory);
        String previous = System.getProperty(ACQUIRE_TIMEOUT);
        System.setProperty(ACQUIRE_TIMEOUT, "1");
        ArrayList<Connection> held = new ArrayList<Connection>();
        try {
            for (int index = 0; index < 4; index++) {
                held.add(database.connection());
            }
            try {
                database.connection();
                Assertions.fail("the fifth connection must not be granted");
            } catch (SQLException expected) {
                String message = expected.getMessage();
                Assertions.assertTrue(message.contains("4 of 4"), message);
                Assertions.assertTrue(message.contains("checked out"), message);
                Assertions.assertTrue(message.contains("longest hold"), message);
            }
        } finally {
            closeAll(held);
            restore(ACQUIRE_TIMEOUT, previous);
            database.close();
        }
    }

    @Test
    public void queryTimeoutIsConfigurableAndOverridable() throws Exception {
        Database database = new Database(this.directory);
        String previous = System.getProperty(QUERY_TIMEOUT);
        System.setProperty(QUERY_TIMEOUT, "2");
        Connection connection = database.connection();
        try {
            Statement statement = connection.createStatement();
            try {
                Assertions.assertEquals(2, statement.getQueryTimeout());
            } finally {
                statement.close();
            }
            PreparedStatement prepared = connection.prepareStatement("SELECT 1");
            try {
                Assertions.assertEquals(2, prepared.getQueryTimeout());
                prepared.setQueryTimeout(9);
                Assertions.assertEquals(9, prepared.getQueryTimeout(),
                    "a caller such as SearchService must still override the default");
            } finally {
                prepared.close();
            }
        } finally {
            connection.close();
            restore(QUERY_TIMEOUT, previous);
            database.close();
        }
    }

    @Test
    public void queryTimeoutAbortsALongQuery() throws Exception {
        Database database = new Database(this.directory);
        String previous = System.getProperty(QUERY_TIMEOUT);
        System.setProperty(QUERY_TIMEOUT, "1");
        Connection connection = database.connection();
        try {
            Statement statement = connection.createStatement();
            try {
                try {
                    statement.executeQuery(
                        "SELECT COUNT(*) FROM SYSTEM_RANGE(1,100000) a, SYSTEM_RANGE(1,100000) b");
                    Assertions.fail("the long query must be cancelled");
                } catch (SQLException expected) {
                    String message = expected.getMessage().toLowerCase(Locale.ROOT);
                    Assertions.assertTrue(message.contains("canceled")
                        || message.contains("timed out"), expected.getMessage());
                }
            } finally {
                statement.close();
            }
        } finally {
            connection.close();
            restore(QUERY_TIMEOUT, previous);
            database.close();
        }
    }

    @Test
    public void closeFlushesCommittedData() throws Exception {
        Database database = new Database(this.directory);
        Connection connection = database.connection();
        try {
            Statement statement = connection.createStatement();
            try {
                statement.execute("CREATE TABLE flush_probe (id INT PRIMARY KEY, label VARCHAR(20))");
            } finally {
                statement.close();
            }
            PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO flush_probe (id, label) VALUES (?, ?)");
            try {
                insert.setInt(1, 1);
                insert.setString(2, "committed");
                insert.executeUpdate();
            } finally {
                insert.close();
            }
        } finally {
            connection.close();
        }
        database.close();

        Database reopened = new Database(this.directory);
        try {
            Connection second = reopened.connection();
            try {
                PreparedStatement select = second.prepareStatement(
                    "SELECT label FROM flush_probe WHERE id = ?");
                try {
                    select.setInt(1, 1);
                    ResultSet result = select.executeQuery();
                    try {
                        Assertions.assertTrue(result.next());
                        Assertions.assertEquals("committed", result.getString(1));
                    } finally {
                        result.close();
                    }
                } finally {
                    select.close();
                }
            } finally {
                second.close();
            }
        } finally {
            reopened.close();
        }
    }

    @Test
    public void transactionCommitPersistsAndUncommittedCloseRollsBack() throws Exception {
        Database database = new Database(this.directory);
        try {
            Connection setup = database.connection();
            try {
                Statement statement = setup.createStatement();
                try {
                    statement.execute("CREATE TABLE tx_probe (id INT PRIMARY KEY)");
                } finally {
                    statement.close();
                }
            } finally {
                setup.close();
            }

            WriteTransaction committed = new WriteTransaction(database);
            try {
                insertId(committed, 1);
                committed.commit();
            } finally {
                committed.close();
            }

            WriteTransaction discarded = new WriteTransaction(database);
            try {
                insertId(discarded, 2);
            } finally {
                discarded.close();
            }

            Connection check = database.connection();
            try {
                Assertions.assertTrue(check.getAutoCommit(),
                    "reuse must restore auto-commit after a transaction");
                PreparedStatement select = check.prepareStatement(
                    "SELECT COUNT(*) FROM tx_probe WHERE id IN (1, 2)");
                try {
                    ResultSet result = select.executeQuery();
                    try {
                        Assertions.assertTrue(result.next());
                        Assertions.assertEquals(1, result.getInt(1));
                    } finally {
                        result.close();
                    }
                } finally {
                    select.close();
                }
            } finally {
                check.close();
            }
        } finally {
            database.close();
        }
    }

    private static void insertId(WriteTransaction transaction, int id) throws SQLException {
        PreparedStatement insert = transaction.connection().prepareStatement(
            "INSERT INTO tx_probe (id) VALUES (?)");
        try {
            insert.setInt(1, id);
            insert.executeUpdate();
        } finally {
            insert.close();
        }
    }

    private static long sessionId(Database database) throws SQLException {
        Connection connection = database.connection();
        try {
            Statement statement = connection.createStatement();
            try {
                ResultSet result = statement.executeQuery("SELECT SESSION_ID()");
                try {
                    Assertions.assertTrue(result.next());
                    return result.getLong(1);
                } finally {
                    result.close();
                }
            } finally {
                statement.close();
            }
        } finally {
            connection.close();
        }
    }

    private static void closeAll(ArrayList<Connection> connections) {
        for (int index = 0; index < connections.size(); index++) {
            try {
                connections.get(index).close();
            } catch (SQLException ignored) {
                // Test cleanup must continue for the remaining connections.
            }
        }
    }

    private static void restore(String key, String previous) {
        if (previous == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, previous);
        }
    }
}
