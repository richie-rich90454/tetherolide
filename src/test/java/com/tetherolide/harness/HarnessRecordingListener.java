package com.tetherolide.harness;

import java.util.ArrayList;

/** Listener that records raw and typed harness events without failing on errors. */
public final class HarnessRecordingListener implements TypedHarnessListener {

    public final ArrayList<String> events = new ArrayList<String>();
    public final ArrayList<String> payloads = new ArrayList<String>();
    public final ArrayList<String> kinds = new ArrayList<String>();
    public final ArrayList<String> errors = new ArrayList<String>();
    public String stopReason = "";

    public void onEvent(String method, String payloadJson) {
        events.add(method);
        payloads.add(payloadJson);
    }

    public void onTypedEvent(HarnessEvent event) {
        kinds.add(event.getKind());
    }

    public void onError(String message) {
        errors.add(message);
    }

    public void onComplete(String reason) {
        this.stopReason = reason;
    }
}
