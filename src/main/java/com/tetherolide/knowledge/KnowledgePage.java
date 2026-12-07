package com.tetherolide.knowledge;

/** One bounded window of a knowledge item's text for paged previews. */
public final class KnowledgePage {

    private final String text;
    private final int offset;
    private final int pageSize;
    private final int totalLength;

    public KnowledgePage(String text, int offset, int pageSize, int totalLength) {
        this.text = text == null ? "" : text;
        this.offset = Math.max(offset, 0);
        this.pageSize = Math.max(pageSize, 1);
        this.totalLength = Math.max(totalLength, 0);
    }

    public String getText() {
        return this.text;
    }

    public int getOffset() {
        return this.offset;
    }

    public int getPageSize() {
        return this.pageSize;
    }

    public int getTotalLength() {
        return this.totalLength;
    }

    public int getPageNumber() {
        return this.offset / this.pageSize + 1;
    }

    public int getPageCount() {
        return this.totalLength == 0 ? 1
            : (this.totalLength + this.pageSize - 1) / this.pageSize;
    }

    public boolean hasPrevious() {
        return this.offset > 0;
    }

    public boolean hasNext() {
        return this.offset + this.text.length() < this.totalLength;
    }
}
