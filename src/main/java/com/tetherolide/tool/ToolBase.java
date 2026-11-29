package com.tetherolide.tool;

import com.tetherolide.policy.PathGuard;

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

    protected String relative(Path target) {
        try {
            return this.workspace.relativize(target).toString().replace('\\', '/');
        } catch (IllegalArgumentException error) {
            return target.toString().replace('\\', '/');
        }
    }

    protected ToolResult badArguments(String message) {
        return ToolResult.failure("invalid arguments: " + message);
    }
}
