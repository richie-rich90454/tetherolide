package com.tetherolide.ui.chat;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Test;

/** Guards that chat field captions and icon-only controls have accessible names. */
public class ChatViewLabelTest {

    @Test
    public void instructionCaptionIsTiedToItsField() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/chat/ChatPanels.java");
        assertTrue(source.contains("instructionLabel.setLabelFor(systemInstructionField);"));
    }

    @Test
    public void attachButtonHasAccessibleText() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/chat/ChatPanels.java");
        assertTrue(source.contains("FocusSupport.install(attach, \"Attach a file\");"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
