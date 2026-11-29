CREATE TABLE knowledge_entries (
    id BINARY(16) PRIMARY KEY,
    title VARCHAR(512) NOT NULL,
    source_type VARCHAR(64) NOT NULL,
    source_id VARCHAR(512),
    text CLOB NOT NULL,
    tags_json CLOB,
    created_at BIGINT NOT NULL
);

CREATE INDEX idx_knowledge_entries_source ON knowledge_entries(source_type, source_id);

CREATE INDEX idx_knowledge_entries_created ON knowledge_entries(created_at, id);

CREATE INDEX idx_search_documents_type ON search_documents(document_type);
