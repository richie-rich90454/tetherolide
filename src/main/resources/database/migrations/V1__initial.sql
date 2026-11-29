CREATE TABLE settings (
    setting_key VARCHAR(256) PRIMARY KEY,
    setting_value CLOB
);

CREATE TABLE workspaces (
    id BINARY(16) PRIMARY KEY,
    name VARCHAR(256) NOT NULL,
    root_path VARCHAR(1024),
    metadata_json CLOB,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL
);

CREATE TABLE projects (
    id BINARY(16) PRIMARY KEY,
    workspace_id BINARY(16),
    name VARCHAR(256) NOT NULL,
    root_path VARCHAR(1024),
    metadata_json CLOB,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    FOREIGN KEY (workspace_id) REFERENCES workspaces(id)
);

CREATE TABLE provider_profiles (
    provider_id VARCHAR(128) PRIMARY KEY,
    display_name VARCHAR(256) NOT NULL,
    adapter_kind VARCHAR(64) NOT NULL,
    endpoint VARCHAR(1024),
    auth_type VARCHAR(64),
    capabilities_json CLOB,
    metadata_json CLOB,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL
);

CREATE TABLE provider_accounts (
    id BINARY(16) PRIMARY KEY,
    provider_id VARCHAR(128) NOT NULL,
    display_name VARCHAR(256) NOT NULL,
    auth_type VARCHAR(64) NOT NULL,
    endpoint_id BINARY(16),
    endpoint VARCHAR(1024),
    credential_ref VARCHAR(256),
    metadata_json CLOB,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL
);

CREATE INDEX idx_provider_accounts ON provider_accounts(provider_id, updated_at);

CREATE TABLE provider_endpoints (
    id BINARY(16) PRIMARY KEY,
    account_id BINARY(16),
    name VARCHAR(256) NOT NULL,
    base_url VARCHAR(1024) NOT NULL,
    metadata_json CLOB,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    FOREIGN KEY (account_id) REFERENCES provider_accounts(id) ON DELETE CASCADE
);

CREATE TABLE model_catalog (
    account_id VARCHAR(64) NOT NULL,
    id VARCHAR(512) NOT NULL,
    provider_id VARCHAR(128) NOT NULL,
    display_name VARCHAR(512),
    context_window BIGINT NOT NULL DEFAULT 0,
    streaming BOOLEAN NOT NULL DEFAULT FALSE,
    tools BOOLEAN NOT NULL DEFAULT FALSE,
    structured_output BOOLEAN NOT NULL DEFAULT FALSE,
    reasoning BOOLEAN NOT NULL DEFAULT FALSE,
    vision BOOLEAN NOT NULL DEFAULT FALSE,
    prompt_caching BOOLEAN NOT NULL DEFAULT FALSE,
    unknown_fields_json CLOB,
    metadata_json CLOB,
    PRIMARY KEY (account_id, id)
);

CREATE INDEX idx_model_catalog ON model_catalog(provider_id, id);

CREATE TABLE conversations (
    id BINARY(16) PRIMARY KEY,
    workspace_id BINARY(16),
    mode VARCHAR(16) NOT NULL,
    title VARCHAR(512),
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    pinned BOOLEAN NOT NULL DEFAULT FALSE,
    archived BOOLEAN NOT NULL DEFAULT FALSE,
    metadata_json CLOB,
    FOREIGN KEY (workspace_id) REFERENCES workspaces(id)
);

CREATE INDEX idx_conversation_updated ON conversations(updated_at, id);

CREATE TABLE messages (
    id BINARY(16) PRIMARY KEY,
    conversation_id BINARY(16) NOT NULL,
    sequence_no BIGINT NOT NULL,
    parent_message_id BINARY(16),
    role VARCHAR(32) NOT NULL,
    text CLOB,
    content_version INTEGER NOT NULL,
    content_json CLOB NOT NULL,
    created_at BIGINT NOT NULL,
    FOREIGN KEY (conversation_id) REFERENCES conversations(id) ON DELETE CASCADE
);

CREATE UNIQUE INDEX idx_message_sequence ON messages(conversation_id, sequence_no);

CREATE TABLE message_parts (
    id BINARY(16) PRIMARY KEY,
    message_id BINARY(16) NOT NULL,
    part_index INTEGER NOT NULL,
    part_type VARCHAR(64) NOT NULL,
    payload_json CLOB NOT NULL,
    FOREIGN KEY (message_id) REFERENCES messages(id) ON DELETE CASCADE,
    UNIQUE (message_id, part_index)
);

