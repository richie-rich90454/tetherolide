package com.tetherolide.ui.chat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards that the chat send path uses the envelope-aware ContextRequest build. */
public class ChatViewContextWiringTest {

    private static final Path SOURCE =
        Paths.get("src/main/java/com/tetherolide/ui/chat/ChatView.java");

    @Test
    public void chatBuildsThroughContextRequestAndRecordsKeyChanges() throws Exception {
        String source = new String(Files.readAllBytes(SOURCE), StandardCharsets.UTF_8);

        Assertions.assertTrue(source.contains("new ContextRequest()"));
        Assertions.assertTrue(source.contains("builder.build(contextRequest)"));
        Assertions.assertTrue(source.contains("recordKeyPlan"));
        Assertions.assertFalse(source.contains("setUntrustedEnvelope(false)"));
        Assertions.assertFalse(source.contains(
            "builder.build(systemInstruction, \"\", toolsJson,"));
    }
}
