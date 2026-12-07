package com.tetherolide.conversation;

import com.tetherolide.conversation.advanced.MessageParts;
import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.MessagePart;
import com.tetherolide.provider.RequestMessage;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards bounded encoding and parsing of typed message parts. */
public final class MessagePartsTest {

    @Test
    public void payloadEncodingTruncatesUnboundedText() {
        MessagePart part = new MessagePart(MessagePart.DOCUMENT, repeat('x', 300000));
        part.setFileName(repeat('n', 900));
        String payload = MessageParts.payloadJson(part);

        Assertions.assertTrue(payload.length() < 300000);
        Assertions.assertTrue(payload.contains("[truncated]"));

        MessagePart decoded = MessageParts.decode(0, MessagePart.DOCUMENT, payload);
        Assertions.assertEquals(MessagePart.DOCUMENT, decoded.getType());
        Assertions.assertTrue(decoded.getText().length() <= MessageParts.MAX_TEXT_CHARS);
        Assertions.assertTrue(decoded.getFileName().length() <= MessageParts.MAX_NAME_CHARS);
    }

    @Test
    public void payloadRoundTripKeepsStructuredFields() {
        MessagePart part = new MessagePart(MessagePart.CODE, "int value = 2;");
        part.setLanguage("java");
        part.setByteSize(14L);
        part.setAttachmentId("11111111-1111-1111-1111-111111111111");
        String payload = MessageParts.payloadJson(part);

        MessagePart decoded = MessageParts.decode(3, MessagePart.CODE, payload);
        Assertions.assertEquals(3, decoded.getIndex());
        Assertions.assertEquals("java", decoded.getLanguage());
        Assertions.assertEquals(14L, decoded.getByteSize());
        Assertions.assertEquals("11111111-1111-1111-1111-111111111111",
            decoded.getAttachmentId());
        Assertions.assertEquals("int value = 2;", decoded.getText());
    }

    @Test
    public void contentJsonParsesTextAndMediaParts() {
        String json = "{\"version\":1,\"parts\":["
            + "{\"type\":\"text\",\"text\":\"hello\"},"
            + "{\"type\":\"image\",\"fileName\":\"cat.png\",\"mediaType\":\"image/png\","
            + "\"attachmentId\":\"22222222-2222-2222-2222-222222222222\",\"byteSize\":\"2048\"},"
            + "{\"type\":\"code\",\"language\":\"java\",\"text\":\"int x = 1;\"},"
            + "{\"type\":\"document\",\"fileName\":\"notes.pdf\"}]}";
        List<MessagePart> parts = MessageParts.parseContentJson(json);

        Assertions.assertEquals(4, parts.size());
        Assertions.assertEquals(MessagePart.TEXT, parts.get(0).getType());
        Assertions.assertEquals(MessagePart.IMAGE, parts.get(1).getType());
        Assertions.assertEquals(2048L, parts.get(1).getByteSize());
        Assertions.assertEquals(MessagePart.CODE, parts.get(2).getType());
        Assertions.assertEquals("java", parts.get(2).getLanguage());
        Assertions.assertEquals(MessagePart.DOCUMENT, parts.get(3).getType());
    }

    @Test
    public void plainTextContentYieldsOneTextPart() {
        List<MessagePart> parts = MessageParts.parseContentJson("{\"text\":\"plain\"}");
        Assertions.assertEquals(1, parts.size());
        Assertions.assertEquals("plain", parts.get(0).getText());
    }

    @Test
    public void mediaPartsSkipToolPartsAndRequestsGetDescriptors() {
        ChatMessage message = new ChatMessage();
        message.setText("caption");
        message.setContentJson("{\"version\":1,\"parts\":["
            + "{\"type\":\"text\",\"text\":\"caption\"},"
            + "{\"type\":\"image\",\"fileName\":\"cat.png\",\"mediaType\":\"image/png\","
            + "\"byteSize\":\"2048\"},"
            + "{\"type\":\"tool_call\",\"text\":\"ignored\"}]}");

        List<MessagePart> media = MessageParts.mediaParts(message);
        Assertions.assertEquals(1, media.size());
        Assertions.assertEquals(MessagePart.IMAGE, media.get(0).getType());
        Assertions.assertTrue(MessageParts.describe(media.get(0)).contains("cat.png"));

        RequestMessage request = new RequestMessage("user", "caption");
        MessageParts.applyToRequest(request, message);
        Assertions.assertTrue(request.getContent().startsWith("caption"));
        Assertions.assertTrue(request.getContent().contains("cat.png"));
        Assertions.assertTrue(request.getContent().contains("image/png"));
    }

    private static String repeat(char value, int count) {
        StringBuilder builder = new StringBuilder(count);
        for (int index = 0; index < count; index++) {
            builder.append(value);
        }
        return builder.toString();
    }
}
