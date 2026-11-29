package com.tetherolide.conversation.advanced;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.storage.ConversationRepository;
import java.util.ArrayList;
import java.util.List;

/** Bounds repository search results to small, deterministic pages. */
public final class ConversationSearchFacade {

    public static final int DEFAULT_PAGE_SIZE = 50;
    public static final int MAX_PAGE_SIZE = 200;

    private final ConversationRepository repository;

    public ConversationSearchFacade(ConversationRepository repository) {
        if (repository == null) {
            throw new IllegalArgumentException("Conversation repository is required");
        }
        this.repository = repository;
    }

    public int count(String query) {
        return this.repository.searchCount(query);
    }

    public List<ChatMessage> search(String query) {
        return this.search(query, 0, DEFAULT_PAGE_SIZE);
    }

    public List<ChatMessage> search(String query, int page) {
        return this.search(query, page, DEFAULT_PAGE_SIZE);
    }

    /** Returns at most pageSize matches; oversized pages are clamped. */
    public List<ChatMessage> search(String query, int page, int pageSize) {
        if (pageSize <= 0) {
            return new ArrayList<ChatMessage>();
        }
        int size = pageSize;
        if (size > MAX_PAGE_SIZE) {
            size = MAX_PAGE_SIZE;
        }
        int safePage = page;
        if (safePage < 0) {
            safePage = 0;
        }
        long offset = (long) safePage * size;
        if (offset > Integer.MAX_VALUE) {
            return new ArrayList<ChatMessage>();
        }
        return this.repository.search(query, size, (int) offset);
    }
}
