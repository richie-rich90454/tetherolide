package com.tetherolide.ui.notifications;

/** One immutable notification entry. The detail text is already sanitized. */
public final class Notification {

    private final NotificationSeverity severity;
    private final String title;
    private final String detail;
    private final long timestamp;
    private final String workspace;

    Notification(NotificationSeverity severityValue, String titleValue, String detailValue,
                 long timestampValue, String workspaceValue) {
        this.severity = severityValue;
        this.title = titleValue;
        this.detail = detailValue;
        this.timestamp = timestampValue;
        this.workspace = workspaceValue;
    }

    public NotificationSeverity getSeverity() {
        return severity;
    }

    public String getTitle() {
        return title;
    }

    public String getDetail() {
        return detail;
    }

    public long getTimestamp() {
        return timestamp;
    }

    /** Workspace the event belongs to, or null when it is not workspace specific. */
    public String getWorkspace() {
        return workspace;
    }

    public boolean hasWorkspace() {
        return workspace != null && workspace.length() > 0;
    }
}
