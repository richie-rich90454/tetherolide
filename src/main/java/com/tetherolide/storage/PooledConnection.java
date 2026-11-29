package com.tetherolide.storage;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Set;
import java.util.concurrent.Semaphore;

/** Delegates JDBC calls and releases a bounded pool permit exactly once on close. */
final class PooledConnection implements InvocationHandler {

    private final Connection delegate;
    private final Semaphore permits;
    private final Set<Connection> openConnections;
    private boolean closed;

    PooledConnection(Connection delegate, Semaphore permits, Set<Connection> openConnections) {
        this.delegate = delegate;
        this.permits = permits;
        this.openConnections = openConnections;
        this.closed = false;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] arguments) throws Throwable {
        if ("close".equals(method.getName()) && (arguments == null || arguments.length == 0)) {
            this.closeOnce();
            return null;
        }
        try {
            return method.invoke(this.delegate, arguments);
        } catch (InvocationTargetException error) {
            throw error.getCause();
        }
    }

    private void closeOnce() throws SQLException {
        synchronized (this) {
            if (this.closed) {
                return;
            }
            this.closed = true;
            try {
                this.delegate.close();
            } finally {
                this.openConnections.remove(this.delegate);
                this.permits.release();
            }
        }
    }
}
