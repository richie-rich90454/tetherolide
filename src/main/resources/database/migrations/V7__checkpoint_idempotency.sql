-- Empty keys mean "not idempotent", so they must be distinct rows rather than one unique value.
UPDATE agent_checkpoints SET idempotency_key = NULL WHERE idempotency_key = '';

CREATE UNIQUE INDEX IF NOT EXISTS idx_agent_checkpoints_idempotency
    ON agent_checkpoints(run_id, idempotency_key);
