package com.tetherolide.knowledge;

/** Named filters for {@link KnowledgeRepository#count} and {@link KnowledgeService#count}. */
public final class CountOptions {

    private static final int FAVORITES = 1;
    private static final int ARCHIVED = 2;

    private final int flags;

    private CountOptions(int flags) {
        this.flags = flags;
    }

    /** Counts active entries. */
    public static CountOptions active() {
        return new CountOptions(0);
    }

    /** Counts favorite entries. */
    public static CountOptions favorites() {
        return new CountOptions(FAVORITES);
    }

    /** Counts archived entries. */
    public static CountOptions archived() {
        return new CountOptions(ARCHIVED);
    }

    /** Counts entries that are both favorite and archived. */
    public static CountOptions favoritesArchived() {
        return new CountOptions(FAVORITES | ARCHIVED);
    }

    public CountOptions withFavorites() {
        return new CountOptions(this.flags | FAVORITES);
    }

    public CountOptions withArchived() {
        return new CountOptions(this.flags | ARCHIVED);
    }

    public boolean isFavoritesOnly() {
        return (this.flags & FAVORITES) != 0;
    }

    public boolean isArchivedOnly() {
        return (this.flags & ARCHIVED) != 0;
    }
}
