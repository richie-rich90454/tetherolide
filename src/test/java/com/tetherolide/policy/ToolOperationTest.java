package com.tetherolide.policy;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Prevents mutating Git operations from inheriting the read-only permission rule. */
public final class ToolOperationTest {

    @Test
    public void gitActionsMapToTheirActualPermissionOperations() {
        Assertions.assertEquals("git_status", ToolOperation.forCall("git",
            "{\"action\":\"status\"}"));
        Assertions.assertEquals("git_diff", ToolOperation.forCall("git",
            "{\"action\":\"conflicts\"}"));
        Assertions.assertEquals("git_diff", ToolOperation.forCall("git",
            "{\"action\":\"conflicts\"}"));
        Assertions.assertEquals("git_add", ToolOperation.forCall("git",
            "{\"action\":\"add\",\"path\":\"src\"}"));
        Assertions.assertEquals("git_commit", ToolOperation.forCall("git",
            "{\"action\":\"commit\",\"message\":\"update\"}"));
        Assertions.assertEquals("write", ToolOperation.forCall("git",
            "{\"action\":\"unknown\"}"));
    }

    @Test
    public void gitMutationRequiresApprovalButStatusIsReadOnly() {
        DefaultPermissionEngine permissions = new DefaultPermissionEngine();
        PermissionRequest status = request("git_status");
        PermissionRequest add = request("git_add");
        Assertions.assertEquals(PermissionOutcome.ALLOW,
            permissions.evaluate(status).getOutcome());
        Assertions.assertEquals(PermissionOutcome.ASK,
            permissions.evaluate(add).getOutcome());
    }

    private PermissionRequest request(String operation) {
        PermissionRequest request = new PermissionRequest();
        request.setWorkspace("C:/workspace");
        request.setTool("git");
        request.setOperation(operation);
        return request;
    }
}
