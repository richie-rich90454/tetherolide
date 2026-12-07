package com.tetherolide.ui.chat;

import com.tetherolide.domain.MessagePart;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards attachment classification, chip labels, and bounded document previews. */
public class ChatAttachmentPartsTest {

    @Test
    public void kindLabelsAreTyped() {
        Assertions.assertEquals("Document", AttachmentParts.kindLabel(MessagePart.DOCUMENT));
        Assertions.assertEquals("Audio", AttachmentParts.kindLabel(MessagePart.AUDIO));
        Assertions.assertEquals("Video", AttachmentParts.kindLabel(MessagePart.VIDEO));
        Assertions.assertEquals("Image", AttachmentParts.kindLabel(MessagePart.IMAGE));
        Assertions.assertEquals("Attachment", AttachmentParts.kindLabel("unknown"));
        Assertions.assertEquals("Attachment", AttachmentParts.kindLabel(null));
    }

    @Test
    public void onlyPlainTextAndMarkdownDocumentsPreview() {
        Assertions.assertTrue(AttachmentParts.isPreviewableDocument("text/plain"));
        Assertions.assertTrue(AttachmentParts.isPreviewableDocument("TEXT/MARKDOWN"));
        Assertions.assertTrue(AttachmentParts.isPreviewableDocument("text/x-markdown"));
        Assertions.assertFalse(AttachmentParts.isPreviewableDocument("application/pdf"));
        Assertions.assertFalse(AttachmentParts.isPreviewableDocument("audio/mpeg"));
        Assertions.assertFalse(AttachmentParts.isPreviewableDocument(null));
    }

    @Test
    public void previewNeedsATextDocumentWithContent() {
        MessagePart part = new MessagePart(MessagePart.DOCUMENT, "hello");
        part.setMediaType("text/plain");
        Assertions.assertTrue(AttachmentParts.hasPreview(part));
        part.setType(MessagePart.AUDIO);
        Assertions.assertFalse(AttachmentParts.hasPreview(part));
        part.setType(MessagePart.DOCUMENT);
        part.setText("");
        Assertions.assertFalse(AttachmentParts.hasPreview(part));
    }

    @Test
    public void chipTextSkipsAbsentFields() {
        MessagePart part = new MessagePart(MessagePart.DOCUMENT, "");
        part.setFileName("notes.md");
        part.setMediaType("text/markdown");
        part.setByteSize(2048L);
        Assertions.assertEquals("Document \u00b7 notes.md \u00b7 text/markdown \u00b7 2 KB",
            AttachmentParts.chipText(part));
        MessagePart bare = new MessagePart(MessagePart.VIDEO, "");
        Assertions.assertEquals("Video", AttachmentParts.chipText(bare));
        Assertions.assertEquals("Attachment", AttachmentParts.chipText(null));
    }

    @Test
    public void previewTextIsBoundedAndMarked() {
        Assertions.assertEquals("", AttachmentParts.previewText(null, 10));
        Assertions.assertEquals("short", AttachmentParts.previewText("short", 10));
        StringBuilder longText = new StringBuilder();
        for (int index = 0; index < 100; index++) {
            longText.append('a');
        }
        String cut = AttachmentParts.previewText(longText.toString(), 40);
        Assertions.assertTrue(cut.startsWith("aaaaaaaaaaaaaaaaa"));
        Assertions.assertTrue(cut.endsWith("[preview truncated]"));
        Assertions.assertEquals(40, cut.length());
    }
}
