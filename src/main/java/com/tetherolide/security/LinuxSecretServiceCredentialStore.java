package com.tetherolide.security;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;

/** Linux Secret Service adapter using secret-tool without placing values in arguments. */
public final class LinuxSecretServiceCredentialStore implements NativeCredentialStore {

    // secret-tool reads a single line from stdin into an 8192-byte buffer.
    // Base64 expands input by 4/3, so 6000 raw bytes stay below that boundary.
    private static final int MAX_CREDENTIAL_BYTES = 6000;
    private static final int MAX_COMMAND_OUTPUT_BYTES = 2 * 1024 * 1024;
    private static final long COMMAND_TIMEOUT_SECONDS = 30;
    private static final String SERVICE = "com.tetherolide.credentials";
    private static final String INDEX_ACCOUNT = "__tetherolide_reference_index_v1__";
    private static final String REFERENCE_PREFIX = "ref:";

    private final CommandRunner commandRunner;

    public LinuxSecretServiceCredentialStore() {
        this(new ProcessCommandRunner());
    }

    LinuxSecretServiceCredentialStore(CommandRunner runner) {
        if (runner == null) {
            throw new IllegalArgumentException("Command runner is required");
        }
        this.commandRunner = runner;
    }

    public String platformName() {
        return "Linux Secret Service";
    }

    public synchronized void store(String reference, String secret) throws IOException {
        validateReference(reference);
        if (secret == null) {
            throw new IOException("Secret is missing");
        }
        byte[] secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (secretBytes.length > MAX_CREDENTIAL_BYTES) {
            Arrays.fill(secretBytes, (byte) 0);
            throw new IOException("Secret Service credential size limit exceeded");
        }
        String account = accountName(reference);
        boolean wasPresent = itemExists(account);
        if (!wasPresent) {
            addIndexReference(reference);
        }
        try {
            writeItem(account, secretBytes);
        } catch (IOException failure) {
            if (!wasPresent) {
                removeIndexReference(reference);
            }
            throw failure;
        } finally {
            Arrays.fill(secretBytes, (byte) 0);
        }
    }

    public synchronized String read(String reference) throws IOException {
        validateReference(reference);
        byte[] secretBytes = readItem(accountName(reference));
        try {
            return new String(secretBytes, StandardCharsets.UTF_8);
        } finally {
            Arrays.fill(secretBytes, (byte) 0);
        }
    }

    public synchronized void delete(String reference) throws IOException {
        validateReference(reference);
        String account = accountName(reference);
        if (!itemExists(account)) {
            return;
        }
        removeIndexReference(reference);
        try {
            clearItem(account);
        } catch (IOException failure) {
            addIndexReference(reference);
            throw failure;
        }
    }

    public synchronized List<String> list() throws IOException {
        byte[] indexBytes;
        try {
            indexBytes = readItem(INDEX_ACCOUNT);
        } catch (CredentialNotFoundException missing) {
            return new ArrayList<String>();
        }
        try {
            String encoded = new String(indexBytes, StandardCharsets.UTF_8);
            String[] lines = encoded.split("\\n");
            ArrayList<String> references = new ArrayList<String>(lines.length);
            for (int index = 0; index < lines.length; index++) {
                if (lines[index].length() > 0) {
                    String reference = decodeReference(lines[index]);
                    if (reference != null) {
                        references.add(reference);
                    }
                }
            }
            Collections.sort(references);
            return references;
        } finally {
            Arrays.fill(indexBytes, (byte) 0);
        }
    }

    private byte[] readItem(String account) throws IOException {
        if (!itemExists(account)) {
            throw new CredentialNotFoundException();
        }
        CommandResult result = run(new String[] {
            "secret-tool", "lookup", "service", SERVICE, "account", account
        }, null);
        if (result.exitCode != 0) {
            Arrays.fill(result.output, (byte) 0);
            if (!itemExists(account)) {
                throw new CredentialNotFoundException();
            }
            throw new IOException("Linux Secret Service could not read the credential");
        }
        byte[] encoded = removeOutputLineEnding(result.output);
        Arrays.fill(result.output, (byte) 0);
        try {
            byte[] secret = Base64.getDecoder().decode(encoded);
            if (secret.length > MAX_CREDENTIAL_BYTES) {
                Arrays.fill(secret, (byte) 0);
                throw new IOException("Linux Secret Service returned oversized credential data");
            }
            return secret;
        } catch (IllegalArgumentException malformed) {
            throw new IOException("Linux Secret Service returned invalid credential data");
        } finally {
            Arrays.fill(encoded, (byte) 0);
        }
    }

