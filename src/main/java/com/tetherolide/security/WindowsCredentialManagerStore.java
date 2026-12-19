package com.tetherolide.security;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.WString;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.List;

/** Windows Credential Manager adapter backed by generic user credentials. */
public final class WindowsCredentialManagerStore implements NativeCredentialStore {

    private static final int GENERIC_CREDENTIAL = 1;
    private static final int LOCAL_MACHINE_PERSISTENCE = 2;
    private static final int ERROR_NOT_FOUND = 1168;
    private static final int MAX_CREDENTIAL_BYTES = 2560;
    private static final int MAX_ENUMERATED_CREDENTIALS = 10000;
    private static final String TARGET_PREFIX = "Tetherolide:";
    private static final String[] FIELD_NAMES = {
        "flags", "type", "targetName", "comment", "lastWrittenLow", "lastWrittenHigh",
        "credentialBlobSize", "credentialBlob", "persist", "attributeCount", "attributes",
        "targetAlias", "userName"
    };

    private final NativeApi nativeApi;
    private final KernelApi kernelApi;

    public WindowsCredentialManagerStore() {
        this.nativeApi = Native.load("Advapi32", NativeApi.class, W32APIOptions.DEFAULT_OPTIONS);
        this.kernelApi = Native.load("Kernel32", KernelApi.class, W32APIOptions.DEFAULT_OPTIONS);
    }

    public String platformName() {
        return "Windows Credential Manager";
    }

    public void store(String reference, String secret) throws IOException {
        validateReference(reference);
        if (secret == null) {
            throw new IOException("Secret is missing");
        }
        byte[] secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (secretBytes.length > MAX_CREDENTIAL_BYTES) {
            Arrays.fill(secretBytes, (byte) 0);
            throw new IOException("Windows Credential Manager secret limit exceeded");
        }
        String target = targetName(reference);
        Memory targetMemory = wideMemory(target);
        Memory blobMemory = new Memory(Math.max(1, secretBytes.length));
        try {
            blobMemory.write(0, secretBytes, 0, secretBytes.length);
            CredentialRecord credential = new CredentialRecord();
            credential.flags = 0;
            credential.type = GENERIC_CREDENTIAL;
            credential.targetName = targetMemory;
            credential.comment = null;
            credential.lastWrittenLow = 0;
            credential.lastWrittenHigh = 0;
            credential.credentialBlobSize = secretBytes.length;
            credential.credentialBlob = blobMemory;
            credential.persist = LOCAL_MACHINE_PERSISTENCE;
            credential.attributeCount = 0;
            credential.attributes = null;
            credential.targetAlias = null;
            credential.userName = null;
            credential.write();
            if (!nativeApi.CredWriteW(credential, 0)) {
                throw new IOException("Windows Credential Manager could not store the credential");
            }
        } finally {
            Arrays.fill(secretBytes, (byte) 0);
            blobMemory.clear();
            blobMemory.close();
            targetMemory.close();
        }
    }

    public String read(String reference) throws IOException {
        validateReference(reference);
        PointerByReference result = new PointerByReference();
        if (!nativeApi.CredReadW(new WString(targetName(reference)), GENERIC_CREDENTIAL, 0, result)) {
            int error = kernelApi.GetLastError();
            if (error == ERROR_NOT_FOUND) {
                throw new CredentialNotFoundException();
            }
            throw new IOException("Windows Credential Manager could not read the credential");
        }
        Pointer credentialPointer = result.getValue();
        try {
            CredentialRecord credential = new CredentialRecord(credentialPointer);
            credential.read();
            if (credential.credentialBlobSize < 0
                    || credential.credentialBlobSize > MAX_CREDENTIAL_BYTES
                    || credential.credentialBlob == null) {
                throw new IOException("Windows credential data is invalid");
            }
            byte[] secretBytes = credential.credentialBlob.getByteArray(
                    0, credential.credentialBlobSize);
            try {
                return new String(secretBytes, StandardCharsets.UTF_8);
            } finally {
                Arrays.fill(secretBytes, (byte) 0);
            }
        } finally {
            nativeApi.CredFree(credentialPointer);
        }
    }

