# Storage

H2 2.5.252 is accessed through JDBC only. Migrations V1–V3 are sequential, checksummed, transactional, and preceded by a backup; V3 adds persisted projects. Repositories own transactions and use indexed pagination, and are covered by the full suite.

Attachments are streamed to temporary files, hashed incrementally with SHA-256, deduplicated, and moved atomically into hash-prefixed storage. Metadata lives in H2; payload bytes never enter heap memory in full.
