package com.tetherolide.ui.library;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;

class LibraryTextTest {

    @Test
    void parseTagsTrimsDropsBlanksAndDuplicates() {
        List<String> tags = LibraryText.parseTags(" one, two ,, ONE , three ");
        Assertions.assertEquals(List.of("one", "two", "three"), tags);
    }

    @Test
    void parseTagsHandlesNull() {
        Assertions.assertTrue(LibraryText.parseTags(null).isEmpty());
    }

    @Test
    void joinTagsFallsBackToDash() {
        Assertions.assertEquals("—", LibraryText.joinTags(null));
        Assertions.assertEquals("—", LibraryText.joinTags(new ArrayList<String>()));
        List<String> tags = new ArrayList<String>();
        tags.add("a");
        tags.add("b");
        Assertions.assertEquals("a, b", LibraryText.joinTags(tags));
    }

    @Test
    void formatDateHandlesMissingTimestamp() {
        Assertions.assertEquals("—", LibraryText.formatDate(0));
        Assertions.assertNotEquals("—", LibraryText.formatDate(1700000000000L));
    }

    @Test
    void makeTitleUsesRoleOrTruncates() {
        Assertions.assertEquals("user message", LibraryText.makeTitle("   ", "user"));
        Assertions.assertEquals("Conversation message", LibraryText.makeTitle(null, null));
        String longLine = "x".repeat(80);
        String title = LibraryText.makeTitle(longLine, "user");
        Assertions.assertEquals(68, title.length());
        Assertions.assertTrue(title.endsWith("..."));
    }

    @Test
    void sameTextIgnoresSurroundingSpaceAndNulls() {
        Assertions.assertTrue(LibraryText.sameText(null, "  "));
        Assertions.assertTrue(LibraryText.sameText(" note ", "note"));
        Assertions.assertFalse(LibraryText.sameText("note", "notes"));
    }

    @Test
    void pageSummaryDescribesTheVisibleRange() {
        Assertions.assertEquals("No entries", LibraryText.pageSummary(0, 0, 0));
        Assertions.assertEquals("1–25 of 120", LibraryText.pageSummary(0, 25, 120));
        Assertions.assertEquals("26–50 of 120", LibraryText.pageSummary(25, 25, 120));
        Assertions.assertEquals("101–120 of 120", LibraryText.pageSummary(100, 25, 120));
    }

    @Test
    void sortIndicatorMarksOnlyTheActiveColumn() {
        Assertions.assertEquals("", LibraryText.sortIndicator("title", "updated", true));
        Assertions.assertEquals("↑", LibraryText.sortIndicator("title", "title", true));
        Assertions.assertEquals("↓", LibraryText.sortIndicator("updated", "updated", false));
    }
}
