package com.tetherolide.ui.data;

import com.tetherolide.storage.AttachmentStore;
import com.tetherolide.storage.Database;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.sql.Connection;
import java.sql.PreparedStatement;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Cleanup action wiring and store-backed execution without a JavaFX toolkit. */
public class DataViewCleanupTest {

    @Test
    public void cleanupActionUsesConfirmationExecutorAndNamedResult() throws IOException {
        String source = new String(Files.readAllBytes(Paths.get(
            "src/main/java/com/tetherolide/ui/data/DataView.java")), StandardCharsets.UTF_8);
        Assertions.assertTrue(source.contains("\"Cleanup unreferenced attachments\""));
        Assertions.assertTrue(source.contains("new Alert(Alert.AlertType.CONFIRMATION)"));
        Assertions.assertTrue(source.contains("submit(new CleanupTask("));
        Assertions.assertTrue(source.contains("Platform.runLater(new CleanupSucceeded())"));
        Assertions.assertTrue(source.contains("attachments.deleteUnreferenced()"));
        Assertions.assertTrue(source.contains("24-hour grace period"));
    }

    @Test
    public void cleanupTaskCallsStoreAndReportsSuccess() throws Exception {
        Path root = Files.createTempDirectory("tetherolide-cleanup-ui-");
        Database database = new Database(root);
        try {
            database.migrate();
            AttachmentStore store = new AttachmentStore(root.resolve("attachments"), database);
            Path payload = Files.write(root.resolve("payload.txt"),
                "data".getBytes(StandardCharsets.UTF_8));
            store.store(payload, "payload.txt", "text/plain");
            Assertions.assertEquals(1, store.list().size());
            Connection connection = database.connection();
            try {
                // Only this fixture is aged past the grace period; no message references it.
                PreparedStatement statement = connection.prepareStatement(
                    "UPDATE attachments SET created_at = ?");
                try {
                    statement.setLong(1, System.currentTimeMillis() - 90000000L);
                    statement.executeUpdate();
                } finally {
                    statement.close();
                }
            } finally {
                connection.close();
            }

            RecordingResult result = new RecordingResult();
            new DataView.CleanupTask(store, result).run();
            Assertions.assertTrue(result.done);
            Assertions.assertEquals("", result.error);
            Assertions.assertEquals(0, store.list().size());
        } finally {
            database.close();
            Files.walkFileTree(root, new DeleteVisitor());
        }
    }

    private static final class RecordingResult implements DataView.CleanupResult {

        boolean done;
        String error = "";

        public void complete(String errorMessage) {
            done = true;
            error = errorMessage;
        }
    }

    private static final class DeleteVisitor extends SimpleFileVisitor<Path> {

        @Override
        public FileVisitResult visitFile(Path file, BasicFileAttributes attributes)
                throws IOException {
            Files.delete(file);
            return FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult postVisitDirectory(Path directory, IOException error)
                throws IOException {
            Files.delete(directory);
            return FileVisitResult.CONTINUE;
        }
    }
}
