package com.tetherolide.ui.data;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Pure formatting and filtering helpers used by the backup history table. */
class DataViewHelpersTest {

    @Test
    void formatHoursKeepsWholeNumbersShort() {
        Assertions.assertEquals("0", DataView.formatHours(0));
        Assertions.assertEquals("24", DataView.formatHours(24));
        Assertions.assertEquals("1.5", DataView.formatHours(1.5));
    }

    @Test
    void formatSizeUsesBinaryUnits() {
        Assertions.assertEquals("0 B", DataView.formatSize(0));
        Assertions.assertEquals("512 B", DataView.formatSize(512));
        Assertions.assertEquals("1 KiB", DataView.formatSize(1024));
        Assertions.assertEquals("1 MiB", DataView.formatSize(1024L * 1024L));
        Assertions.assertEquals("1 GiB", DataView.formatSize(1024L * 1024L * 1024L));
    }

    @Test
    void backupTimestampParsesFolderNames() {
        Assertions.assertEquals(1700000000000L,
            DataView.backupTimestamp("backup-1700000000000"));
        Assertions.assertEquals(1700000000000L,
            DataView.backupTimestamp("backup-1700000000000-2"));
        Assertions.assertEquals(-1L, DataView.backupTimestamp("backup-"));
        Assertions.assertEquals(-1L, DataView.backupTimestamp("other-12"));
        Assertions.assertEquals(-1L, DataView.backupTimestamp(null));
    }

    @Test
    void matchesQueryIgnoresCaseAndBlankQueries() {
        Assertions.assertTrue(DataView.matchesQuery("C:\\Backups\\backup-1", ""));
        Assertions.assertTrue(DataView.matchesQuery("C:\\Backups\\backup-1", "backup"));
        Assertions.assertTrue(DataView.matchesQuery("C:\\Backups\\backup-1", "BACKUPS"));
        Assertions.assertFalse(DataView.matchesQuery("C:\\Backups\\backup-1", "restore"));
        Assertions.assertFalse(DataView.matchesQuery(null, "backup"));
    }
}
