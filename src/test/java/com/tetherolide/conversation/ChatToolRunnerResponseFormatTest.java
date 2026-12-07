package com.tetherolide.conversation;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.tetherolide.provider.InferenceRequest;
import org.junit.jupiter.api.Test;

/** The chat tool loop preserves a caller's format and defaults only tool turns. */
class ChatToolRunnerResponseFormatTest {

    @Test
    void copyPreservesTheRequestedFormat() {
        InferenceRequest source = new InferenceRequest();
        source.requestJsonSchema("order", "{\"type\":\"object\"}");
        InferenceRequest copy = new ChatToolRunner().copy(source);
        assertEquals(InferenceRequest.ResponseFormat.JSON_SCHEMA, copy.getResponseFormat());
        assertEquals("order", copy.getResponseSchemaId());
        assertEquals("{\"type\":\"object\"}", copy.getResponseSchemaJson());
    }

    @Test
    void copyKeepsTheDefaultWhenTheCallerRequestedNothing() {
        InferenceRequest source = new InferenceRequest();
        InferenceRequest copy = new ChatToolRunner().copy(source);
        assertEquals(InferenceRequest.ResponseFormat.NONE, copy.getResponseFormat());
        assertEquals("", copy.getResponseSchemaId());
        assertEquals("", copy.getResponseSchemaJson());
    }
}
