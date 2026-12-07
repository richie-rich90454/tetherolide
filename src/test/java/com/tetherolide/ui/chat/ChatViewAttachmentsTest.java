package com.tetherolide.ui.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards marker/id reconciliation without starting JavaFX. */
public class ChatViewAttachmentsTest {

    private static final UUID FIRST = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID SECOND = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Test
    public void survivingMarkersLinkTheirIds() {
        List<String> names = names("a.png", "b.pdf");
        List<UUID> ids = ids(FIRST, SECOND);
        List<UUID> linked = ChatView.reconcileAttachmentIds(
            "see [attached: a.png] and [attached: b.pdf]", names, ids);
        Assertions.assertEquals(2, linked.size());
        Assertions.assertEquals(FIRST, linked.get(0));
        Assertions.assertEquals(SECOND, linked.get(1));
    }

    @Test
    public void deletedMarkerDropsItsId() {
        List<UUID> linked = ChatView.reconcileAttachmentIds(
            "only [attached: b.pdf] remains", names("a.png", "b.pdf"), ids(FIRST, SECOND));
        Assertions.assertEquals(1, linked.size());
        Assertions.assertEquals(SECOND, linked.get(0));
    }

    @Test
    public void editedMarkerNoLongerMatches() {
        List<UUID> linked = ChatView.reconcileAttachmentIds(
            "[attached: renamed.png]", names("a.png"), ids(FIRST));
        Assertions.assertTrue(linked.isEmpty());
    }

    @Test
    public void duplicateMarkersLinkEachIdAtMostOnce() {
        List<UUID> linked = ChatView.reconcileAttachmentIds(
            "[attached: a.png] [attached: a.png]", names("a.png"), ids(FIRST));
        Assertions.assertEquals(1, linked.size());
        Assertions.assertEquals(FIRST, linked.get(0));
    }

    @Test
    public void nullInputsAreEmptyNotErrors() {
        Assertions.assertTrue(ChatView.reconcileAttachmentIds(
            null, names("a.png"), ids(FIRST)).isEmpty());
        Assertions.assertTrue(ChatView.reconcileAttachmentIds(
            "x", null, ids(FIRST)).isEmpty());
        Assertions.assertTrue(ChatView.reconcileAttachmentIds(
            "x", names("a.png"), null).isEmpty());
    }

    private static List<String> names(String first) {
        ArrayList<String> values = new ArrayList<String>();
        values.add(first);
        return values;
    }

    private static List<String> names(String first, String second) {
        ArrayList<String> values = new ArrayList<String>();
        values.add(first);
        values.add(second);
        return values;
    }

    private static List<UUID> ids(UUID first) {
        ArrayList<UUID> values = new ArrayList<UUID>();
        values.add(first);
        return values;
    }

    private static List<UUID> ids(UUID first, UUID second) {
        ArrayList<UUID> values = new ArrayList<UUID>();
        values.add(first);
        values.add(second);
        return values;
    }
}
