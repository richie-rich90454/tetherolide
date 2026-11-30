package com.tetherolide.policy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Hash-chain verification, tamper detection and secret exclusion. */
public class AuditLogTest {

    @TempDir
    Path directory;

    @Test
    public void appendChainVerifiesAndDetectsTampering() throws Exception {
        AuditLog log = new AuditLog(this.directory);
        PermissionRequest request = sampleRequest();
        log.append(request, new PermissionDecision(PermissionOutcome.ALLOW, "allowed read"));
        log.append(request, new PermissionDecision(PermissionOutcome.ASK, "ask: write requires approval"));
        List<String> lines = log.readAll();
        assertEquals(2, lines.size());
        assertTrue(log.verify());

        lines.set(0, lines.get(0).replace("ALLOW", "DENY"));
        Files.write(this.directory.resolve(AuditLog.DEFAULT_FILE_NAME), lines, StandardCharsets.UTF_8);
        assertFalse(log.verify());
    }

    @Test
    public void reopeningTamperedLogIsRejected() throws Exception {
        AuditLog log = new AuditLog(this.directory);
        log.append(sampleRequest(), new PermissionDecision(PermissionOutcome.ALLOW, "allowed read"));
        List<String> lines = log.readAll();
        lines.set(0, lines.get(0).replace("ALLOW", "DENY"));
        Files.write(this.directory.resolve(AuditLog.DEFAULT_FILE_NAME), lines, StandardCharsets.UTF_8);
        assertThrows(java.io.IOException.class, new Reopen(this.directory));
    }

    @Test
    public void appendDoesNotWriteSecretsOrArguments() throws Exception {
        AuditLog log = new AuditLog(this.directory);
        PermissionRequest request = sampleRequest();
        request.setPath("config/private.txt");
        request.setCommand("export API_KEY=hunter2");
        request.setNetworkDestination("https://example.test?token=hunter2");
        log.append(request, new PermissionDecision(PermissionOutcome.DENY, "deny: credential access is denied"));
        String line = log.readAll().get(0);
        assertFalse(line.contains("hunter2"), line);
        assertFalse(line.contains("private.txt"), line);
        assertFalse(line.contains("example.test"), line);
        assertTrue(log.verify());
    }

    /** Named callback used because lambdas are prohibited by the project style. */
    private static final class Reopen implements org.junit.jupiter.api.function.Executable {

        private final Path directory;

        Reopen(Path value) {
            this.directory = value;
        }

        @Override
        public void execute() throws Exception {
            new AuditLog(this.directory);
        }
    }

    private PermissionRequest sampleRequest() {
        PermissionRequest request = new PermissionRequest();
        request.setWorkspace(this.directory.toString());
        request.setTool("read_file");
        request.setOperation("read");
        request.setPath("notes.txt");
        return request;
    }
}
