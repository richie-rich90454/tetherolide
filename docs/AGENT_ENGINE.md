# Agent Engine

`AgentExecutionTask` implements a bounded loop: plan, construct context, call a model, parse tool calls, evaluate permissions, execute approved tools, append events, write checkpoints, and repeat until completion or budget exhaustion. Chat uses a bounded provider tool loop as well, sharing the scoped tool registry, operation mapping, permission engine, and audit decisions; write, command, and network actions receive a one-time approval prompt.

States and valid transitions are defined in `domain.AgentState`. `AgentCoordinator` bounds concurrency to four runs with a 32-slot queue. Each tool call carries an idempotency key so recovery does not repeat uncertain non-idempotent operations.
