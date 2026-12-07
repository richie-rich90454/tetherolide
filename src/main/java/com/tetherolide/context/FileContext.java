package com.tetherolide.context;

/**
 * A file-backed context block. Its identity is the path plus the content hash, so
 * the same file refreshed with new content is not mistaken for a duplicate, while
 * an unchanged file repeated at a different position is dropped.
 */
public final class FileContext {

    private final String path;
    private final String content;
    private final String contentHash;

    public FileContext(String pathValue, String contentValue) {
        this.path = pathValue == null ? "" : pathValue;
        this.content = contentValue == null ? "" : contentValue;
        this.contentHash = Hashing.sha256Hex(this.content);
    }

    public String getPath() {
        return path;
    }

    public String getContent() {
        return content;
    }

    public String getContentHash() {
        return contentHash;
    }

    public String identity() {
        return path + "#" + contentHash;
    }
}
