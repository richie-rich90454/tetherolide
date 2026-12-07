package com.tetherolide.performance;

import com.tetherolide.domain.Attachment;
import com.tetherolide.storage.AttachmentStore;
import com.tetherolide.storage.Database;
import com.tetherolide.stress.StressFiles;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** FULL_PLAN 24: attachment storage and read timing for a large local file. */
public class AttachmentProcessingBenchmarkTest {

    private static final int FILE_BYTES = 4 * 1024 * 1024;
    private static final int WRITE_BUFFER = 65536;
    private static final long TIME_CEILING_MILLIS = 30000L;
    private static final long HEAP_CEILING_BYTES = 64L * 1024L * 1024L;

    @Test
    @Timeout(120)
    public void largeAttachmentStoresAndReadsWithinBounds() throws Exception {
        Path directory = StressFiles.newDirectory("tetherolide-attachment-benchmark-");
        Database database = null;
        try {
            database = new Database(directory);
            database.migrate();
            AttachmentStore store = new AttachmentStore(directory.resolve("attachments"),
                database);
            Path source = directory.resolve("large-payload.bin");
            writePayload(source);

            long heapBefore = BenchmarkSupport.settledHeap();
            long storeStart = System.nanoTime();
            Attachment attachment = store.store(source, "large-payload.bin",
                "application/octet-stream");
            long storeElapsed = System.nanoTime() - storeStart;
            long heapAfter = BenchmarkSupport.settledHeap();

            long hashStart = System.nanoTime();
            byte[] digest = store.hash(source);
            long hashElapsed = System.nanoTime() - hashStart;

            long openStart = System.nanoTime();
            Path stored = store.open(attachment.getId());
            long openElapsed = System.nanoTime() - openStart;
            Assertions.assertNotNull(stored);

            long readStart = System.nanoTime();
            long readBytes = countBytes(stored);
            long readElapsed = System.nanoTime() - readStart;

            long dedupStart = System.nanoTime();
            Attachment duplicate = store.store(source, "large-payload.bin",
                "application/octet-stream");
            long dedupElapsed = System.nanoTime() - dedupStart;

            System.out.println("[attachment] bytes: " + FILE_BYTES);
            printTimings(storeElapsed, hashElapsed, openElapsed, readElapsed, dedupElapsed);
            System.out.println("[attachment] heap delta after collection: "
                + BenchmarkSupport.mib(heapAfter - heapBefore) + " MiB");

            Assertions.assertEquals(FILE_BYTES, attachment.getSizeBytes());
            Assertions.assertEquals(FILE_BYTES, readBytes);
            Assertions.assertEquals(attachment.getId(), duplicate.getId());
            Assertions.assertEquals(java.util.HexFormat.of().formatHex(digest),
                attachment.getSha256());
            Assertions.assertTrue(heapAfter - heapBefore <= HEAP_CEILING_BYTES,
                "attachment processing retained " + BenchmarkSupport.mib(heapAfter - heapBefore)
                    + " MiB");
            Assertions.assertTrue(storeElapsed / 1000000L <= TIME_CEILING_MILLIS,
                "attachment store took " + BenchmarkSupport.millis(storeElapsed) + " ms");
            Assertions.assertTrue(dedupElapsed / 1000000L <= TIME_CEILING_MILLIS,
                "duplicate store took " + BenchmarkSupport.millis(dedupElapsed) + " ms");
        } finally {
            if (database != null) {
                database.close();
            }
            StressFiles.delete(directory);
        }
    }

    private static void printTimings(long storeElapsed, long hashElapsed, long openElapsed,
            long readElapsed, long dedupElapsed) {
        System.out.println("[attachment] store: " + BenchmarkSupport.millis(storeElapsed)
            + " ms, hash: " + BenchmarkSupport.millis(hashElapsed)
            + " ms, open: " + BenchmarkSupport.millis(openElapsed)
            + " ms, read: " + BenchmarkSupport.millis(readElapsed)
            + " ms, dedup store: " + BenchmarkSupport.millis(dedupElapsed) + " ms");
    }

    private static void writePayload(Path target) throws Exception {
        byte[] buffer = new byte[WRITE_BUFFER];
        for (int index = 0; index < buffer.length; index++) {
            buffer[index] = (byte) (index % 251);
        }
        OutputStream output = Files.newOutputStream(target);
        try {
            int remaining = FILE_BYTES;
            while (remaining > 0) {
                int count = Math.min(buffer.length, remaining);
                output.write(buffer, 0, count);
                remaining -= count;
            }
        } finally {
            output.close();
        }
    }

    private static long countBytes(Path file) throws Exception {
        InputStream input = Files.newInputStream(file);
        try {
            byte[] buffer = new byte[WRITE_BUFFER];
            long total = 0L;
            int count = input.read(buffer);
            while (count != -1) {
                total += count;
                count = input.read(buffer);
            }
            return total;
        } finally {
            input.close();
        }
    }
}
