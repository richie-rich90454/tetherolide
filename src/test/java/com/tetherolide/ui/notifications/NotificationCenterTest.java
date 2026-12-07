package com.tetherolide.ui.notifications;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Pure-Java tests for the bounded, thread-safe notification store. */
class NotificationCenterTest {

    @Test
    void keepsNewestEntriesWithinTheBound() {
        NotificationCenter center = new NotificationCenter();
        int total = NotificationCenter.MAX_ENTRIES + 5;
        for (int index = 0; index < total; index++) {
            center.post(NotificationSeverity.INFO, "T" + index, "detail " + index, null);
        }
        List<Notification> entries = center.list();
        assertEquals(NotificationCenter.MAX_ENTRIES, entries.size());
        assertEquals("T" + (total - 1), entries.get(0).getTitle());
        assertEquals("T5", entries.get(entries.size() - 1).getTitle());
    }

    @Test
    void unreadCountTracksPostsAndReads() {
        NotificationCenter center = new NotificationCenter();
        assertEquals(0, center.unreadCount());
        center.post(NotificationSeverity.INFO, "one", "a", null);
        center.post(NotificationSeverity.WARNING, "two", "b", null);
        center.post(NotificationSeverity.ERROR, "three", "c", null);
        assertEquals(3, center.unreadCount());
        center.markAllRead();
        assertEquals(0, center.unreadCount());
        center.post(NotificationSeverity.SUCCESS, "four", "d", null);
        assertEquals(1, center.unreadCount());
    }

    @Test
    void detailIsSanitizedBeforeStorage() {
        NotificationCenter center = new NotificationCenter();
        center.post(NotificationSeverity.ERROR, "Auth",
            "Authorization: Bearer sk-live-secret", null);
        assertEquals("Details hidden.", center.list().get(0).getDetail());

        center.post(NotificationSeverity.ERROR, "Network", "connection refused", null);
        assertEquals("connection refused", center.list().get(0).getDetail());

        center.post(NotificationSeverity.INFO, "Empty", null, null);
        assertEquals("", center.list().get(0).getDetail());
    }

    @Test
    void clearDropsEntriesAndUnreadCount() {
        NotificationCenter center = new NotificationCenter();
        center.post(NotificationSeverity.INFO, "one", "a", null);
        center.post(NotificationSeverity.INFO, "two", "b", null);
        center.clear();
        assertTrue(center.list().isEmpty());
        assertEquals(0, center.unreadCount());
    }

    @Test
    void workspaceIsOptionalAndPreserved() {
        NotificationCenter center = new NotificationCenter();
        center.post(NotificationSeverity.WARNING, "Agent", "paused", "Agents");
        Notification withWorkspace = center.list().get(0);
        assertTrue(withWorkspace.hasWorkspace());
        assertEquals("Agents", withWorkspace.getWorkspace());

        center.post(NotificationSeverity.INFO, "Global", "no workspace", null);
        Notification withoutWorkspace = center.list().get(0);
        assertFalse(withoutWorkspace.hasWorkspace());
    }
}
