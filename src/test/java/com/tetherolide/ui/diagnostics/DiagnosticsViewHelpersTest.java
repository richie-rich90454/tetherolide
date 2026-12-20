package com.tetherolide.ui.diagnostics;

import com.tetherolide.diagnostics.SelfTestStatus;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Pure formatting, bounding and tone helpers used by the diagnostics page. */
class DiagnosticsViewHelpersTest {

    @Test
    void formatBytesUsesBinaryUnits() {
        Assertions.assertEquals("0 B", DiagnosticsView.formatBytes(0));
        Assertions.assertEquals("0 B", DiagnosticsView.formatBytes(-5));
        Assertions.assertEquals("1 KiB", DiagnosticsView.formatBytes(1024));
        Assertions.assertEquals("2 MiB", DiagnosticsView.formatBytes(2L * 1024L * 1024L));
    }

    @Test
    void countTextMarksNegativeCountsUnknown() {
        Assertions.assertEquals("Unknown", DiagnosticsView.countText(-1));
        Assertions.assertEquals("0", DiagnosticsView.countText(0));
        Assertions.assertEquals("7", DiagnosticsView.countText(7));
    }

    @Test
    void boundedLinesKeepsTheRequestedPrefix() {
        List<String> lines = Arrays.asList("a", "b", "c", "d");
        List<String> firstTwo = DiagnosticsView.boundedLines(lines, 2);
        Assertions.assertEquals(2, firstTwo.size());
        Assertions.assertEquals("a", firstTwo.get(0));
        Assertions.assertEquals(4, DiagnosticsView.boundedLines(lines, 10).size());
        Assertions.assertEquals(4, DiagnosticsView.boundedLines(lines, -1).size());
        Assertions.assertEquals(0, DiagnosticsView.boundedLines(null, 3).size());
    }

    @Test
    void statusToneMapsEveryStatus() {
        Assertions.assertEquals("metric-ok", DiagnosticsView.statusTone(SelfTestStatus.PASS));
        Assertions.assertEquals("metric-error", DiagnosticsView.statusTone(SelfTestStatus.FAIL));
        Assertions.assertEquals("metric-warn", DiagnosticsView.statusTone(SelfTestStatus.SKIP));
    }
}
