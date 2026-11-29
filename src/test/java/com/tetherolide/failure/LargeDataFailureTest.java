package com.tetherolide.failure;

import com.tetherolide.context.ContextBuilder;
import com.tetherolide.context.ContextSnapshot;
import com.tetherolide.domain.Attachment;
import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.Conversation;
import com.tetherolide.storage.AttachmentStore;
import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.storage.Database;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Bounded-memory checks for large attachments and long histories. */
public class LargeDataFailureTest {

    private static final int LARGE_BYTES = 8 * 1024 * 1024;
    private static final int REFERENCE_BLOCK = 65536;
    private static final int MESSAGE_COUNT = 200;
    private static final int PAGE_SIZE = 20;
    private static final long HEAP_LIMIT = 128L * 1024L * 1024L;

    @Test
    public void largeAttachmentIsHashedAndStoredWithBoundedHeap() throws Exception {
        Path directory = FailureFiles.newDirectory("tetherolide-failure-large-");
        Database database = null;
        try {
            Path source = directory.resolve("payload.bin");
            FailureFiles.writeFilled(source, LARGE_BYTES);
            database = new Database(directory);
            database.migrate();
            AttachmentStore store = new AttachmentStore(directory.resolve("attachments"), database);

            Runtime runtime = Runtime.getRuntime();
            runtime.gc();
            long before = runtime.totalMemory() - runtime.freeMemory();
            byte[] digest = store.hash(source);
            Attachment saved = store.store(source, "payload.bin", "application/octet-stream");
            runtime.gc();
            long after = runtime.totalMemory() - runtime.freeMemory();

            Assertions.assertArrayEquals(referenceDigest(source), digest);
            Assertions.assertEquals(HexFormat.of().formatHex(digest), saved.getSha256());
            Assertions.assertEquals(LARGE_BYTES, saved.getSizeBytes());
            Assertions.assertTrue(after - before < HEAP_LIMIT,
                "Streaming used " + (after - before) + " bytes of heap");
        } finally {
            if (database != null) {
                database.close();
            }
            FailureFiles.delete(directory);
        }
    }

    @Test
    public void longHistoryPagesStayBoundedAndContextDropsExcessMessages() throws Exception {
        Path directory = FailureFiles.newDirectory("tetherolide-failure-history-");
        Database database = null;
        try {
            database = new Database(directory);
            database.migrate();
            ConversationRepository repository = new ConversationRepository(database);
            Conversation conversation = new Conversation();
            repository.save(conversation);
            UUID conversationId = conversation.getId();
            ArrayList<ChatMessage> history = new ArrayList<ChatMessage>();
            for (int index = 0; index < MESSAGE_COUNT; index++) {
                ChatMessage message = new ChatMessage();
                message.setConversationId(conversationId);
                message.setRole(index % 2 == 0 ? "user" : "assistant");
                message.setText("history marker anchor" + index);
                message.setCreatedAt(1000L + index);
                repository.appendMessage(message);
                history.add(message);
            }

            List<ChatMessage> firstPage = repository.messages(conversationId, PAGE_SIZE, 0);
            List<ChatMessage> secondPage = repository.messages(
                conversationId, PAGE_SIZE, firstPage.get(0).getSequence());
            Assertions.assertEquals(PAGE_SIZE, firstPage.size());
            Assertions.assertEquals(PAGE_SIZE, secondPage.size());
            Assertions.assertTrue(firstPage.size() < MESSAGE_COUNT);
            Assertions.assertEquals(MESSAGE_COUNT, firstPage.get(firstPage.size() - 1).getSequence());
            Assertions.assertTrue(secondPage.get(secondPage.size() - 1).getSequence()
                < firstPage.get(0).getSequence());

            ContextSnapshot context = new ContextBuilder().build(
                "system", "workspace", "[]", history, 64);
            Assertions.assertTrue(context.getMessages().size() > 0);
            Assertions.assertTrue(context.getMessages().size() <= PAGE_SIZE);
            Assertions.assertTrue(context.getDroppedMessages() > 0);
        } finally {
            if (database != null) {
                database.close();
            }
            FailureFiles.delete(directory);
        }
    }

    private static byte[] referenceDigest(Path source) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] block = new byte[REFERENCE_BLOCK];
        InputStream input = Files.newInputStream(source);
        try {
            int count = input.read(block);
            while (count >= 0) {
                digest.update(block, 0, count);
                count = input.read(block);
            }
        } finally {
            input.close();
        }
        return digest.digest();
    }
}
