package com.tetherolide.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class LinuxSecretServiceCredentialStoreTest {

    @Test
    void storesAndReadsSecretsThroughStandardInputAndListsReferences() throws IOException {
        FakeSecretTool fake = new FakeSecretTool();
        LinuxSecretServiceCredentialStore store = new LinuxSecretServiceCredentialStore(fake);
        String secret = "token-秘密\nwith a second line";

        store.store("provider:one", secret);

        assertEquals(secret, store.read("provider:one"));
        assertEquals(Arrays.asList("provider:one"), store.list());
        assertTrue(fake.sawSearchWithDiscardedOutput);
        assertFalse(fake.argumentsContain(secret));
        assertEquals(Base64.getEncoder().encodeToString(secret.getBytes(StandardCharsets.UTF_8)),
                new String(fake.lastStoredValue, StandardCharsets.US_ASCII));

        store.delete("provider:one");
        assertEquals(0, store.list().size());
        assertThrows(CredentialNotFoundException.class, new MissingRead(store));
    }

    @Test
    void lookupFailureForAnExistingItemIsNotReportedAsMissing() throws IOException {
        FakeSecretTool fake = new FakeSecretTool();
        LinuxSecretServiceCredentialStore store = new LinuxSecretServiceCredentialStore(fake);
        store.store("provider:two", "secret-value");
        fake.failLookups = true;

        assertThrows(IOException.class, new ExistingRead(store));
    }

    @Test
    void rejectsCredentialsThatWouldExceedSecretToolInputBuffer() {
        FakeSecretTool fake = new FakeSecretTool();
        LinuxSecretServiceCredentialStore store = new LinuxSecretServiceCredentialStore(fake);

        assertThrows(IOException.class, new OversizedStore(store));
        assertEquals(0, fake.arguments.size());
    }

    private static final class OversizedStore
            implements org.junit.jupiter.api.function.Executable {
        private final LinuxSecretServiceCredentialStore store;

        OversizedStore(LinuxSecretServiceCredentialStore value) {
            this.store = value;
        }

        public void execute() throws Throwable {
            store.store("provider:large", "x".repeat(6001));
        }
    }

    private static final class MissingRead implements org.junit.jupiter.api.function.Executable {
        private final LinuxSecretServiceCredentialStore store;

        MissingRead(LinuxSecretServiceCredentialStore value) {
            this.store = value;
        }

        public void execute() throws Throwable {
            store.read("provider:one");
        }
    }

    private static final class ExistingRead implements org.junit.jupiter.api.function.Executable {
        private final LinuxSecretServiceCredentialStore store;

        ExistingRead(LinuxSecretServiceCredentialStore value) {
            this.store = value;
        }

        public void execute() throws Throwable {
            store.read("provider:two");
        }
    }

    private static final class FakeSecretTool
            implements LinuxSecretServiceCredentialStore.CommandRunner {
        private final Map<String, byte[]> credentials = new HashMap<String, byte[]>();
        private final List<String[]> arguments = new ArrayList<String[]>();
        private byte[] lastStoredValue;
        private boolean sawSearchWithDiscardedOutput;
        private boolean failLookups;

        public LinuxSecretServiceCredentialStore.CommandResult run(String[] command,
                byte[] input, boolean discardOutput) {
            arguments.add(Arrays.copyOf(command, command.length));
            String operation = command[1];
            String account = accountValue(command);
            byte[] value = credentials.get(account);
            if ("search".equals(operation)) {
                sawSearchWithDiscardedOutput |= discardOutput;
                if (value == null) {
                    return new LinuxSecretServiceCredentialStore.CommandResult(0,
                            new byte[0], 0);
                }
                return new LinuxSecretServiceCredentialStore.CommandResult(0,
                        new byte[0], value.length + 1);
            }
            if ("store".equals(operation)) {
                byte[] copied = Arrays.copyOf(input, input.length);
                credentials.put(account, copied);
                lastStoredValue = Arrays.copyOf(input, input.length);
                return new LinuxSecretServiceCredentialStore.CommandResult(0,
                        new byte[0], 0);
            }
            if ("lookup".equals(operation)) {
                if (failLookups || value == null) {
                    return new LinuxSecretServiceCredentialStore.CommandResult(1,
                            new byte[0], 0);
                }
                byte[] output = Arrays.copyOf(value, value.length + 1);
                output[output.length - 1] = '\n';
                return new LinuxSecretServiceCredentialStore.CommandResult(0,
                        output, output.length);
            }
            if ("clear".equals(operation)) {
                credentials.remove(account);
                return new LinuxSecretServiceCredentialStore.CommandResult(0,
                        new byte[0], 0);
            }
            return new LinuxSecretServiceCredentialStore.CommandResult(2,
                    new byte[0], 0);
        }

        private String accountValue(String[] command) {
            for (int index = 0; index < command.length - 1; index++) {
                if ("account".equals(command[index])) {
                    return command[index + 1];
                }
            }
            return "";
        }

        private boolean argumentsContain(String value) {
            for (int commandIndex = 0; commandIndex < arguments.size(); commandIndex++) {
                for (int argumentIndex = 0;
                        argumentIndex < arguments.get(commandIndex).length; argumentIndex++) {
                    if (value.equals(arguments.get(commandIndex)[argumentIndex])) {
                        return true;
                    }
                }
            }
            return false;
        }
    }
}
