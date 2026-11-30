package com.tetherolide.provider.compatibility;

/** Canned response bodies; no live provider data is involved. */
final class FixturePayloads {

    static final String MODELS = "{\"object\":\"list\",\"data\":["
            + "{\"id\":\"fixture-model-a\",\"owned_by\":\"fixture\"},"
            + "{\"id\":\"fixture-model-b\",\"owned_by\":\"fixture\"}]}";

    static final String OPENAI_SSE = "data: {\"id\":\"c1\",\"choices\":[{\"index\":0,"
            + "\"delta\":{\"content\":\"Hel\"},\"finish_reason\":null}]}\n\n"
            + "data: {\"id\":\"c1\",\"choices\":[{\"index\":0,"
            + "\"delta\":{\"content\":\"lo\"},\"finish_reason\":null}]}\n\n"
            + "data: {\"id\":\"c1\",\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":"
            + "[{\"index\":0,\"id\":\"call_1\",\"type\":\"function\",\"function\":"
            + "{\"name\":\"lookup\",\"arguments\":\"{\\\"q\\\":\"}}]},"
            + "\"finish_reason\":null}]}\n\n"
            + "data: {\"id\":\"c1\",\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":"
            + "[{\"index\":0,\"function\":{\"arguments\":\"\\\"x\\\"}\"}}]},"
            + "\"finish_reason\":\"tool_calls\"}]}\n\n"
            + "data: {\"id\":\"c1\",\"choices\":[],\"usage\":{\"prompt_tokens\":10,"
            + "\"completion_tokens\":4}}\n\n"
            + "data: [DONE]\n\n";

    static final String ANTHROPIC_SSE =
            "event: message_start\ndata: {\"type\":\"message_start\",\"message\":{\"usage\":"
            + "{\"input_tokens\":20,\"cache_read_input_tokens\":5,"
            + "\"cache_creation_input_tokens\":3}}}\n\n"
            + "event: content_block_start\ndata: {\"type\":\"content_block_start\","
            + "\"index\":0,\"content_block\":{\"type\":\"text\",\"text\":\"\"}}\n\n"
            + "event: content_block_delta\ndata: {\"type\":\"content_block_delta\","
            + "\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"Hel\"}}\n\n"
            + "event: content_block_delta\ndata: {\"type\":\"content_block_delta\","
            + "\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"lo\"}}\n\n"
            + "event: content_block_start\ndata: {\"type\":\"content_block_start\","
            + "\"index\":1,\"content_block\":{\"type\":\"tool_use\",\"id\":\"toolu_1\","
            + "\"name\":\"lookup\",\"input\":{}}}\n\n"
            + "event: content_block_delta\ndata: {\"type\":\"content_block_delta\","
            + "\"index\":1,\"delta\":{\"type\":\"input_json_delta\","
            + "\"partial_json\":\"{\\\"q\\\":\"}}\n\n"
            + "event: content_block_delta\ndata: {\"type\":\"content_block_delta\","
            + "\"index\":1,\"delta\":{\"type\":\"input_json_delta\","
            + "\"partial_json\":\"\\\"x\\\"}\"}}\n\n"
            + "event: message_delta\ndata: {\"type\":\"message_delta\","
            + "\"delta\":{\"stop_reason\":\"tool_use\"},"
            + "\"usage\":{\"output_tokens\":9}}\n\n"
            + "event: message_stop\ndata: {\"type\":\"message_stop\"}\n\n";

    static final String OLLAMA_TAGS = "{\"models\":["
            + "{\"name\":\"fixture-model:latest\",\"details\":{\"family\":\"fixture\"}}]}";

    static final String OLLAMA_NDJSON =
            "{\"model\":\"fixture-model:latest\",\"message\":{\"role\":\"assistant\","
            + "\"content\":\"Hel\"},\"done\":false}\n"
            + "{\"model\":\"fixture-model:latest\",\"message\":{\"role\":\"assistant\","
            + "\"content\":\"lo\"},\"done\":false}\n"
            + "{\"model\":\"fixture-model:latest\",\"done_reason\":\"stop\",\"done\":true,"
            + "\"prompt_eval_count\":10,\"eval_count\":4}\n";

    private FixturePayloads() {
    }
}
