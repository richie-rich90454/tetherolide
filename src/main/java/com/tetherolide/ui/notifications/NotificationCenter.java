package com.tetherolide.ui.notifications;

import com.tetherolide.policy.ErrorText;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Bounded, thread-safe store of recent notifications. It is deliberately
 * JavaFX-free so it can be posted to from worker threads and tested directly;
 * the UI layer listens by re-reading the snapshot on the JavaFX thread.
 */
public final class NotificationCenter {

    public static final int MAX_ENTRIES = 100;

    // Why: error details can carry credentials, so the shared filter replaces them.
    private static final String DETAIL_FALLBACK = "Details hidden.";

    private final List<Notification> entries = new ArrayList<Notification>();
    private int unread;

    /** Adds one entry, dropping the oldest when the bound is exceeded. */
    public synchronized void post(NotificationSeverity severity, String title,
                                  String detail, String workspace) {
        NotificationSeverity safeSeverity =
            severity == null ? NotificationSeverity.INFO : severity;
        String safeTitle = title == null || title.length() == 0 ? "Notification" : title;
        Notification entry = new Notification(safeSeverity, safeTitle,
            sanitizeDetail(detail), System.currentTimeMillis(), workspace);
        // Newest first so the popup shows the most recent event at the top.
        entries.add(0, entry);
        unread++;
        if (entries.size() > MAX_ENTRIES) {
            entries.remove(entries.size() - 1);
            // Why: unread entries are always the newest, so the clamp only drops
            // a count when the evicted entry was itself unread.
            if (unread > entries.size()) {
                unread = entries.size();
            }
        }
    }

    private static String sanitizeDetail(String detail) {
        if (detail == null || detail.length() == 0) {
            return "";
        }
        return ErrorText.safe(detail, DETAIL_FALLBACK);
    }

    /** Snapshot in newest-first order; callers may keep it without locks. */
    public synchronized List<Notification> list() {
        return Collections.unmodifiableList(new ArrayList<Notification>(entries));
    }

    public synchronized int unreadCount() {
        return unread;
    }

    public synchronized void markAllRead() {
        unread = 0;
    }

    public synchronized void clear() {
        entries.clear();
        unread = 0;
    }
}