CREATE TABLE message_branches (
    id BINARY(16) PRIMARY KEY,
    conversation_id BINARY(16) NOT NULL,
    name VARCHAR(256) NOT NULL,
    root_message_id BINARY(16),
    created_at BIGINT NOT NULL,
    FOREIGN KEY (conversation_id) REFERENCES conversations(id) ON DELETE CASCADE
);

CREATE TABLE conversation_summaries (
    conversation_id BINARY(16) PRIMARY KEY,
    summary CLOB NOT NULL,
    token_count INTEGER,
    model_id VARCHAR(512),
    updated_at BIGINT NOT NULL,
    FOREIGN KEY (conversation_id) REFERENCES conversations(id) ON DELETE CASCADE
);

CREATE TABLE agent_runs (
    id BINARY(16) PRIMARY KEY,
    parent_run_id BINARY(16),
    workspace VARCHAR(1024),
    provider_account_id BINARY(16),
    model_id VARCHAR(512),
    harness_id VARCHAR(128) NOT NULL,
    task CLOB,
    state VARCHAR(32) NOT NULL,
    checkpoint_id BINARY(16),
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    metadata_json CLOB
);

CREATE INDEX idx_agent_run_state ON agent_runs(state, updated_at);

CREATE TABLE agent_events (
    id BINARY(16) PRIMARY KEY,
    run_id BINARY(16) NOT NULL,
    sequence_no BIGINT NOT NULL,
    event_type VARCHAR(128) NOT NULL,
    event_version INTEGER NOT NULL,
    payload_json CLOB NOT NULL,
    created_at BIGINT NOT NULL,
    FOREIGN KEY (run_id) REFERENCES agent_runs(id) ON DELETE CASCADE
);

CREATE UNIQUE INDEX idx_agent_event_sequence ON agent_events(run_id, sequence_no);

CREATE TABLE agent_checkpoints (
    id BINARY(16) PRIMARY KEY,
    run_id BINARY(16) NOT NULL,
    sequence_no BIGINT NOT NULL,
    state_json CLOB NOT NULL,
    idempotency_key VARCHAR(256),
    created_at BIGINT NOT NULL,
    FOREIGN KEY (run_id) REFERENCES agent_runs(id) ON DELETE CASCADE,
    UNIQUE (run_id, sequence_no)
);

CREATE TABLE tool_definitions (
    id VARCHAR(256) PRIMARY KEY,
    display_name VARCHAR(256),
    description CLOB,
    schema_json CLOB NOT NULL,
    metadata_json CLOB,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL
);

CREATE TABLE tool_calls (
    id BINARY(16) PRIMARY KEY,
    run_id BINARY(16),
    tool_id VARCHAR(256) NOT NULL,
    arguments_json CLOB NOT NULL,
    result_json CLOB,
    state VARCHAR(32) NOT NULL,
    created_at BIGINT NOT NULL,
    FOREIGN KEY (run_id) REFERENCES agent_runs(id) ON DELETE CASCADE
);

CREATE INDEX idx_tool_calls_run ON tool_calls(run_id, created_at);

CREATE TABLE permission_policies (
    id BINARY(16) PRIMARY KEY,
    scope VARCHAR(64) NOT NULL,
    subject VARCHAR(256),
    tool_pattern VARCHAR(256),
    decision VARCHAR(32) NOT NULL,
    priority INTEGER NOT NULL DEFAULT 0,
    metadata_json CLOB,
    created_at BIGINT NOT NULL
);

CREATE INDEX idx_permission_policies_scope ON permission_policies(scope, subject);

CREATE TABLE permission_decisions (
    id BINARY(16) PRIMARY KEY,
    run_id BINARY(16),
    tool_call_id BINARY(16),
    subject VARCHAR(256),
    outcome VARCHAR(32) NOT NULL,
    reason VARCHAR(512),
    created_at BIGINT NOT NULL
);

CREATE INDEX idx_permission_decisions_run ON permission_decisions(run_id, created_at);

CREATE TABLE approvals (
    id BINARY(16) PRIMARY KEY,
    run_id BINARY(16),
    requested_by VARCHAR(256),
    decision VARCHAR(32) NOT NULL,
    reason VARCHAR(512),
    metadata_json CLOB,
    created_at BIGINT NOT NULL,
    resolved_at BIGINT
);

