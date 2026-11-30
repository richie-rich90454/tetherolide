# Provider Compatibility Matrix

This matrix records local adapter-family fixture behavior, not vendor endorsement and not
per-provider verification. A generic adapter fixture exercises the shared adapter family; it
never verifies a specific provider. A JSON profile describes a documented endpoint; it is not
a compatibility claim. Live credentials are not available in this environment.

| Integration | Protocol profile | Local fixture coverage | Live credentials | Status |
|---|---|---|---|---|
| OpenCode Go / generic OpenAI-compatible | `openai-compatible` | adapter family fixture: discovery, SSE deltas, tool calls, usage, cancellation | not available | adapter family fixture only |
| OpenAI (Chat Completions) | `openai-compatible` | same adapter family fixture as the generic OpenAI-compatible adapter | not available | adapter family fixture only; no provider-specific verification |
| Anthropic | `anthropic` | adapter family fixture: messages streaming, cache usage, tool-call fragments | not available | adapter family fixture only |
| Google Gemini (OpenAI-compatible endpoint) | `openai-compatible` | same adapter family fixture | not available | profile only |
| Ollama | `ollama` | adapter family fixture: `/api/tags`, NDJSON chat, cancellation | not available | adapter family fixture only |
| Azure OpenAI, AWS Bedrock, Vertex AI | provider-specific signing | not implemented | not available | unsupported |
| OpenRouter, DeepSeek, xAI, Mistral, Groq, Together, Fireworks, Cerebras, SambaNova, DeepInfra, Novita, SiliconFlow, Nebius, Hyperbolic, AI21, Moonshot, MiniMax, 01.AI | `openai-compatible` profile data | adapter family fixture | not available | profiles only |
| LocalAI, LM Studio, vLLM, llama.cpp server | `openai-compatible` profile data | adapter family fixture | not available | profiles only |
| Codex App Server | JSON-RPC stdio | adapter family fixture: initialize, thread, turn, cancellation, events | not available | experimental, version-pinned; adapter family fixture only |
| OpenCode server | documented HTTP API | adapter implemented; no adapter-specific fixture test yet | not available | implemented, unverified live; tests pending |
| Claude Code CLI | headless CLI | adapter implemented; no adapter-specific fixture test yet | not available | implemented, unverified live; tests pending |
| ACP agents | JSON-RPC stdio | adapter family fixture: initialize, session, prompt, cancel | not available | adapter family fixture only |

Unverified entries must not be described as supported integrations until live or deterministic
protocol fixtures exist for their specific differences (authentication, signing, payload shape).
