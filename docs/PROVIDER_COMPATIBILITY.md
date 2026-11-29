# Provider Compatibility Matrix

This matrix records tested protocol behavior, not vendor endorsement. A JSON profile describes
a documented endpoint; it is not a compatibility claim.

| Integration | Protocol profile | Local fixture tests | Live credentials | Status |
|---|---|---|---|---|
| OpenCode Go / generic OpenAI-compatible | `openai-compatible` | discovery, SSE deltas, tool calls, usage, cancellation | not available | protocol verified |
| OpenAI | `openai-compatible` | same adapter family | not available | protocol verified |
| Anthropic | `anthropic` | messages streaming, cache usage, tool-call fragments | not available | protocol verified |
| Google Gemini (OpenAI-compatible endpoint) | `openai-compatible` | same adapter family | not available | profile only |
| Ollama | `ollama` | `/api/tags`, NDJSON chat, cancellation | not available | protocol verified |
| Azure OpenAI, AWS Bedrock, Vertex AI | provider-specific signing | not implemented | not available | unsupported |
| OpenRouter, DeepSeek, xAI, Mistral, Groq, Together, Fireworks, Cerebras, SambaNova, DeepInfra, Novita, SiliconFlow, Nebius, Hyperbolic, AI21, Moonshot, MiniMax, 01.AI | `openai-compatible` profile data | adapter family tests | not available | profiles only |
| LocalAI, LM Studio, vLLM, llama.cpp server | `openai-compatible` profile data | adapter family tests | not available | profiles only |
| Codex App Server | JSON-RPC stdio | initialize, thread, turn, cancellation, events | not available | experimental, version-pinned |
| OpenCode server | documented HTTP API | adapter implemented; no live server fixture | not available | implemented, unverified live |
| Claude Code CLI | headless CLI | adapter implemented; no live CLI fixture | not available | implemented, unverified live |
| ACP agents | JSON-RPC stdio | initialize, session, prompt, cancel | not available | protocol verified |

Unverified entries must not be described as supported integrations until live or deterministic
protocol fixtures exist for their specific differences (authentication, signing, payload shape).
