package com.tetherolide.plugin.transports;

import java.io.IOException;

/** Common contract for out-of-process plugin request and response transports. */
public interface PluginTransport {

    /** Sends one JSON-RPC request and waits at most timeoutMillis milliseconds. */
    String request(String method, String paramsJson, long timeoutMillis) throws IOException;

    /** Sends one JSON-RPC notification without an id. */
    void notify(String method, String paramsJson) throws IOException;

    /** Cancels one outstanding request by its JSON-RPC id. */
    void cancel(String requestId);

    /** Reports whether the transport can currently send messages. */
    boolean isConnected();

    /** Releases all transport resources and unblocks pending callers. */
    void close();
}
