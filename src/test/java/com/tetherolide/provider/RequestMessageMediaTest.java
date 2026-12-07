package com.tetherolide.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Bounded media parts: encoding, per-part and per-request caps, honest notes. */
class RequestMessageMediaTest {

    @Test
    void mediaPartEncodesDataUrlAndCodeText() {
        RequestMessage.MediaPart image = new RequestMessage.MediaPart(
                RequestMessage.MediaPart.IMAGE, "image/png", "pixel.png");
        image.setData(new byte[] {1, 2, 3});
        assertEquals("AQID", image.base64());
        assertEquals("data:image/png;base64,AQID", image.dataUrl());
        assertEquals(3, image.inlineSize());

        RequestMessage.MediaPart code = new RequestMessage.MediaPart(
                RequestMessage.MediaPart.CODE, "text/plain", "Hello.java");
        code.setData("class Hello {}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertEquals("class Hello {}", code.asText());
        assertEquals("", image.asText());
    }

    @Test
    void mediaPartFallsBackToAKindSpecificMimeType() {
        RequestMessage.MediaPart audio = new RequestMessage.MediaPart(
                RequestMessage.MediaPart.AUDIO, "", "clip");
        assertEquals("audio/wav", audio.effectiveMediaType());
        RequestMessage.MediaPart document = new RequestMessage.MediaPart(
                RequestMessage.MediaPart.DOCUMENT, "", "notes");
        assertEquals("application/pdf", document.effectiveMediaType());
    }

    @Test
    void setDataRejectsAPayloadOverThePerPartCeiling() {
        RequestMessage.MediaPart part = new RequestMessage.MediaPart(
                RequestMessage.MediaPart.IMAGE, "image/png", "huge.png");
        byte[] oversized = new byte[RequestMessage.MAX_PART_BYTES + 1];
        boolean rejected = false;
        try {
            part.setData(oversized);
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        assertTrue(rejected);
        assertFalse(part.hasData());
    }

    @Test
    void addMediaPartStopsAtTheMessageBudget() {
        RequestMessage message = new RequestMessage("user", "Look");
        byte[] half = new byte[RequestMessage.MAX_PART_BYTES];
        RequestMessage.MediaPart first = new RequestMessage.MediaPart(
                RequestMessage.MediaPart.IMAGE, "image/png", "one.png");
        first.setData(half);
        RequestMessage.MediaPart second = new RequestMessage.MediaPart(
                RequestMessage.MediaPart.IMAGE, "image/png", "two.png");
        second.setData(half);
        RequestMessage.MediaPart third = new RequestMessage.MediaPart(
                RequestMessage.MediaPart.IMAGE, "image/png", "three.png");
        third.setData(new byte[] {9});

        assertEquals("", message.addMediaPart(first));
        assertEquals("", message.addMediaPart(second));
        String note = message.addMediaPart(third);
        assertTrue(note.contains("budget"), note);
        assertEquals(2, message.getMediaParts().size());
        assertEquals(RequestMessage.MAX_REQUEST_BYTES, message.mediaBytes());
    }

    @Test
    void addMediaPartKeepsPartsWithoutDataOrReferenceOut() {
        RequestMessage message = new RequestMessage("user", "Look");
        RequestMessage.MediaPart empty = new RequestMessage.MediaPart(
                RequestMessage.MediaPart.IMAGE, "image/png", "empty.png");
        String note = message.addMediaPart(empty);
        assertTrue(note.contains("no inline data"), note);
        assertEquals(0, message.getMediaParts().size());
    }

    @Test
    void planMediaSkipsUnsupportedKindsAndChargesTheBudget() {
        ArrayList<RequestMessage.MediaPart> parts = new ArrayList<RequestMessage.MediaPart>();
        RequestMessage.MediaPart image = new RequestMessage.MediaPart(
                RequestMessage.MediaPart.IMAGE, "image/png", "a.png");
        image.setData(new byte[10]);
        RequestMessage.MediaPart video = new RequestMessage.MediaPart(
                RequestMessage.MediaPart.VIDEO, "video/mp4", "b.mp4");
        video.setData(new byte[10]);
        parts.add(image);
        parts.add(video);
        RequestMessage.MediaBudget budget = new RequestMessage.MediaBudget();
        ArrayList<String> notes = new ArrayList<String>();

        List<RequestMessage.MediaPart> accepted = RequestMessage.planMedia(parts,
                RequestMessage.MEDIA_IMAGE, "fixture", budget, notes);

        assertEquals(1, accepted.size());
        assertEquals(10, budget.used());
        assertEquals(1, notes.size());
        assertTrue(notes.get(0).contains("video"), notes.get(0));
        assertTrue(notes.get(0).contains("fixture"), notes.get(0));
    }

    @Test
    void planMediaStopsAtTheRequestBudget() {
        ArrayList<RequestMessage.MediaPart> parts = new ArrayList<RequestMessage.MediaPart>();
        RequestMessage.MediaPart first = new RequestMessage.MediaPart(
                RequestMessage.MediaPart.IMAGE, "image/png", "a.png");
        first.setData(new byte[10]);
        RequestMessage.MediaPart second = new RequestMessage.MediaPart(
                RequestMessage.MediaPart.IMAGE, "image/png", "b.png");
        second.setData(new byte[10]);
        parts.add(first);
        parts.add(second);
        RequestMessage.MediaBudget budget = new RequestMessage.MediaBudget(15);
        ArrayList<String> notes = new ArrayList<String>();

        List<RequestMessage.MediaPart> accepted = RequestMessage.planMedia(parts,
                RequestMessage.MEDIA_ALL, "fixture", budget, notes);

        assertEquals(1, accepted.size());
        assertEquals(10, budget.used());
        assertEquals(1, notes.size());
        assertTrue(notes.get(0).contains("budget"), notes.get(0));
    }

    @Test
    void withMediaNotesLeavesACleanFinishReasonAlone() {
        ArrayList<String> notes = new ArrayList<String>();
        assertEquals("stop", RequestMessage.withMediaNotes("stop", notes));
        notes.add("skipped video: no representation");
        String result = RequestMessage.withMediaNotes("stop", notes);
        assertTrue(result.startsWith("stop [media: "), result);
        assertTrue(result.contains("skipped video"), result);
    }

    @Test
    void audioFormatNormalizesCommonMimeTypes() {
        assertEquals("mp3", RequestMessage.audioFormat("audio/mpeg"));
        assertEquals("wav", RequestMessage.audioFormat("audio/x-wav"));
        assertEquals("ogg", RequestMessage.audioFormat("audio/ogg"));
        assertEquals("wav", RequestMessage.audioFormat(""));
    }
}