CREATE INDEX idx_approvals_run ON approvals(run_id, created_at);

CREATE TABLE audit_events (
    id BINARY(16) PRIMARY KEY,
    event_type VARCHAR(128) NOT NULL,
    actor VARCHAR(256),
    subject VARCHAR(256),
    outcome VARCHAR(32),
    payload_json CLOB,
    created_at BIGINT NOT NULL
);

CREATE INDEX idx_audit_events_time ON audit_events(created_at, id);

CREATE TABLE attachments (
    id BINARY(16) PRIMARY KEY,
    sha256 BINARY(32) NOT NULL,
    size_bytes BIGINT NOT NULL,
    media_type VARCHAR(256),
    storage_key VARCHAR(256) NOT NULL,
    file_name VARCHAR(512),
    created_at BIGINT NOT NULL
);

CREATE UNIQUE INDEX idx_attachment_hash ON attachments(sha256);

CREATE UNIQUE INDEX idx_attachment_key ON attachments(storage_key);

CREATE TABLE message_attachments (
    message_id BINARY(16) NOT NULL,
    attachment_id BINARY(16) NOT NULL,
    PRIMARY KEY (message_id, attachment_id),
    FOREIGN KEY (message_id) REFERENCES messages(id) ON DELETE CASCADE,
    FOREIGN KEY (attachment_id) REFERENCES attachments(id) ON DELETE CASCADE
);

CREATE INDEX idx_message_attachments_attachment ON message_attachments(attachment_id);

CREATE TABLE knowledge_items (
    id BINARY(16) PRIMARY KEY,
    workspace_id BINARY(16),
    title VARCHAR(512) NOT NULL,
    source_path VARCHAR(1024),
    content CLOB,
    metadata_json CLOB,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    FOREIGN KEY (workspace_id) REFERENCES workspaces(id)
);

CREATE TABLE search_documents (
    id BINARY(16) PRIMARY KEY,
    document_type VARCHAR(64) NOT NULL,
    conversation_id BINARY(16),
    message_id BINARY(16),
    title VARCHAR(512),
    metadata_json CLOB,
    created_at BIGINT NOT NULL
);

CREATE INDEX idx_search_documents_message ON search_documents(message_id);

CREATE TABLE search_terms (
    id BINARY(16) PRIMARY KEY,
    term VARCHAR(256) NOT NULL UNIQUE
);

CREATE TABLE search_postings (
    term_id BINARY(16) NOT NULL,
    document_id BINARY(16) NOT NULL,
    position INTEGER NOT NULL,
    PRIMARY KEY (term_id, document_id, position),
    FOREIGN KEY (term_id) REFERENCES search_terms(id) ON DELETE CASCADE,
    FOREIGN KEY (document_id) REFERENCES search_documents(id) ON DELETE CASCADE
);

CREATE INDEX idx_search_postings_document ON search_postings(document_id);

CREATE TABLE harness_profiles (
    id VARCHAR(128) PRIMARY KEY,
    display_name VARCHAR(256) NOT NULL,
    command VARCHAR(1024),
    protocol VARCHAR(64),
    metadata_json CLOB,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL
);

CREATE TABLE harness_sessions (
    id BINARY(16) PRIMARY KEY,
    profile_id VARCHAR(128) NOT NULL,
    run_id BINARY(16),
    state VARCHAR(32) NOT NULL,
    metadata_json CLOB,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    FOREIGN KEY (profile_id) REFERENCES harness_profiles(id)
);

CREATE INDEX idx_harness_sessions_run ON harness_sessions(run_id, created_at);

CREATE TABLE plugin_registry (
    id VARCHAR(256) PRIMARY KEY,
    display_name VARCHAR(256) NOT NULL,
    version VARCHAR(64),
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    metadata_json CLOB,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL
);

CREATE TABLE plugin_permissions (
    plugin_id VARCHAR(256) NOT NULL,
    permission VARCHAR(256) NOT NULL,
    decision VARCHAR(32) NOT NULL,
    created_at BIGINT NOT NULL,
    PRIMARY KEY (plugin_id, permission),
    FOREIGN KEY (plugin_id) REFERENCES plugin_registry(id) ON DELETE CASCADE
);

CREATE TABLE prompt_profiles (
    id BINARY(16) PRIMARY KEY,
    name VARCHAR(256) NOT NULL,
    profile_json CLOB NOT NULL,
    metadata_json CLOB,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL
);
