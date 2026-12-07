package com.tetherolide.lab;

import java.util.ArrayList;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies line alignment and change marking for the side-by-side diff. */
public final class ComparisonDiffTest {

    @Test
    public void identicalOutputsHaveNoChangedLines() {
        ArrayList<ComparisonDiff.DiffLine> lines =
            ComparisonDiff.diff("same\noutput", "same\noutput");
        Assertions.assertEquals(2, lines.size());
        Assertions.assertFalse(lines.get(0).isChanged());
        Assertions.assertFalse(lines.get(1).isChanged());
        Assertions.assertTrue(ComparisonDiff.identical("same\noutput", "same\noutput"));
    }

    @Test
    public void differingLineIsMarked() {
        ArrayList<ComparisonDiff.DiffLine> lines =
            ComparisonDiff.diff("keep\nold value", "keep\nnew value");
        Assertions.assertEquals(2, lines.size());
        Assertions.assertFalse(lines.get(0).isChanged());
        Assertions.assertTrue(lines.get(1).isChanged());
        Assertions.assertEquals("old value", lines.get(1).getLeftText());
        Assertions.assertEquals("new value", lines.get(1).getRightText());
        Assertions.assertFalse(ComparisonDiff.identical("keep\nold value", "keep\nnew value"));
    }

    @Test
    public void shorterSideIsPaddedWithEmptyLines() {
        ArrayList<ComparisonDiff.DiffLine> lines = ComparisonDiff.diff("one", "one\ntwo\nthree");
        Assertions.assertEquals(3, lines.size());
        Assertions.assertFalse(lines.get(0).isChanged());
        Assertions.assertEquals("", lines.get(1).getLeftText());
        Assertions.assertEquals("two", lines.get(1).getRightText());
        Assertions.assertTrue(lines.get(1).isChanged());
    }

    @Test
    public void nullOutputsAreTreatedAsEmpty() {
        ArrayList<ComparisonDiff.DiffLine> lines = ComparisonDiff.diff(null, null);
        Assertions.assertEquals(1, lines.size());
        Assertions.assertFalse(lines.get(0).isChanged());
        Assertions.assertEquals("", lines.get(0).getLeftText());
    }
}
