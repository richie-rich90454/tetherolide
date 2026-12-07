package com.tetherolide.domain;

import com.tetherolide.conversation.advanced.MessageParts;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Structured parts must survive the existing message_parts codec and stay bounded. */
public final class StructuredPartTest {

    @Test
    public void roundTripThroughStoredPayloadKeepsSchemaAndJson() {
        StructuredPart part = new StructuredPart("invoice.v2", "{\"total\":42}");
        part.preserveProviderPayload("{\"raw\":true}", 1);

        String payload = MessageParts.payloadJson(part);
        MessagePart decoded = MessageParts.decode(0, part.getType(), payload);
        StructuredPart restored = StructuredPart.fromMessagePart(decoded);

        Assertions.assertEquals(MessagePart.STRUCTURED, restored.getType());
        Assertions.assertEquals("invoice.v2", restored.getSchemaId());
        Assertions.assertEquals("{\"total\":42}", restored.getJson());
        Assertions.assertEquals("{\"raw\":true}", restored.getProviderJson());
        Assertions.assertTrue(restored.isTextual());
    }

    @Test
    public void metadataSchemaVersionSurvivesADirectCopy() {
        MessagePart stored = new MessagePart(MessagePart.STRUCTURED, "{}");
        stored.setMetadataSchemaVersion(3);

        StructuredPart restored = StructuredPart.fromMessagePart(stored);
        Assertions.assertEquals(3, restored.getMetadataSchemaVersion());

        restored.setMetadataSchemaVersion(-1);
        Assertions.assertEquals(0, restored.getMetadataSchemaVersion());
    }

    @Test
    public void oversizedJsonIsCutToTheCeiling() {
        StructuredPart part = new StructuredPart();
        part.setJson(repeat('x', StructuredPart.MAX_JSON_CHARS + 10));

        Assertions.assertTrue(part.isTruncated());
        Assertions.assertEquals(StructuredPart.MAX_JSON_CHARS, part.getJson().length());
    }

    @Test
    public void oversizedSchemaIdAndProviderPayloadAreCut() {
        StructuredPart part = new StructuredPart();
        part.setSchemaId(repeat('s', StructuredPart.MAX_SCHEMA_ID_CHARS + 10));
        part.preserveProviderPayload(repeat('p', StructuredPart.MAX_PROVIDER_CHARS + 10), 2);

        Assertions.assertEquals(StructuredPart.MAX_SCHEMA_ID_CHARS, part.getSchemaId().length());
        Assertions.assertEquals(StructuredPart.MAX_PROVIDER_CHARS, part.getProviderJson().length());
        Assertions.assertEquals(2, part.getMetadataSchemaVersion());
    }

    @Test
    public void nullValuesFallBackToEmpty() {
        StructuredPart part = new StructuredPart(null, null);
        Assertions.assertEquals("", part.getSchemaId());
        Assertions.assertEquals("", part.getJson());
        Assertions.assertEquals("", StructuredPart.fromMessagePart(null).getJson());
    }

    private static String repeat(char value, int count) {
        StringBuilder builder = new StringBuilder(count);
        for (int index = 0; index < count; index++) {
            builder.append(value);
        }
        return builder.toString();
    }
}
