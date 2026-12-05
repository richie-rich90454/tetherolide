package com.tetherolide.knowledge;

import com.tetherolide.domain.Ids;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Adds, searches, lists and deletes knowledge items with bounded display snippets. */
public class KnowledgeService {

    public static final int DEFAULT_SNIPPET_CHARS = 240;

    private final KnowledgeRepository repository;

    public KnowledgeService(KnowledgeRepository repository) {
        if (repository == null) {
            throw new IllegalArgumentException("Repository is required");
        }
        this.repository = repository;
    }

    public KnowledgeItem add(String title, String sourceType, String sourceId,
                             String text, List<String> tags) {
        KnowledgeItem item = new KnowledgeItem();
        item.setId(Ids.newId());
        item.setTitle(title == null ? "" : title);
        item.setSourceType(sourceType == null || sourceType.length() == 0 ? "text" : sourceType);
        item.setSourceId(sourceId == null ? "" : sourceId);
        item.setText(text == null ? "" : text);
        item.setTags(tags);
        item.setCreatedAt(System.currentTimeMillis());
        this.repository.save(item);
        return item;
    }

    public void add(KnowledgeItem item) {
        this.repository.save(item);
    }

    /** Adds a validated group of knowledge items as one persistence operation. */
    public void addAll(List<KnowledgeItem> items) {
        this.repository.saveAll(items);
    }

    public KnowledgeItem find(UUID id) {
        return this.repository.find(id);
    }

    public List<KnowledgeItem> list(int limit, int offset) {
        return this.repository.list(limit, offset);
    }

    /** Lists active knowledge entries using the default updated-time order. */
    public List<KnowledgeItem> listAll() {
        return this.repository.list(false, false, null, "updated", false, Integer.MAX_VALUE, 0);
    }

    public List<KnowledgeItem> list(boolean favoritesOnly, boolean archivedOnly, String tag,
                                    String sort, boolean ascending, int limit, int offset) {
        return this.repository.list(favoritesOnly, archivedOnly, tag, sort,
            ascending, limit, offset);
    }

    public List<KnowledgeItem> list(String query, boolean favoritesOnly, boolean archivedOnly,
                                    String tag, String sort, boolean ascending, int limit, int offset) {
        return this.repository.list(query, favoritesOnly, archivedOnly, tag, sort,
            ascending, limit, offset);
    }

    public int count(boolean favoritesOnly, boolean archivedOnly, String tag) {
        return this.repository.count(favoritesOnly, archivedOnly, tag);
    }

    public int count(String query, boolean favoritesOnly, boolean archivedOnly, String tag) {
        return this.repository.count(query, favoritesOnly, archivedOnly, tag);
    }

    public List<String> tags() {
        return this.repository.tags();
    }

    public boolean setFavorite(UUID id, boolean favorite) {
        return this.repository.setFavorite(id, favorite);
    }

    public boolean setArchived(UUID id, boolean archived) {
        return this.repository.setArchived(id, archived);
    }

    public boolean update(KnowledgeItem item) {
        return this.repository.update(item);
    }

    public List<KnowledgeItem> search(String query, int limit, int offset) {
        return this.repository.search(query, limit, offset);
    }

    public int delete(UUID id) {
        return this.repository.delete(id);
    }

    public String snippet(String text, String query, int maxChars) {
        int limit = maxChars > 0 ? maxChars : DEFAULT_SNIPPET_CHARS;
        if (text == null || text.length() == 0) {
            return "";
        }
        String flat = text.replace('\n', ' ').replace('\r', ' ');
        String lower = flat.toLowerCase(Locale.ROOT);
        String[] words = query == null ? new String[0]
            : query.toLowerCase(Locale.ROOT).split(" ");
        int start = 0;
        for (int index = 0; index < words.length; index++) {
            String word = words[index].trim();
            if (word.length() == 0) {
                continue;
            }
            int found = lower.indexOf(word);
            if (found >= 0) {
                start = Math.max(0, found - limit / 4);
                break;
            }
        }
        if (start + limit >= flat.length()) {
            return flat.substring(start);
        }
        return flat.substring(start, start + limit - 3) + "...";
    }
}
