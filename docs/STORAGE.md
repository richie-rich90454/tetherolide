# Storage

H2 2.5.252 is accessed through JDBC only. Migrations V1–V12 are sequential, checksummed, transactional, and preceded by a backup; V3 adds persisted projects, V5 model-capability knowledge, V8 the workspace schema, and V10–V12 message metadata, knowledge collections, and conversation indexing. Repositories own transactions and use indexed pagination, and are covered by the full suite.

The database file can be AES-encrypted at rest. `DatabaseEncryption` writes a sidecar marker that records only the key identifier, and `DatabaseKeyProvider` resolves the key from the OS vault or an operator passphrase and checks it against that marker before opening; an encrypted database is never opened as plaintext. Backups are exported as AES-256-GCM envelopes.

Attachments are streamed to temporary files, hashed incrementally with SHA-256, deduplicated, and moved atomically into hash-prefixed storage. Metadata lives in H2; payload bytes never enter heap memory in full.
