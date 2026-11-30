# Security

Credentials are stored by reference through an encrypted AES-256-GCM file fallback with PBKDF2 key derivation; native OS stores are interface hooks. Credentials are never written to prompts, logs, diagnostics exports, or conversation records.

File tools reject traversal and symlink escape. Terminal tools use explicit executable and argument lists with minimal environment, timeouts, and bounded output. Permission decisions are recorded in a tamper-evident audit chain and are covered by the full suite; live OAuth and external harness accounts remain unverified.
