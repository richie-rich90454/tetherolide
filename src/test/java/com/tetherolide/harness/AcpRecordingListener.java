package com.tetherolide.harness;

import java.util.ArrayList;

/** Listener that records typed ACP events next to their raw payloads. */
public final class AcpRecordingListener implements TypedHarnessListener {

    public final ArrayList<HarnessEvent> typed = new ArrayList<HarnessEvent>();
    public final ArrayList<String> methods = new ArrayList<String>();
    public final ArrayList<String> payloads = new ArrayList<String>();
    public final ArrayList<String> errors = new ArrayList<String>();
    public String stopReason = "";

    public void onEvent(String method, String payloadJson) {
        methods.add(method);
        payloads.add(payloadJson);
    }

    public void onTypedEvent(HarnessEvent event) {
        typed.add(event);
    }

    public void onError(String message) {
        errors.add(message);
    }

    public void onComplete(String reason) {
        this.stopReason = reason;
    }

    /** First typed ACP event of the given type, or null. */
    public AcpEvent first(String type) {
        for (int index = 0; index < typed.size(); index++) {
            AcpEvent event = typed.get(index).getAcpEvent();
            if (event != null && event.getType().equals(type)) {
                return event;
            }
        }
        return null;
    }
}
