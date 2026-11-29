package com.tetherolide.harness;

/** Receives unsolicited JSON-RPC notifications from a harness process. */
public interface NotificationHandler {

    void onNotification(String method, String paramsJson);
}
