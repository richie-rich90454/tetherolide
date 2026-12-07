package com.tetherolide.ui.chat;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards system-instruction validation and image preview helpers. */
public class ChatViewInstructionTest {

    @Test
    public void ordinaryInstructionIsAccepted() {
        Assertions.assertNull(ChatView.systemInstructionProblem(
            "Answer in short paragraphs and cite file paths."));
        Assertions.assertNull(ChatView.systemInstructionProblem(null));
        Assertions.assertNull(ChatView.systemInstructionProblem(""));
    }

    @Test
    public void overlongInstructionIsRejected() {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < 4001; index++) {
            builder.append('a');
        }
        Assertions.assertNotNull(ChatView.systemInstructionProblem(builder.toString()));
    }

    @Test
    public void obviousSecretsAreRejected() {
        Assertions.assertNotNull(ChatView.systemInstructionProblem("use sk-abc123"));
        Assertions.assertNotNull(ChatView.systemInstructionProblem("api_key=xyz"));
        Assertions.assertNotNull(ChatView.systemInstructionProblem("Authorization: bearer token"));
        Assertions.assertNotNull(ChatView.systemInstructionProblem("password=hunter2"));
    }

    @Test
    public void ordinaryWordsContainingSecretFragmentsStillPass() {
        Assertions.assertNull(ChatView.systemInstructionProblem(
            "Prefer task-oriented answers and desk-side notes."));
    }

    @Test
    public void imageMediaTypeDetection() {
        Assertions.assertTrue(ChatView.isImageMediaType("image/png"));
        Assertions.assertTrue(ChatView.isImageMediaType("IMAGE/JPEG"));
        Assertions.assertFalse(ChatView.isImageMediaType("text/plain"));
        Assertions.assertFalse(ChatView.isImageMediaType(null));
    }

    @Test
    public void byteFormattingIsHumanReadable() {
        Assertions.assertEquals("512 B", ChatView.formatBytes(512L));
        Assertions.assertEquals("2 KB", ChatView.formatBytes(2048L));
        Assertions.assertEquals("1.0 MB", ChatView.formatBytes(1024L * 1024L));
    }
}
