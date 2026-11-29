package com.tetherolide.plugin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Loads, verifies and starts trusted plugins without ever running untrusted ones. */
public final class PluginRegistry {

    private static final long MAX_MANIFEST_BYTES = 1024L * 1024L;
    private static final long HANDSHAKE_MILLIS = 5000L;

    private final Path directory;
    private final Map<String, PluginDescriptor> descriptors;
    private final Map<String, PluginProcess> running;

    public PluginRegistry(Path directoryValue) {
        if (directoryValue == null) {
            throw new IllegalArgumentException("Plugin directory is required");
        }
        this.directory = directoryValue;
        this.descriptors = new TreeMap<String, PluginDescriptor>();
        this.running = new HashMap<String, PluginProcess>();
    }

    public Path getDirectory() {
        return directory;
    }

    /** Reads every *.json manifest once; only trusted, intact plugins become runnable. */
    public void loadDirectory() throws IOException {
        stopAll();
        descriptors.clear();
        if (!Files.isDirectory(directory)) {
            throw new IOException("Plugin directory does not exist: " + directory);
        }
        DirectoryStream<Path> files = Files.newDirectoryStream(directory, "*.json");
        try {
            for (Path file : files) {
                loadOne(file);
            }
        } finally {
            files.close();
        }
    }

    public List<PluginDescriptor> getDescriptors() {
        return new ArrayList<PluginDescriptor>(descriptors.values());
    }

    public PluginDescriptor getDescriptor(String id) {
        if (id == null) {
            return null;
        }
        return descriptors.get(id);
    }

    public boolean isRegistered(String id) {
        PluginDescriptor descriptor = getDescriptor(id);
        return descriptor != null && descriptor.isRegistered();
    }

    public PluginProcess getProcess(String id) {
        if (id == null) {
            return null;
        }
        return running.get(id);
    }

    /** Starts a registered plugin after re-checking its integrity and protocol handshake. */
    public PluginProcess start(String id) throws IOException {
        PluginDescriptor descriptor = getDescriptor(id);
        if (descriptor == null) {
            throw new IOException("Unknown plugin: " + id);
        }
        if (descriptor.getStatus() == PluginDescriptor.Status.UNTRUSTED) {
            throw new IOException("Plugin '" + id + "' is untrusted; it was not started");
        }
        if (descriptor.getStatus() == PluginDescriptor.Status.INTEGRITY_FAILED) {
            throw new IOException("Plugin '" + id + "' failed integrity verification; it was not started");
        }
        PluginProcess existing = running.get(id);
        if (existing != null && existing.isRunning()) {
            return existing;
        }
        PluginManifest manifest = descriptor.getManifest();
        Path entrypoint = resolveEntrypoint(manifest);
        if (!PluginIntegrity.matches(entrypoint, manifest.getIntegrity())) {
            throw new IOException("Plugin '" + id + "' entrypoint hash no longer matches its manifest");
        }
        PluginProcess process = new PluginProcess(manifest.getExecutable(),
            manifest.getArguments(), directory);
        try {
            process.start();
            String handshake = "{\"protocolVersion\":"
                + PluginJson.quote(manifest.getProtocolVersion()) + ",\"pluginId\":"
                + PluginJson.quote(manifest.getId()) + "}";
            String result = process.request("initialize", handshake, HANDSHAKE_MILLIS);
            String reported = PluginJson.field(result, "protocolVersion");
            if (reported.length() > 0 && !manifest.getProtocolVersion().equals(reported)) {
                throw new IOException("Plugin '" + id + "' reported protocol version '"
                    + reported + "' instead of '" + manifest.getProtocolVersion() + "'");
            }
        } catch (IOException error) {
            process.close();
            throw error;
        }
        running.put(id, process);
        return process;
    }

    public boolean stop(String id) {
        PluginProcess process = running.remove(id);
        if (process == null) {
            return false;
        }
        process.close();
        return true;
    }

    public void stopAll() {
        ArrayList<String> ids = new ArrayList<String>(running.keySet());
        for (int index = 0; index < ids.size(); index++) {
            stop(ids.get(index));
        }
    }

    private void loadOne(Path file) throws IOException {
        long size = Files.size(file);
        if (size > MAX_MANIFEST_BYTES) {
            throw new IOException("Plugin manifest exceeds the size limit: " + file);
        }
        String json = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        PluginManifest manifest = PluginManifest.parse(json);
        if (descriptors.containsKey(manifest.getId())) {
            throw new IOException("Duplicate plugin id: " + manifest.getId());
        }
        if (!manifest.isTrusted()) {
            descriptors.put(manifest.getId(), new PluginDescriptor(manifest,
                PluginDescriptor.Status.UNTRUSTED, "Plugin is not trusted"));
            return;
        }
        try {
            Path entrypoint = resolveEntrypoint(manifest);
            if (!PluginIntegrity.matches(entrypoint, manifest.getIntegrity())) {
                descriptors.put(manifest.getId(), new PluginDescriptor(manifest,
                    PluginDescriptor.Status.INTEGRITY_FAILED,
                    "Entrypoint SHA-256 does not match the manifest"));
                return;
            }
        } catch (IOException error) {
            descriptors.put(manifest.getId(), new PluginDescriptor(manifest,
                PluginDescriptor.Status.INTEGRITY_FAILED, error.getMessage()));
            return;
        }
        descriptors.put(manifest.getId(), new PluginDescriptor(manifest,
            PluginDescriptor.Status.REGISTERED, ""));
    }

    private Path resolveEntrypoint(PluginManifest manifest) throws IOException {
        Path declared = Paths.get(manifest.getEntrypoint());
        Path base = directory.toAbsolutePath().normalize();
        Path resolved = (declared.isAbsolute() ? declared : base.resolve(declared)).normalize();
        if (!resolved.toAbsolutePath().normalize().startsWith(base)) {
            throw new IOException("Plugin entrypoint escapes its directory: "
                + manifest.getEntrypoint());
        }
        if (!Files.isRegularFile(resolved)) {
            throw new IOException("Plugin entrypoint is not a regular file: "
                + manifest.getEntrypoint());
        }
        return resolved;
    }
}