    private boolean itemExists(String account) throws IOException {
        CommandResult result = run(new String[] {
            "secret-tool", "search", "--all", "--unlock", "service", SERVICE,
            "account", account
        }, null, true);
        try {
            if (result.exitCode != 0) {
                throw new IOException("Linux Secret Service is unavailable");
            }
            return result.outputLength > 0;
        } finally {
            Arrays.fill(result.output, (byte) 0);
        }
    }

    private void writeItem(String account, byte[] secretBytes) throws IOException {
        byte[] encoded = Base64.getEncoder().encode(secretBytes);
        try {
            CommandResult result = run(new String[] {
                "secret-tool", "store", "--label=Tetherolide credential", "service", SERVICE,
                "account", account
            }, encoded);
            Arrays.fill(result.output, (byte) 0);
            if (result.exitCode != 0) {
                throw new IOException("Linux Secret Service could not store the credential");
            }
        } finally {
            Arrays.fill(encoded, (byte) 0);
        }
    }

    private void clearItem(String account) throws IOException {
        CommandResult result = run(new String[] {
            "secret-tool", "clear", "service", SERVICE, "account", account
        }, null);
        Arrays.fill(result.output, (byte) 0);
        if (result.exitCode != 0) {
            throw new IOException("Linux Secret Service could not delete the credential");
        }
    }

    private void addIndexReference(String reference) throws IOException {
        TreeSet<String> references = readIndex();
        references.add(reference);
        writeIndex(references);
    }

    private void removeIndexReference(String reference) throws IOException {
        TreeSet<String> references = readIndex();
        references.remove(reference);
        writeIndex(references);
    }

    private TreeSet<String> readIndex() throws IOException {
        TreeSet<String> references = new TreeSet<String>();
        byte[] indexBytes;
        try {
            indexBytes = readItem(INDEX_ACCOUNT);
        } catch (CredentialNotFoundException missing) {
            return references;
        }
        try {
            String encoded = new String(indexBytes, StandardCharsets.UTF_8);
            String[] lines = encoded.split("\\n");
            for (int index = 0; index < lines.length; index++) {
                String reference = decodeReference(lines[index]);
                if (reference != null) {
                    references.add(reference);
                }
            }
        } finally {
            Arrays.fill(indexBytes, (byte) 0);
        }
        return references;
    }