    public void delete(String reference) throws IOException {
        validateReference(reference);
        if (!nativeApi.CredDeleteW(new WString(targetName(reference)), GENERIC_CREDENTIAL, 0)) {
            int error = kernelApi.GetLastError();
            if (error != ERROR_NOT_FOUND) {
                throw new IOException("Windows Credential Manager could not delete the credential");
            }
        }
    }

    public List<String> list() throws IOException {
        PointerByReference result = new PointerByReference();
        IntByReference count = new IntByReference();
        if (!nativeApi.CredEnumerateW(new WString(TARGET_PREFIX + "*"), 0, count, result)) {
            int error = kernelApi.GetLastError();
            if (error == ERROR_NOT_FOUND) {
                return new ArrayList<String>();
            }
            throw new IOException("Windows Credential Manager could not enumerate credentials");
        }
        Pointer credentialsPointer = result.getValue();
        try {
            int credentialCount = count.getValue();
            if (credentialCount < 0 || credentialCount > MAX_ENUMERATED_CREDENTIALS) {
                throw new IOException("Windows Credential Manager returned an invalid result count");
            }
            Pointer[] pointers = credentialsPointer.getPointerArray(0, credentialCount);
            ArrayList<String> references = new ArrayList<String>(credentialCount);
            for (int index = 0; index < pointers.length; index++) {
                addReference(pointers[index], references);
            }
            Collections.sort(references);
            return references;
        } finally {
            nativeApi.CredFree(credentialsPointer);
        }
    }

    private void addReference(Pointer pointer, ArrayList<String> references) {
        CredentialRecord credential = new CredentialRecord(pointer);
        credential.read();
        if (credential.targetName == null) {
            return;
        }
        String target = credential.targetName.getWideString(0);
        if (!target.startsWith(TARGET_PREFIX)) {
            return;
        }
        String reference = decodeReference(target.substring(TARGET_PREFIX.length()));
        if (reference != null) {
            references.add(reference);
        }
    }

    private String targetName(String reference) {
        byte[] referenceBytes = reference.getBytes(StandardCharsets.UTF_8);
        try {
            return TARGET_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(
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

    private Memory wideMemory(String value) {
        Memory memory = new Memory((long) (value.length() + 1) * Native.WCHAR_SIZE);
        memory.setWideString(0, value);
        return memory;
    }

    private void validateReference(String reference) throws IOException {
        if (reference == null || reference.length() == 0 || reference.length() > 4096) {
            throw new IOException("Credential reference is missing or too long");
        }
    }

    public static final class CredentialRecord extends Structure {
        public int flags;
        public int type;
        public Pointer targetName;
        public Pointer comment;
        public int lastWrittenLow;
        public int lastWrittenHigh;
        public int credentialBlobSize;
        public Pointer credentialBlob;
        public int persist;
        public int attributeCount;
        public Pointer attributes;
        public Pointer targetAlias;
        public Pointer userName;

        public CredentialRecord() {
            super();
        }

        public CredentialRecord(Pointer pointer) {
            super(pointer);
        }

        protected List<String> getFieldOrder() {
            return Arrays.asList(FIELD_NAMES);
        }
    }

    private interface NativeApi extends StdCallLibrary {
        NativeApi INSTANCE = Native.load("Advapi32", NativeApi.class,
                W32APIOptions.DEFAULT_OPTIONS);

        boolean CredWriteW(CredentialRecord credential, int flags);

        boolean CredReadW(WString target, int type, int flags, PointerByReference credential);

        boolean CredDeleteW(WString target, int type, int flags);

        boolean CredEnumerateW(WString filter, int flags, IntByReference count,
                PointerByReference credentials);

        void CredFree(Pointer buffer);
    }

    private interface KernelApi extends StdCallLibrary {
        KernelApi INSTANCE = Native.load("Kernel32", KernelApi.class,
                W32APIOptions.DEFAULT_OPTIONS);

        int GetLastError();
    }
}
