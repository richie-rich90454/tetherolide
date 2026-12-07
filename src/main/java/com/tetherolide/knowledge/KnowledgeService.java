package com.tetherolide.knowledge;

import com.tetherolide.domain.Ids;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Adds, searches, lists and deletes knowledge items with bounded display snippets. */
public class KnowledgeService {

    public static final int DEFAULT_SNIPPET_CHARS = 240;
    public static final int DEFAULT_PAGE_SIZE = 4000;
    public static final int MAX_PAGE_SIZE = 100000;
    public static final int MAX_BULK_ITEMS = 1000;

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

    /** Streams active items to a sink without loading the whole library first. */
    public void exportAll(int pageSize, KnowledgeRepository.ExportSink sink) {
        this.repository.exportAll(pageSize, sink);
    }

    /** Returns one bounded window of an item's text for a paged preview. */
    public KnowledgePage page(UUID id, int offset, int pageSize) {
        int size = pageSize <= 0 ? DEFAULT_PAGE_SIZE : Math.min(pageSize, MAX_PAGE_SIZE);
        KnowledgeItem item = this.repository.find(id);
        if (item == null) {
            return new KnowledgePage("", 0, size, 0);
        }
        String text = item.getText();
        int start = Math.max(0, Math.min(offset, text.length()));
        int end = Math.min(text.length(), start + size);
        return new KnowledgePage(text.substring(start, end), start, size, text.length());
    }

    /** Deletes the selected items and returns how many really existed. */
    public int deleteAll(List<UUID> ids) {
        int deleted = 0;
        List<UUID> bounded = bounded(ids);
        for (int index = 0; index < bounded.size(); index++) {
            deleted += this.repository.delete(bounded.get(index));
        }
        return deleted;
    }

    /** Archives or restores the selected items and returns how many changed. */
    public int archiveAll(List<UUID> ids, boolean archived) {
        int changed = 0;
        List<UUID> bounded = bounded(ids);
        for (int index = 0; index < bounded.size(); index++) {
            if (this.repository.setArchived(bounded.get(index), archived)) {
                changed++;
            }
        }
        return changed;
    }

    /** Adds one tag to each selected item, skipping duplicates, and returns how many changed. */
    public int addTagAll(List<UUID> ids, String tag) {
        String clean = tag == null ? "" : tag.trim();
        if (clean.length() == 0) {
            return 0;
        }
        int changed = 0;
        List<UUID> bounded = bounded(ids);
        for (int index = 0; index < bounded.size(); index++) {
            KnowledgeItem item = this.repository.find(bounded.get(index));
            if (item == null || containsIgnoreCase(item.getTags(), clean)) {
                continue;
            }
            ArrayList<String> tags = new ArrayList<String>(item.getTags());
            tags.add(clean);
            item.setTags(tags);
            if (this.repository.update(item)) {
                changed++;
            }
        }
        return changed;
    }

    private static List<UUID> bounded(List<UUID> ids) {
        ArrayList<UUID> result = new ArrayList<UUID>();
        if (ids == null) {
            return result;
        }
        for (int index = 0; index < ids.size() && result.size() < MAX_BULK_ITEMS; index++) {
            if (ids.get(index) != null) {
                result.add(ids.get(index));
            }
        }
        return result;
    }

    private static boolean containsIgnoreCase(List<String> values, String target) {
        for (int index = 0; index < values.size(); index++) {
            if (values.get(index).equalsIgnoreCase(target)) {
                return true;
            }
        }
        return false;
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