    private void writeIndex(TreeSet<String> references) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        for (String reference : references) {
            byte[] referenceBytes = reference.getBytes(StandardCharsets.UTF_8);
            try {
                byte[] encoded = Base64.getEncoder().encode(referenceBytes);
                output.write(encoded, 0, encoded.length);
                output.write('\n');
                Arrays.fill(encoded, (byte) 0);
            } finally {
                Arrays.fill(referenceBytes, (byte) 0);
            }
        }
        byte[] indexBytes = output.toByteArray();
        try {
            writeItem(INDEX_ACCOUNT, indexBytes);
        } finally {
            Arrays.fill(indexBytes, (byte) 0);
            output.reset();
        }
    }

    private String accountName(String reference) {
        byte[] referenceBytes = reference.getBytes(StandardCharsets.UTF_8);
        try {
            return REFERENCE_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(
                    referenceBytes);
        } finally {
            Arrays.fill(referenceBytes, (byte) 0);
        }
    }

    private String decodeReference(String encoded) {
        try {
            byte[] bytes = Base64.getDecoder().decode(encoded);
            try {
                return new String(bytes, StandardCharsets.UTF_8);
            } finally {
                Arrays.fill(bytes, (byte) 0);
            }
        } catch (IllegalArgumentException malformed) {
            return null; // why: malformed stored bytes have no value
        }
    }

    private byte[] removeOutputLineEnding(byte[] output) {
        int length = output.length;
        if (length > 0 && output[length - 1] == '\n') {
            length--;
            if (length > 0 && output[length - 1] == '\r') {
                length--;
            }
        }
        return Arrays.copyOf(output, length);
    }

    private CommandResult run(String[] arguments, byte[] input) throws IOException {
        return run(arguments, input, false);
    }

    private CommandResult run(String[] arguments, byte[] input, boolean discardOutput)
            throws IOException {
        CommandResult result = commandRunner.run(arguments, input, discardOutput);
        if (result == null || result.output == null) {
            throw new IOException("Linux Secret Service returned no command result");
        }
        if (result.output.length > MAX_COMMAND_OUTPUT_BYTES) {
            Arrays.fill(result.output, (byte) 0);
            throw new IOException("Linux Secret Service command output exceeded its limit");
        }
        return result;
    }

    private void validateReference(String reference) throws IOException {
        if (reference == null || reference.length() == 0 || reference.length() > 4096) {
            throw new IOException("Credential reference is missing or too long");
        }
    }

    interface CommandRunner {
        CommandResult run(String[] arguments, byte[] input, boolean discardOutput)
                throws IOException;
    }

    static final class CommandResult {
        private final int exitCode;
        private final byte[] output;
        private final int outputLength;

        CommandResult(int code, byte[] value, int length) {
            this.exitCode = code;
            this.output = value;
            this.outputLength = length;
        }
    }

    private static final class ProcessCommandRunner implements CommandRunner {
        public CommandResult run(String[] arguments, byte[] input, boolean discardOutput)
                throws IOException {
            Process process;
            ProcessBuilder builder = new ProcessBuilder(arguments);
            builder.redirectError(ProcessBuilder.Redirect.DISCARD);
            try {
                process = builder.start();
            } catch (IOException unavailable) {
                throw new IOException("Linux Secret Service command is unavailable");
            }
            OutputCollector collector = new OutputCollector(process.getInputStream(), discardOutput);
            collector.setDaemon(true);
            collector.start();
            try {
                OutputStream processInput = process.getOutputStream();
                try {
                    if (input != null) {
                        processInput.write(input);
                        processInput.flush();
                    }
                } finally {
                    processInput.close();
                }
                if (!process.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                    closeQuietly(process.getInputStream());
                    throw new IOException("Linux Secret Service operation timed out");
                }
                collector.join(2000);
                if (collector.isAlive()) {
                    closeQuietly(process.getInputStream());
                    collector.join(1000);
                }
                if (collector.isAlive() || collector.overflowed()) {
                    throw new IOException("Linux Secret Service command output was incomplete");
                }
                return new CommandResult(process.exitValue(), collector.copyOutput(),
                        collector.outputLength());
            } catch (InterruptedException interrupted) {
                process.destroyForcibly();
                Thread.currentThread().interrupt();
                throw new IOException("Linux Secret Service operation was interrupted");
            } finally {
                if (process.isAlive()) {
                    process.destroyForcibly();
                }
                closeQuietly(process.getOutputStream());
                closeQuietly(process.getInputStream());
                collector.clearOutput();
            }
        }

        private void closeQuietly(java.io.Closeable stream) {
            if (stream != null) {
                try {
                    stream.close();
                } catch (IOException ignored) {
                    // Preserve the operation result; the command has already stopped.
                }
            }
        }
    }

    private static final class OutputCollector extends Thread {
        private final InputStream input;
        private final byte[] output = new byte[MAX_COMMAND_OUTPUT_BYTES];
        private final boolean discardContent;
        private int length;
        private boolean overflow;

        OutputCollector(InputStream stream, boolean discardValue) {
            this.input = stream;
            this.discardContent = discardValue;
        }

        public void run() {
            byte[] chunk = new byte[8192];
            try {
                int count;
                while ((count = input.read(chunk)) >= 0) {
                    int available = output.length - length;
                    if (count > available) {
                        overflow = true;
                        length = output.length;
                    } else {
                        if (!discardContent && count > 0) {
                            System.arraycopy(chunk, 0, output, length, count);
                        }
                        length += count;
                    }
                }
            } catch (IOException ignored) {
                // The caller detects an incomplete reader by checking its thread state.
            } finally {
                Arrays.fill(chunk, (byte) 0);
            }
        }

        boolean overflowed() {
            return overflow;
        }

        byte[] copyOutput() {
            if (discardContent) {
                return new byte[0];
            }
            return Arrays.copyOf(output, length);
        }

        int outputLength() {
            return length;
        }

        void clearOutput() {
            Arrays.fill(output, (byte) 0);
            length = 0;
        }
    }
}
