package com.tetherolide.policy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Verifies the sidecar keeps the chain across reopens and falls back safely. */
public class AuditLogStateTest {

    @TempDir
    Path directory;

    @Test
    public void sidecarCarriesTheChainAcrossReopen() throws Exception {
        AuditLog log = new AuditLog(this.directory);
        log.append(sampleRequest(), new PermissionDecision(PermissionOutcome.ALLOW, "allowed read"));
        log.append(sampleRequest(), new PermissionDecision(PermissionOutcome.ASK, "ask: write"));
        Path state = this.directory.resolve(AuditLog.DEFAULT_FILE_NAME + ".state");
        assertTrue(Files.exists(state));

        AuditLog reopened = new AuditLog(this.directory);
        assertTrue(reopened.verify());
        reopened.append(sampleRequest(), new PermissionDecision(PermissionOutcome.DENY, "deny: nope"));
        List<String> lines = reopened.readAll();
        assertEquals(3, lines.size());
        assertTrue(lines.get(2).contains("\"seq\":\"3\""), lines.get(2));
        assertTrue(reopened.verify());
    }

    @Test
    public void missingOrCorruptStateFallsBackToFullVerification() throws Exception {
        AuditLog log = new AuditLog(this.directory);
        log.append(sampleRequest(), new PermissionDecision(PermissionOutcome.ALLOW, "allowed read"));
        Path state = this.directory.resolve(AuditLog.DEFAULT_FILE_NAME + ".state");
        Files.delete(state);
        assertTrue(new AuditLog(this.directory).verify());

        Files.write(state, "not a state file".getBytes(StandardCharsets.UTF_8));
        assertTrue(new AuditLog(this.directory).verify());
    }

    @Test
    public void truncatedLogResynchronizesFromTheFile() throws Exception {
        AuditLog log = new AuditLog(this.directory);
        log.append(sampleRequest(), new PermissionDecision(PermissionOutcome.ALLOW, "allowed read"));
        log.append(sampleRequest(), new PermissionDecision(PermissionOutcome.ALLOW, "allowed again"));
        List<String> lines = log.readAll();
        Files.write(this.directory.resolve(AuditLog.DEFAULT_FILE_NAME),
                lines.subList(0, 1), StandardCharsets.UTF_8);

        AuditLog reopened = new AuditLog(this.directory);
        assertEquals(1, reopened.readAll().size());
        assertTrue(reopened.verify());
    }

    @Test
    public void tamperedTailIsRejectedOnReopen() throws Exception {
        AuditLog log = new AuditLog(this.directory);
        log.append(sampleRequest(), new PermissionDecision(PermissionOutcome.ALLOW, "allowed read"));
        List<String> lines = log.readAll();
        lines.set(0, lines.get(0).replace("ALLOW", "DENY"));
        Files.write(this.directory.resolve(AuditLog.DEFAULT_FILE_NAME), lines, StandardCharsets.UTF_8);

        assertThrows(IOException.class, new Reopen(this.directory));
    }

    private static final class Reopen implements org.junit.jupiter.api.function.Executable {

        private final Path directory;

        Reopen(Path value) {
            this.directory = value;
        }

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
