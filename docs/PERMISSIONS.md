# Permissions

The declarative engine evaluates workspace, tool, operation, path, command, and risk dimensions. Outcomes are ALLOW, ASK, DENY, ALLOW_ONCE, and ALLOW_WITHIN_SCOPE. Deny always takes precedence.

Defaults: reads and Git inspection inside the workspace are allowed; modifications, deletion, and command execution ask; access outside the workspace, credentials, and untrusted MCP tools are denied. Decisions are appended to a hash-chained audit log.
