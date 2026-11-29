# Storage

H2 2.5.252 is accessed through JDBC only. Migrations are sequential, checksummed, transactional, and preceded by a backup. Repositories own transactions and use indexed pagination.

Attachments are streamed to temporary files, hashed incrementally with SHA-256, deduplicated, and moved atomically into hash-prefixed storage. Metadata lives in H2; payload bytes never enter heap memory in full.
