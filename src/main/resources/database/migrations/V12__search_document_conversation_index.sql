-- Sidebar search looks up one conversation's message documents by conversation id.
CREATE INDEX idx_search_documents_conversation ON search_documents(conversation_id, id);
