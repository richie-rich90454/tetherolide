package com.tetherolide.conversation;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.Conversation;
import com.tetherolide.storage.ConversationRepository;
import java.util.List;
import java.util.UUID;

/** Coordinates conversation lifecycle and bounded message retrieval. */
public class ConversationService {

    private final ConversationRepository repository;

    public ConversationService(ConversationRepository repositoryValue) {
        this.repository = repositoryValue;
    }

    public Conversation create(String title, String mode) {
        Conversation conversation = new Conversation();
        conversation.setTitle(title == null || title.length() == 0 ? "New conversation" : title);
        conversation.setMode(mode == null ? "chat" : mode);
        repository.save(conversation);
        return conversation;
    }

    public void save(Conversation conversation) {
        repository.save(conversation);
        conversation.setUpdatedAt(System.currentTimeMillis());
    }

    public List<Conversation> list(int limit, int offset) {
        return repository.list(limit, offset);
    }

    public void delete(UUID id) {
        repository.delete(id);
    }

    public ChatMessage append(UUID conversationId, String role, String text) {
        ChatMessage message = new ChatMessage();
        message.setConversationId(conversationId);
        message.setRole(role);
        message.setText(text == null ? "" : text);
        repository.appendMessage(message);
        return message;
    }

    public List<ChatMessage> messages(UUID conversationId, int limit, long beforeSequence) {
        return repository.messages(conversationId, limit, beforeSequence);
    }

    public List<ChatMessage> search(String query, int limit, int offset) {
        return repository.search(query, limit, offset);
    }
}
