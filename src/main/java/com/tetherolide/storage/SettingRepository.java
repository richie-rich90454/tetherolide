package com.tetherolide.storage;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/** Stores small application settings as key/value rows. */
public final class SettingRepository {

    private final Database database;

    public SettingRepository(Database database) {
        this.database = database;
    }

    public String get(String key, String fallback) {
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection,
                    "SELECT setting_value FROM settings WHERE setting_key = ?");
            try {
                statement.setString(1, key);
                ResultSet result = statement.executeQuery();
                if (result.next()) {
                    String value = result.getString(1);
                    if (value != null) {
                        return value;
                    }
                }
            } finally {
                statement.close();
            }
            return fallback;
        } catch (SQLException error) {
            throw new IllegalStateException("Could not read setting " + key, error);
        } finally {
            this.closeQuietly(connection);
        }
    }

    public void put(String key, String value) {
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(this.database);
            PreparedStatement statement = JdbcSupport.prepare(transaction.connection(),
                    "MERGE INTO settings (setting_key, setting_value) KEY(setting_key) VALUES (?, ?)");
            try {
                statement.setString(1, key);
                statement.setString(2, value == null ? "" : value);
                statement.executeUpdate();
            } finally {
                statement.close();
            }
            transaction.commit();
        } catch (SQLException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw new IllegalStateException("Could not write setting " + key, error);
        } finally {
            if (transaction != null) {
                transaction.close();
            }
        }
    }

    private void closeQuietly(Connection connection) {
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException ignored) {
                // A failed close must not hide the original repository error.
            }
        }
    }
}
