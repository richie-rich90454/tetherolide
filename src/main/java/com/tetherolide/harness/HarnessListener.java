package com.tetherolide.harness;

/** Named callback for harness events, including unknown upstream payloads. */
public interface HarnessListener {

    void onEvent(String method, String payloadJson);

    void onError(String message);

    void onComplete(String stopReason);
}
