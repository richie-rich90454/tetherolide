package com.tetherolide.harness;

import com.tetherolide.policy.DefaultPermissionEngine;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** The harness gate must enforce policy and fail closed. */
public class HarnessPermissionGateTest {

    @Test
    public void engineGateAllowsReadAndRefusesUnapprovedExecute() {
        EngineHarnessPermissionGate gate =
            new EngineHarnessPermissionGate(new DefaultPermissionEngine());
        HarnessPermissionRequest read = request("read", "read file", "");
        Assertions.assertTrue(gate.check(read).isAllowed());

        HarnessPermissionRequest execute = request("execute", "shell", "echo hi");
        HarnessPermissionDecision decision = gate.check(execute);
        Assertions.assertTrue(decision.isAsk());
        Assertions.assertEquals("ASK", decision.getPolicyOutcome());

        execute.setApproved(true);
        Assertions.assertTrue(gate.check(execute).isAllowed());
    }

    @Test
    public void engineGateDeniesCredentialAccessAndFailsClosedWithoutEngine() {
        EngineHarnessPermissionGate gate =
            new EngineHarnessPermissionGate(new DefaultPermissionEngine());
        HarnessPermissionRequest secret = request("read", "read file", "");
        secret.setPath(".ssh/id_rsa");
        Assertions.assertTrue(gate.check(secret).isDenied());

        EngineHarnessPermissionGate noEngine = new EngineHarnessPermissionGate(null);
        Assertions.assertTrue(noEngine.check(request("read", "read file", "")).isDenied());
    }

    @Test
    public void eventRequestCarriesHarnessOperationCommandAndWorkspace() {
        HarnessEvent event = new HarnessEvent(HarnessEvent.KIND_TOOL, "session/update",
            "{\"command\":\"rm -rf build\",\"path\":\"src/Main.java\"}", "req-1", "shell", "");
        HarnessPermissionRequest request = HarnessPermissionRequest.fromEvent(
            "acp", "s-1", "C:/ws", event, false);
        Assertions.assertEquals("acp", request.getHarnessId());
        Assertions.assertEquals("s-1", request.getSessionId());
        Assertions.assertEquals("C:/ws", request.getWorkspace());
        Assertions.assertEquals("shell", request.getTool());
        Assertions.assertEquals("execute", request.getOperation());
        Assertions.assertEquals("rm -rf build", request.getCommand());
        Assertions.assertEquals("src/Main.java", request.getPath());
        Assertions.assertFalse(request.isApproved());
    }

    private static HarnessPermissionRequest request(String operation, String tool,
            String command) {
        HarnessPermissionRequest request = new HarnessPermissionRequest();
        request.setHarnessId("test");
        request.setWorkspace("C:/workspace");
        request.setOperation(operation);
        request.setTool(tool);
        request.setCommand(command);
        return request;
    }
}
