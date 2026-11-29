# Providers

Provider, account, and model are separate entities. Accounts hold credentials by reference; models are discovered dynamically and may also be entered manually. No model enum is used.

Protocol adapters: OpenAI Chat Completions, Anthropic Messages, Ollama, and generic OpenAI-compatible HTTP. SSE and newline-delimited JSON streaming are decoded incrementally with bounded buffers.

Provider profiles are JSON data under `src/main/resources/provider-profiles`. A profile describes a documented endpoint; it is not a verified integration. See `TEST_RESULTS.md` for actual protocol test results.
