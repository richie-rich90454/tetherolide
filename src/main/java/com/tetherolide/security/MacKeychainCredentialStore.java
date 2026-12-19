package com.tetherolide.security;

import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;

/** macOS Keychain adapter using the system Security framework. */
public final class MacKeychainCredentialStore implements NativeCredentialStore {

    private static final int SUCCESS = 0;
    private static final int DUPLICATE_ITEM = -25299;
    private static final int ITEM_NOT_FOUND = -25300;
    private static final int MAX_CREDENTIAL_BYTES = 1024 * 1024;
    private static final String SERVICE = "com.tetherolide.credentials";
    private static final String INDEX_ACCOUNT = "__tetherolide_reference_index_v1__";
    private static final String REFERENCE_PREFIX = "ref:";

    private final SecurityApi security;
    private final CoreFoundationApi coreFoundation;

    public MacKeychainCredentialStore() {
        this.security = Native.load("Security", SecurityApi.class);
        this.coreFoundation = Native.load("CoreFoundation", CoreFoundationApi.class);
    }

    public String platformName() {
        return "macOS Keychain";
    }

    public synchronized void store(String reference, String secret) throws IOException {
        validateReference(reference);
        if (secret == null) {
            throw new IOException("Secret is missing");
        }
        byte[] secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (secretBytes.length > MAX_CREDENTIAL_BYTES) {
            Arrays.fill(secretBytes, (byte) 0);
            throw new IOException("Keychain credential size limit exceeded");
        }
        String account = accountName(reference);
        boolean wasPresent = contains(account);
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
        boolean wasPresent = contains(account);
        if (!wasPresent) {
            return;
        }
        removeIndexReference(reference);
        try {
            deleteItem(account);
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

    private boolean contains(String account) throws IOException {
        byte[] serviceBytes = SERVICE.getBytes(StandardCharsets.UTF_8);
        byte[] accountBytes = account.getBytes(StandardCharsets.UTF_8);
        Memory serviceMemory = memory(serviceBytes);
        Memory accountMemory = memory(accountBytes);
        PointerByReference item = new PointerByReference();
        try {
            int status = security.SecKeychainFindGenericPassword(null, serviceBytes.length,
                    serviceMemory, accountBytes.length, accountMemory, null, null, item);
            if (status == ITEM_NOT_FOUND) {
                return false;
            }
            if (status != SUCCESS) {
                throw new IOException("macOS Keychain could not inspect a credential");
            }
            return true;
        } finally {
            release(item.getValue());
            serviceMemory.close();
            accountMemory.close();
            Arrays.fill(serviceBytes, (byte) 0);
            Arrays.fill(accountBytes, (byte) 0);
        }
    }

    private byte[] readItem(String account) throws IOException {
        byte[] serviceBytes = SERVICE.getBytes(StandardCharsets.UTF_8);
        byte[] accountBytes = account.getBytes(StandardCharsets.UTF_8);
        Memory serviceMemory = memory(serviceBytes);
        Memory accountMemory = memory(accountBytes);
        IntByReference secretLength = new IntByReference();
        PointerByReference secretPointer = new PointerByReference();
        PointerByReference item = new PointerByReference();
        try {
            int status = security.SecKeychainFindGenericPassword(null, serviceBytes.length,
                    serviceMemory, accountBytes.length, accountMemory, secretLength,
                    secretPointer, item);
            if (status == ITEM_NOT_FOUND) {
                throw new CredentialNotFoundException();
            }
            if (status != SUCCESS) {
                throw new IOException("macOS Keychain could not read the credential");
            }
            int length = secretLength.getValue();
            if (length < 0 || length > MAX_CREDENTIAL_BYTES || secretPointer.getValue() == null) {
                throw new IOException("macOS Keychain returned invalid credential data");
            }
            return secretPointer.getValue().getByteArray(0, length);
        } finally {
            if (secretPointer.getValue() != null) {
                security.SecKeychainItemFreeContent(null, secretPointer.getValue());
            }
            release(item.getValue());
            serviceMemory.close();
            accountMemory.close();
            Arrays.fill(serviceBytes, (byte) 0);
            Arrays.fill(accountBytes, (byte) 0);
        }
    }

    private void writeItem(String account, byte[] secretBytes) throws IOException {
        byte[] serviceBytes = SERVICE.getBytes(StandardCharsets.UTF_8);
        byte[] accountBytes = account.getBytes(StandardCharsets.UTF_8);
        Memory serviceMemory = memory(serviceBytes);
        Memory accountMemory = memory(accountBytes);
        Memory secretMemory = new Memory(Math.max(1, secretBytes.length));
        PointerByReference item = new PointerByReference();
        try {
            secretMemory.write(0, secretBytes, 0, secretBytes.length);
            int status = security.SecKeychainAddGenericPassword(null, serviceBytes.length,
                    serviceMemory, accountBytes.length, accountMemory, secretBytes.length,
                    secretMemory, item);
            if (status == DUPLICATE_ITEM) {
                Pointer existing = findItem(account, serviceMemory, accountMemory,
                        serviceBytes.length, accountBytes.length);
                try {
                    status = security.SecKeychainItemModifyAttributesAndData(existing, null,
                            secretBytes.length, secretMemory);
                } finally {
                    release(existing);
                }
            }
            if (status != SUCCESS) {
                throw new IOException("macOS Keychain could not store the credential");
            }
        } finally {
            release(item.getValue());
            secretMemory.clear();
            secretMemory.close();
            serviceMemory.close();
            accountMemory.close();
            Arrays.fill(serviceBytes, (byte) 0);
            Arrays.fill(accountBytes, (byte) 0);
        }
    }

    private Pointer findItem(String account, Memory serviceMemory, Memory accountMemory,
            int serviceLength, int accountLength) throws IOException {
        PointerByReference item = new PointerByReference();
        int status = security.SecKeychainFindGenericPassword(null, serviceLength, serviceMemory,
                accountLength, accountMemory, null, null, item);
        if (status != SUCCESS || item.getValue() == null) {
            throw new IOException("macOS Keychain could not locate the credential");
        }
        return item.getValue();
    }

    private void deleteItem(String account) throws IOException {
        byte[] serviceBytes = SERVICE.getBytes(StandardCharsets.UTF_8);
        byte[] accountBytes = account.getBytes(StandardCharsets.UTF_8);
        Memory serviceMemory = memory(serviceBytes);
        Memory accountMemory = memory(accountBytes);
        PointerByReference item = new PointerByReference();
        try {
            int status = security.SecKeychainFindGenericPassword(null, serviceBytes.length,
                    serviceMemory, accountBytes.length, accountMemory, null, null, item);
            if (status == ITEM_NOT_FOUND) {
                return;
            }
            if (status != SUCCESS || item.getValue() == null) {
                throw new IOException("macOS Keychain could not locate the credential");
            }
            status = security.SecKeychainItemDelete(item.getValue());
            if (status != SUCCESS) {
                throw new IOException("macOS Keychain could not delete the credential");
            }
        } finally {
            release(item.getValue());
            serviceMemory.close();
            accountMemory.close();
            Arrays.fill(serviceBytes, (byte) 0);
            Arrays.fill(accountBytes, (byte) 0);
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
        StringBuilder index = new StringBuilder();
        for (String reference : references) {
            byte[] referenceBytes = reference.getBytes(StandardCharsets.UTF_8);
            try {
                index.append(Base64.getUrlEncoder().withoutPadding().encodeToString(
                        referenceBytes));
            } finally {
                Arrays.fill(referenceBytes, (byte) 0);
            }
            index.append('\n');
        }
        byte[] indexBytes = index.toString().getBytes(StandardCharsets.UTF_8);
        try {
            writeItem(INDEX_ACCOUNT, indexBytes);
        } finally {
            Arrays.fill(indexBytes, (byte) 0);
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
            byte[] bytes = Base64.getUrlDecoder().decode(encoded);
            try {
                return new String(bytes, StandardCharsets.UTF_8);
            } finally {
                Arrays.fill(bytes, (byte) 0);
            }
        } catch (IllegalArgumentException malformed) {
            return null; // why: malformed stored bytes have no value
        }
    }

    private Memory memory(byte[] bytes) {
        Memory result = new Memory(Math.max(1, bytes.length));
        result.write(0, bytes, 0, bytes.length);
        return result;
    }

    private void release(Pointer pointer) {
        if (pointer != null) {
            coreFoundation.CFRelease(pointer);
        }
    }

    private void validateReference(String reference) throws IOException {
        if (reference == null || reference.length() == 0 || reference.length() > 4096) {
            throw new IOException("Credential reference is missing or too long");
        }
    }

    private interface SecurityApi extends Library {
        int SecKeychainAddGenericPassword(Pointer keychain, int serviceLength, Pointer service,
                int accountLength, Pointer account, int passwordLength, Pointer password,
                PointerByReference item);

        int SecKeychainFindGenericPassword(Pointer keychain, int serviceLength, Pointer service,
                int accountLength, Pointer account, IntByReference passwordLength,
                PointerByReference password, PointerByReference item);

        int SecKeychainItemModifyAttributesAndData(Pointer item, Pointer attributes,
                int passwordLength, Pointer password);

        int SecKeychainItemDelete(Pointer item);

        int SecKeychainItemFreeContent(Pointer attributes, Pointer data);
    }

    private interface CoreFoundationApi extends Library {
        void CFRelease(Pointer object);
    }
}
