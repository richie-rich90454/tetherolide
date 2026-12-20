package com.tetherolide.tool;

import com.tetherolide.policy.PathGuard;
import com.tetherolide.policy.SecurePathAccess;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Shared workspace containment for native tools. */
public abstract class ToolBase implements Tool {

    protected final Path workspace;

    public ToolBase(Path workspaceValue) {
        if (workspaceValue == null) {
            throw new IllegalArgumentException("workspace is required");
        }
        this.workspace = workspaceValue.toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.workspace);
        } catch (IOException error) {
            throw new IllegalStateException("cannot create workspace", error);
        }
    }

    protected Path resolve(String candidate) {
        return PathGuard.resolveWithin(this.workspace, candidate);
    }

    /** Opens contained access that closes the check-to-open window where the provider allows it. */
    protected SecurePathAccess openAccess() throws IOException {
        return SecurePathAccess.open(this.workspace);
    }

    protected String relative(Path target) {
        try {
            // why: resolved targets are real paths, so the base must be real too
            // (macOS /var vs /private/var, Windows short names).
            Path base = this.workspace.toRealPath();
            Path real = target.toRealPath();
            return base.relativize(real).toString().replace('\\', '/');
        } catch (java.io.IOException error) {
            try {
                return this.workspace.relativize(target).toString().replace('\\', '/');
            } catch (IllegalArgumentException mismatch) {
                return target.toString().replace('\\', '/');
            }
        } catch (IllegalArgumentException error) {
            return target.toString().replace('\\', '/');
        }
    }

    protected ToolResult badArguments(String message) {
        return ToolResult.failure("invalid arguments: " + message);
    }
}
