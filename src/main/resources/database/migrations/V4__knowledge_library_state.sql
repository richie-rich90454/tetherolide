ALTER TABLE knowledge_entries ADD favorite BOOLEAN DEFAULT FALSE NOT NULL;
ALTER TABLE knowledge_entries ADD archived BOOLEAN DEFAULT FALSE NOT NULL;
ALTER TABLE knowledge_entries ADD updated_at BIGINT DEFAULT 0 NOT NULL;

UPDATE knowledge_entries SET updated_at = created_at;

CREATE INDEX idx_knowledge_entries_updated ON knowledge_entries(updated_at, id);
CREATE INDEX idx_knowledge_entries_library ON knowledge_entries(archived, favorite, updated_at, id);
