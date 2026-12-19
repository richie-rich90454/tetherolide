package com.tetherolide.storage;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Delegates JDBC calls, applies the default query timeout to new statements, and
 * returns the physical connection to the pool exactly once on close.
 */
final class PooledConnection implements InvocationHandler {

    private final Connection delegate;
    private final Database database;
    private final ConnectionLease lease;
    private final int defaultQueryTimeoutSeconds;
    private final List<Statement> statements;
    private boolean closed;

    PooledConnection(Connection delegate, Database database, ConnectionLease lease,
            int defaultQueryTimeoutSeconds) {
        this.delegate = delegate;
        this.database = database;
        this.lease = lease;
        this.defaultQueryTimeoutSeconds = defaultQueryTimeoutSeconds;
        this.statements = new ArrayList<Statement>();
        this.closed = false;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] arguments) throws Throwable {
        String name = method.getName();
        if ("close".equals(name) && (arguments == null || arguments.length == 0)) {
            this.closeOnce();
            return null; // why: a proxy void method returns null
        }
        synchronized (this) {
            if (this.closed) {
                return this.closedResult(proxy, name, arguments);
            }
        }
        Object result;
        try {
            result = method.invoke(this.delegate, arguments);
        } catch (InvocationTargetException error) {
            throw error.getCause();
        }
        if (result instanceof Statement) {
            this.registerStatement((Statement) result);
        }
        return result;
    }

    private Object closedResult(Object proxy, String name, Object[] arguments) throws SQLException {
        if ("isClosed".equals(name)) {
            return Boolean.TRUE;
        }
        if ("toString".equals(name)) {
            return "PooledConnection[closed]";
        }
        if ("hashCode".equals(name)) {
            return Integer.valueOf(System.identityHashCode(proxy));
        }
        if ("equals".equals(name) && arguments != null && arguments.length == 1) {
            return Boolean.valueOf(proxy == arguments[0]);
        }
        throw new SQLException("Connection is closed");
    }

    private void registerStatement(Statement statement) throws SQLException {
        try {
            if (this.defaultQueryTimeoutSeconds > 0) {
                statement.setQueryTimeout(this.defaultQueryTimeoutSeconds);
            }
        } catch (SQLException error) {
            closeQuietly(statement);
            throw error;
        }
        synchronized (this) {
            if (this.closed) {
                closeQuietly(statement);
                throw new SQLException("Connection is closed");
            }
            this.statements.add(statement);
        }
    }

    private void closeOnce() {
        synchronized (this) {
            if (this.closed) {
                return;
            }
            this.closed = true;
        }
        this.closeStatements();
        this.database.releaseConnection(this.delegate, this.lease);
    }

    private void closeStatements() {
        List<Statement> snapshot;
        synchronized (this) {
            snapshot = new ArrayList<Statement>(this.statements);
            this.statements.clear();
        }
        for (int index = 0; index < snapshot.size(); index++) {
            closeQuietly(snapshot.get(index));
        }
    }

    private static void closeQuietly(Statement statement) {
        try {
            statement.close();
        } catch (SQLException ignored) {
            // A statement that cannot close must not block the pool release.
        }
    }
}
