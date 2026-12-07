package com.tetherolide.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Dot paths index objects and arrays without losing nested JSON type. */
class JsonPathTest {

    private static final String DOCUMENT = "{\"choices\":[{\"delta\":{\"content\":\"Hi\"},"
            + "\"tool_calls\":[{\"id\":\"call_1\",\"function\":{\"name\":\"lookup\"}}]}],"
            + "\"usage\":{\"prompt_tokens\":3}}";

    @Test
    void resolvesScalarsAndNestedValues() throws Exception {
        assertEquals("Hi", JsonPath.resolve(DOCUMENT, "choices.0.delta.content"));
        assertEquals("call_1", JsonPath.resolve(DOCUMENT, "choices.0.tool_calls.0.id"));
        assertEquals("lookup",
                JsonPath.resolve(DOCUMENT, "choices.0.tool_calls.0.function.name"));
        assertEquals("3", JsonPath.resolve(DOCUMENT, "usage.prompt_tokens"));
    }

    @Test
    void resolvesStructuredValuesAsCompactJson() throws Exception {
        assertEquals("[{\"id\":\"call_1\",\"function\":{\"name\":\"lookup\"}}]",
                JsonPath.resolve(DOCUMENT, "choices.0.tool_calls"));
    }

    @Test
    void missingOrInvalidPathsYieldEmptyText() throws Exception {
        assertEquals("", JsonPath.resolve(DOCUMENT, "choices.2.delta.content"));
        assertEquals("", JsonPath.resolve(DOCUMENT, "usage.missing"));
        assertEquals("", JsonPath.resolve(DOCUMENT, "choices.notAnIndex"));
        assertEquals("", JsonPath.resolve(DOCUMENT, ""));
        assertEquals("", JsonPath.resolve("", "choices"));
    }
}
