-- Per-message inference metadata so details survive a restart, not just the live session
ALTER TABLE messages ADD COLUMN model_id VARCHAR(256) DEFAULT '' NOT NULL;
ALTER TABLE messages ADD COLUMN provider_account_id VARCHAR(64) DEFAULT '' NOT NULL;
ALTER TABLE messages ADD COLUMN prompt_tokens BIGINT DEFAULT 0 NOT NULL;
ALTER TABLE messages ADD COLUMN completion_tokens BIGINT DEFAULT 0 NOT NULL;
ALTER TABLE messages ADD COLUMN cached_tokens BIGINT DEFAULT 0 NOT NULL;
ALTER TABLE messages ADD COLUMN latency_millis BIGINT DEFAULT 0 NOT NULL;
ALTER TABLE messages ADD COLUMN finish_reason VARCHAR(64) DEFAULT '' NOT NULL;
