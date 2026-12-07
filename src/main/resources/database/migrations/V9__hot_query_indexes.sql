-- Conversation paging orders by pinned then recency; resumable runs order by recency.
CREATE INDEX idx_conversation_paging ON conversations(pinned DESC, updated_at DESC, id);

CREATE INDEX idx_agent_run_resumable ON agent_runs(updated_at DESC, id);
