package com.tetherolide.provider;

/** One decoded server-sent event. */
public final class SseEvent {

    private final String type;
    private final String data;

    public SseEvent(String eventType, String eventData) {
        this.type = eventType;
        this.data = eventData;
    }

    public String getType() {
        return type;
    }

    public String getData() {
        return data;
    }
}
