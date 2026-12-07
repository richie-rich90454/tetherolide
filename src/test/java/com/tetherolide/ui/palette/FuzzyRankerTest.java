package com.tetherolide.ui.palette;

import java.util.ArrayList;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Deterministic scoring and the hard result bound of the palette ranker. */
public final class FuzzyRankerTest {

    @Test
    public void betterMatchesScoreHigher() {
        int exact = FuzzyRanker.score("settings", "settings");
        int prefix = FuzzyRanker.score("set", "settings");
        int contains = FuzzyRanker.score("ting", "settings");
        int subsequence = FuzzyRanker.score("stg", "settings");
        Assertions.assertTrue(exact > prefix);
        Assertions.assertTrue(prefix > contains);
        Assertions.assertTrue(contains > subsequence);
        Assertions.assertTrue(subsequence > 0);
    }

    @Test
    public void nonMatchIsRejected() {
        Assertions.assertEquals(-1, FuzzyRanker.score("xyz", "settings"));
        Assertions.assertEquals(-1, FuzzyRanker.score("abc", ""));
    }

    @Test
    public void scoringIsCaseInsensitiveAndDeterministic() {
        Assertions.assertEquals(FuzzyRanker.score("Chat", "New Chat"),
            FuzzyRanker.score("chat", "new chat"));
        Assertions.assertEquals(FuzzyRanker.score("lib", "Library"),
            FuzzyRanker.score("lib", "Library"));
    }

    @Test
    public void emptyQueryKeepsEverythingAtZero() {
        Assertions.assertEquals(0, FuzzyRanker.score("", "anything"));
        Assertions.assertEquals(0, FuzzyRanker.score("   ", "anything"));
    }

    @Test
    public void rankingNeverExceedsFiftyRows() {
        ArrayList<PaletteEntry> entries = new ArrayList<PaletteEntry>();
        for (int index = 0; index < 120; index++) {
            entries.add(new PaletteEntry(PaletteEntry.WORKSPACE,
                "Workspace " + index, "Navigation", "route-" + index));
        }
        ArrayList<PaletteEntry> ranked = FuzzyRanker.rank("workspace", entries, 120);
        Assertions.assertEquals(FuzzyRanker.MAX_RESULTS, ranked.size());
    }

    @Test
    public void rankingRespectsSmallerLimitsAndDropsNonMatches() {
        ArrayList<PaletteEntry> entries = new ArrayList<PaletteEntry>();
        entries.add(new PaletteEntry(PaletteEntry.COMMAND, "Open settings", "", "a"));
        entries.add(new PaletteEntry(PaletteEntry.COMMAND, "New chat", "", "b"));
        entries.add(new PaletteEntry(PaletteEntry.COMMAND, "Toggle theme", "", "c"));
        ArrayList<PaletteEntry> ranked = FuzzyRanker.rank("set", entries, 10);
        Assertions.assertEquals(1, ranked.size());
        Assertions.assertEquals("Open settings", ranked.get(0).getLabel());
        Assertions.assertEquals(0, FuzzyRanker.rank("set", entries, 0).size());
    }

    @Test
    public void equalScoresKeepOriginalOrder() {
        ArrayList<PaletteEntry> entries = new ArrayList<PaletteEntry>();
        entries.add(new PaletteEntry(PaletteEntry.WORKSPACE, "Alpha", "", "a"));
        entries.add(new PaletteEntry(PaletteEntry.WORKSPACE, "Alpha", "", "b"));
        ArrayList<PaletteEntry> ranked = FuzzyRanker.rank("alpha", entries, 10);
        Assertions.assertEquals(2, ranked.size());
        Assertions.assertEquals("a", ranked.get(0).getTarget());
        Assertions.assertEquals("b", ranked.get(1).getTarget());
    }
}
