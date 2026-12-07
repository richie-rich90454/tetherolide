package com.tetherolide.conversation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tetherolide.policy.PermissionRequest;
import com.tetherolide.provider.ToolCall;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Verifies permission fields are read from one parsed arguments map. */
public class ChatToolRunnerArgumentsTest {

    @TempDir
    Path workspace;

    @Test
    public void everyPermissionFieldComesFromTheSameArguments() {
        ChatToolRunner runner = new ChatToolRunner();
        ToolCall call = new ToolCall("call-1", "exec",
                "{\"executable\":\"cmd\",\"arg0\":\"a\",\"arg1\":\"b\","
                + "\"path\":\"notes.txt\",\"url\":\"https://example.test\"}");

        PermissionRequest request = runner.permission(call, this.workspace.toString());

        assertEquals("cmd a b", request.getCommand());
        assertEquals("notes.txt", request.getPath());
        assertEquals("https://example.test", request.getNetworkDestination());
        assertFalse(request.isOutsideWorkspace());
    }

    @Test
    public void moveFileJoinsBothPathsAndFlagsEscapes() {
        ChatToolRunner runner = new ChatToolRunner();
        ToolCall call = new ToolCall("call-2", "move_file",
                "{\"from\":\"inside.txt\",\"to\":\"../outside.txt\"}");

        PermissionRequest request = runner.permission(call, this.workspace.toString());

        assertEquals("inside.txt -> ../outside.txt", request.getPath());
        assertTrue(request.isOutsideWorkspace());
    }

    @Test
    public void gitPathsAreIncludedAndChecked() {
        ChatToolRunner runner = new ChatToolRunner();
        ToolCall call = new ToolCall("call-3", "git",
                "{\"path\":\"a.txt\",\"paths\":\"b.txt,c.txt\"}");

        PermissionRequest request = runner.permission(call, this.workspace.toString());

        assertEquals("a.txt, b.txt,c.txt", request.getPath());
        assertFalse(request.isOutsideWorkspace());
    }

    @Test
    public void networkDestinationFallsBackToDestination() {
        ChatToolRunner runner = new ChatToolRunner();
        ToolCall call = new ToolCall("call-4", "network",
                "{\"destination\":\"api.example.test\"}");

        assertEquals("api.example.test",
                runner.permission(call, this.workspace.toString()).getNetworkDestination());
    }

    @Test
    public void malformedArgumentsKeepEmptyFieldsWithoutFailing() {
        ChatToolRunner runner = new ChatToolRunner();
        ToolCall call = new ToolCall("call-5", "exec", "not json");

        PermissionRequest request = runner.permission(call, this.workspace.toString());

        assertEquals("", request.getPath());
        assertEquals("", request.getCommand());
        assertEquals("", request.getNetworkDestination());
        assertFalse(request.isOutsideWorkspace());
    }
}
