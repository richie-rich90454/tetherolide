-- Knowledge collections were previously created lazily by the repository.
CREATE TABLE knowledge_collections (
    id BINARY(16) PRIMARY KEY,
    name VARCHAR(256) NOT NULL UNIQUE,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL
);

CREATE TABLE knowledge_collection_members (
    collection_id BINARY(16) NOT NULL,
    item_id BINARY(16) NOT NULL,
    added_at BIGINT NOT NULL,
    PRIMARY KEY (collection_id, item_id),
    FOREIGN KEY (collection_id) REFERENCES knowledge_collections(id) ON DELETE CASCADE,
    FOREIGN KEY (item_id) REFERENCES knowledge_entries(id) ON DELETE CASCADE
);

CREATE INDEX idx_knowledge_collection_members_item
    ON knowledge_collection_members(item_id);
