package com.tetherolide.conversation.advanced;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.Conversation;
import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.storage.Database;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Shared fixtures for advanced conversation tests. */
final class AdvancedTestSupport {

    private AdvancedTestSupport() {
    }

    static Path tempDirectory(String prefix) throws IOException {
        return Files.createTempDirectory(prefix);
    }

    static void deleteTree(Path path) {
        deleteTree(path.toFile());
    }

    static Conversation conversation(Database database, String title) {
        Conversation conversation = new Conversation();
        conversation.setTitle(title);
        new ConversationRepository(database).save(conversation);
        return conversation;
    }

    static ChatMessage message(Conversation conversation, String text, long createdAt) {
        ChatMessage message = new ChatMessage();
        message.setConversationId(conversation.getId());
        message.setText(text);
        message.setContentJson("{\"text\":\"" + text + "\"}");
        message.setCreatedAt(createdAt);
        return message;
    }

    private static void deleteTree(File file) {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (int index = 0; index < children.length; index++) {
                    deleteTree(children[index]);
                }
            }
        }
        file.delete();
    }
}
