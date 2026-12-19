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
| Azure OpenAI, AWS Bedrock, Vertex AI | `bedrock` (AWS SigV4) and `openai-compatible` (Azure, Vertex) | AWS Bedrock adapter family fixture (canned Converse events) plus `AwsSignatureV4Test`; Azure and Vertex are endpoint-required `openai-compatible` profiles | not available | adapter/profiles exist; fixture-tested at the adapter-family level; not live-verified |
| OpenRouter, DeepSeek, xAI, Mistral, Groq, Together, Fireworks, Cerebras, SambaNova, DeepInfra, Novita, SiliconFlow, Nebius, Hyperbolic, AI21, Moonshot, MiniMax, 01.AI | `openai-compatible` profile data | adapter family fixture | not available | profiles only |
| LocalAI, LM Studio, vLLM, llama.cpp server | `openai-compatible` profile data | adapter family fixture | not available | profiles only |
| Codex App Server | JSON-RPC stdio | adapter family fixture: initialize, thread, turn, cancellation, events | not available | experimental, version-pinned; adapter family fixture only |
| OpenCode server | documented HTTP API | adapter-specific fixture tests: `OpenCodeHarnessAdapterTest` (4) | not available | implemented; local fixture-tested; not live-verified |
| Claude Code CLI | headless CLI | adapter-specific fixture tests: `ClaudeCodeHarnessAdapterTest` (5) | not available | implemented; local fixture-tested; not live-verified |
| ACP agents | JSON-RPC stdio | adapter family fixture: initialize, session, prompt, cancel | not available | adapter family fixture only |

## Recorded local fixture results

`ProviderCompatibilityMatrixTest` runs on every `mvn test`. It starts one local JDK HttpServer
that serves generic OpenAI-compatible `/v1/models` and `/v1/chat/completions` (canned SSE),
Anthropic `/v1/messages` (canned SSE), Ollama `/api/tags` and `/api/chat` (canned NDJSON),
OpenAI Responses `/responses`, native Gemini `:streamGenerateContent`, and Bedrock Converse
`/converse` plus `/foundation-models` discovery.
For each profile in `src/main/resources/provider-profiles/profiles.json` (currently 53) it creates
the adapter through `ProviderRouter.create`, points it at that fixture, and records discovery, one
streaming completion, and the adapter's error path. Model counts are the fixture's canned payload
sizes: 2 for `/models`, 1 for Bedrock `/foundation-models` and Ollama `/api/tags`.

| Profile id | Protocol | Discovery | Model count | Streaming chat | Error path |
|---|---|---|---|---|---|
| opencode-go | openai-compatible | PASS | 2 | PASS | PASS |
| opencode-go-anthropic | anthropic | PASS | 2 | PASS | PASS |
| openai | openai-compatible | PASS | 2 | PASS | PASS |
| anthropic | anthropic | PASS | 2 | PASS | PASS |
| google-gemini-openai | openai-compatible | PASS | 2 | PASS | PASS |
| openrouter | openai-compatible | PASS | 2 | PASS | PASS |
| deepseek | openai-compatible | PASS | 2 | PASS | PASS |
| xai | openai-compatible | PASS | 2 | PASS | PASS |
| mistral | openai-compatible | PASS | 2 | PASS | PASS |
| perplexity | openai-compatible | PASS | 2 | PASS | PASS |
| groq | openai-compatible | PASS | 2 | PASS | PASS |
| together | openai-compatible | PASS | 2 | PASS | PASS |
| fireworks | openai-compatible | PASS | 2 | PASS | PASS |
| cerebras | openai-compatible | PASS | 2 | PASS | PASS |
| sambanova | openai-compatible | PASS | 2 | PASS | PASS |
| nvidia-nim | openai-compatible | PASS | 2 | PASS | PASS |
| huggingface-inference | openai-compatible | PASS | 2 | PASS | PASS |
| deepinfra | openai-compatible | PASS | 2 | PASS | PASS |
| novita | openai-compatible | PASS | 2 | PASS | PASS |
| siliconflow | openai-compatible | PASS | 2 | PASS | PASS |
| nebius | openai-compatible | PASS | 2 | PASS | PASS |
| hyperbolic | openai-compatible | PASS | 2 | PASS | PASS |
| ai21 | openai-compatible | PASS | 2 | PASS | PASS |
| zhipu | openai-compatible | PASS | 2 | PASS | PASS |
| moonshot | openai-compatible | PASS | 2 | PASS | PASS |
| minimax | openai-compatible | PASS | 2 | PASS | PASS |
| volcengine-ark | openai-compatible | PASS | 2 | PASS | PASS |
| 01-ai | openai-compatible | PASS | 2 | PASS | PASS |
| localai | openai-compatible | PASS | 2 | PASS | PASS |
| llama-cpp-server | openai-compatible | PASS | 2 | PASS | PASS |
| lmstudio | openai-compatible | PASS | 2 | PASS | PASS |
| vllm | openai-compatible | PASS | 2 | PASS | PASS |
| ollama | ollama | PASS | 1 | PASS | PASS |
| custom-openai-compatible | openai-compatible | PASS | 2 | PASS | PASS |
| openai-responses | openai-responses | PASS | 2 | PASS | PASS |
| google-gemini-native | gemini | PASS | 2 | PASS | PASS |
| cohere-openai-compat | openai-compatible | PASS | 2 | PASS | PASS |
| upstage | openai-compatible | PASS | 2 | PASS | PASS |
| custom-generic-http | generic-http | PASS | 2 | PASS | PASS |
| aws-bedrock | bedrock | PASS | 1 | PASS | PASS |
| azure-openai | openai-compatible | PASS | 2 | PASS | PASS |
| google-vertex-ai | openai-compatible | PASS | 2 | PASS | PASS |
| cloudflare-workers-ai | openai-compatible | PASS | 2 | PASS | PASS |
| alibaba-dashscope | openai-compatible | PASS | 2 | PASS | PASS |
| baidu-qianfan | openai-compatible | PASS | 2 | PASS | PASS |
| runpod | openai-compatible | PASS | 2 | PASS | PASS |
| baseten | openai-compatible | PASS | 2 | PASS | PASS |
| friendli | openai-compatible | PASS | 2 | PASS | PASS |
| tencent-hunyuan | openai-compatible | PASS | 2 | PASS | PASS |
| naver-hyperclova-x | openai-compatible | PASS | 2 | PASS | PASS |
| modal | openai-compatible | PASS | 2 | PASS | PASS |
| lepton-ai | openai-compatible | PASS | 2 | PASS | PASS |
| databricks-model-serving | openai-compatible | PASS | 2 | PASS | PASS |

PASS in this table means **adapter-family fixture PASS only**: the generic adapter for that
profile's protocol read the canned model list, decoded a canned streaming response with text
deltas, usage, and a done marker, and reported an error when the fixture returned HTTP 500.
It does not mean **live provider tested**. No vendor endpoint was contacted, no live credential
was used, and no vendor-specific authentication, request signing, error format, or payload
quirk was exercised. Each profile's live behavior remains untested.

The test also prints stable lines regenerated on every build, for example
`[compat] anthropic | anthropic | discovery=PASS | chat=PASS`, followed by the error-path line
`[compat] anthropic | error=PASS | models=2`.

Unverified entries must not be described as supported integrations until live or deterministic
protocol fixtures exist for their specific differences (authentication, signing, payload shape).
