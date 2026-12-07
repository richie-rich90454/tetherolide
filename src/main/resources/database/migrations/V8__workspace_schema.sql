CREATE TABLE conversation_collections (
    id BINARY(16) PRIMARY KEY,
    name VARCHAR(256) NOT NULL UNIQUE,
    metadata_json CLOB,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL
);

CREATE TABLE conversation_collection_members (
    collection_id BINARY(16) NOT NULL,
    conversation_id BINARY(16) NOT NULL,
    added_at BIGINT NOT NULL,
    PRIMARY KEY (collection_id, conversation_id),
    FOREIGN KEY (collection_id) REFERENCES conversation_collections(id) ON DELETE CASCADE,
    FOREIGN KEY (conversation_id) REFERENCES conversations(id) ON DELETE CASCADE
);

CREATE INDEX idx_collection_members_conversation ON conversation_collection_members(conversation_id);

CREATE TABLE workspace_files (
    id BINARY(16) PRIMARY KEY,
    workspace_id BINARY(16),
    relative_path VARCHAR(1024) NOT NULL,
    absolute_path VARCHAR(1024),
    media_type VARCHAR(256),
    size_bytes BIGINT NOT NULL DEFAULT 0,
    sha256 BINARY(32),
    state VARCHAR(32) NOT NULL DEFAULT 'indexed',
    metadata_json CLOB,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    FOREIGN KEY (workspace_id) REFERENCES workspaces(id) ON DELETE CASCADE
);

CREATE INDEX idx_workspace_files_workspace ON workspace_files(workspace_id, relative_path);

CREATE TABLE agent_artifacts (
    id BINARY(16) PRIMARY KEY,
    run_id BINARY(16) NOT NULL,
    artifact_type VARCHAR(64) NOT NULL,
    name VARCHAR(512),
    storage_key VARCHAR(1024),
    media_type VARCHAR(256),
    size_bytes BIGINT NOT NULL DEFAULT 0,
    sha256 BINARY(32),
    metadata_json CLOB,
    created_at BIGINT NOT NULL,
    FOREIGN KEY (run_id) REFERENCES agent_runs(id) ON DELETE CASCADE
);

CREATE INDEX idx_agent_artifacts_run ON agent_artifacts(run_id, created_at);

CREATE TABLE agent_relationships (
    id BINARY(16) PRIMARY KEY,
    parent_run_id BINARY(16) NOT NULL,
    child_run_id BINARY(16) NOT NULL,
    relationship VARCHAR(64) NOT NULL,
    metadata_json CLOB,
    created_at BIGINT NOT NULL,
    FOREIGN KEY (parent_run_id) REFERENCES agent_runs(id) ON DELETE CASCADE,
    FOREIGN KEY (child_run_id) REFERENCES agent_runs(id) ON DELETE CASCADE
);

CREATE INDEX idx_agent_relationships_parent ON agent_relationships(parent_run_id);

CREATE INDEX idx_agent_relationships_child ON agent_relationships(child_run_id);

CREATE TABLE provider_auth_sessions (
    id BINARY(16) PRIMARY KEY,
    provider_id VARCHAR(128) NOT NULL,
    account_id BINARY(16),
    flow VARCHAR(64) NOT NULL,
    state VARCHAR(256),
    verifier_ref VARCHAR(256),
    status VARCHAR(32) NOT NULL,
    expires_at BIGINT,
    metadata_json CLOB,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    FOREIGN KEY (account_id) REFERENCES provider_accounts(id) ON DELETE SET NULL
);

CREATE INDEX idx_provider_auth_sessions_provider ON provider_auth_sessions(provider_id, created_at);
