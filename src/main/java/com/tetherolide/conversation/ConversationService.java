package com.tetherolide.conversation;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.Conversation;
import com.tetherolide.provider.ToolCall;
import com.tetherolide.storage.ConversationRepository;
import java.io.IOException;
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
        // Why: the repository persists updatedAt, so it must be fresh before the write.
        conversation.setUpdatedAt(System.currentTimeMillis());
        repository.save(conversation);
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

    public ChatMessage appendToolCalls(UUID conversationId, List<ToolCall> calls)
            throws IOException {
        return this.appendToolCalls(conversationId, calls, "");
    }

    public ChatMessage appendToolCalls(UUID conversationId, List<ToolCall> calls, String text)
            throws IOException {
        ChatMessage message = new ChatMessage();
        message.setConversationId(conversationId);
        message.setRole("assistant");
        StringBuilder searchableText = new StringBuilder();
        if (text != null && text.length() > 0) {
            searchableText.append(text);
        }
        for (int index = 0; index < calls.size(); index++) {
            ToolCall call = calls.get(index);
            if (searchableText.length() > 0) {
                searchableText.append('\n');
            }
            searchableText.append("Tool call: ").append(call.getName())
                .append("\nArguments: ").append(call.getArguments());
        }
        message.setText(searchableText.toString());
        message.setContentJson(ToolMessageContent.calls(calls, text));
        this.repository.appendMessage(message);
        return message;
    }

    public ChatMessage appendToolResult(UUID conversationId, ToolCall call, String content,
                                        boolean error) throws IOException {
        ChatMessage message = new ChatMessage();
        message.setConversationId(conversationId);
        message.setRole("tool");
        message.setText(content == null ? "" : content);
        message.setContentJson(ToolMessageContent.result(call, content, error));
        this.repository.appendMessage(message);
        return message;
    }

    public List<ChatMessage> messages(UUID conversationId, int limit, long beforeSequence) {
        return repository.messages(conversationId, limit, beforeSequence);
    }

    public List<ChatMessage> search(String query, int limit, int offset) {
        return repository.search(query, limit, offset);
    }
}
