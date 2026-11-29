package com.tetherolide.security;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.file.attribute.PosixFilePermission;

/** AES-256-GCM credential files derived from a password with PBKDF2. */
public final class EncryptedCredentialStore implements CredentialStore {

    private static final int ITERATIONS = 150000;
    private static final int SALT_BYTES = 16;
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final int KEY_BITS = 256;
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private final Path directory;
    private final char[] password;
    private final SecureRandom random = new SecureRandom();

    public EncryptedCredentialStore(Path directory, char[] password) {
        if (directory == null || password == null) {
            throw new IllegalArgumentException("Directory and password are required");
        }
        this.directory = directory;
        this.password = Arrays.copyOf(password, password.length);
    }

    public void store(String reference, String secret) throws IOException {
        requireReference(reference);
        if (secret == null) {
            throw new IOException("Secret is missing");
        }
        Files.createDirectories(directory);
        byte[] payload = encrypt(pack(reference, secret));
        Path target = directory.resolve(fileName(reference));
        Path temporary = Files.createTempFile(directory, ".credential-", ".tmp");
        try {
            restrictPermissions(temporary);
            Files.write(temporary, payload);
            try {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    public String read(String reference) throws IOException {
        requireReference(reference);
        Path file = directory.resolve(fileName(reference));
        if (!Files.exists(file)) {
            throw new IOException("Credential reference not found");
        }
        return unpack(decrypt(Files.readAllBytes(file)))[1];
    }

    public void delete(String reference) throws IOException {
        requireReference(reference);
        Files.deleteIfExists(directory.resolve(fileName(reference)));
    }

    public List<String> list() throws IOException {
        ArrayList<String> references = new ArrayList<String>();
        if (!Files.isDirectory(directory)) {
            return references;
        }
        DirectoryStream<Path> files = Files.newDirectoryStream(directory, "*.cred");
        try {
            for (Path file : files) {
                references.add(unpack(decrypt(Files.readAllBytes(file)))[0]);
            }
        } finally {
            files.close();
        }
        return references;
    }

    private byte[] encrypt(byte[] plaintext) throws IOException {
        byte[] salt = new byte[SALT_BYTES];
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(salt);
        random.nextBytes(iv);
        ByteArrayOutputStream output = new ByteArrayOutputStream(salt.length + iv.length
                + plaintext.length + 32);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, deriveKey(salt), new GCMParameterSpec(TAG_BITS, iv));
            output.write(salt);
            output.write(iv);
            output.write(cipher.doFinal(plaintext));
        } catch (GeneralSecurityException error) {
            throw new IOException("Credential encryption failed", error);
        }
        return output.toByteArray();
    }

    private byte[] decrypt(byte[] file) throws IOException {
        if (file.length <= SALT_BYTES + IV_BYTES) {
            throw new IOException("Credential file is damaged");
        }
        byte[] salt = Arrays.copyOfRange(file, 0, SALT_BYTES);
        byte[] iv = Arrays.copyOfRange(file, SALT_BYTES, SALT_BYTES + IV_BYTES);
        byte[] ciphertext = Arrays.copyOfRange(file, SALT_BYTES + IV_BYTES, file.length);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, deriveKey(salt), new GCMParameterSpec(TAG_BITS, iv));
            return cipher.doFinal(ciphertext);
        } catch (AEADBadTagException wrongPassword) {
            throw new IOException("Invalid password or damaged credential file", wrongPassword);
        } catch (GeneralSecurityException error) {
            throw new IOException("Credential decryption failed", error);
        }
    }

    private javax.crypto.SecretKey deriveKey(byte[] salt) throws GeneralSecurityException {
        PBEKeySpec specification = new PBEKeySpec(password, salt, ITERATIONS, KEY_BITS);
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return new SecretKeySpec(factory.generateSecret(specification).getEncoded(), "AES");
        } finally {
            specification.clearPassword();
        }
    }

    private byte[] pack(String reference, String secret) throws IOException {
        byte[] referenceBytes = reference.getBytes(StandardCharsets.UTF_8);
        byte[] secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(output);
        data.writeInt(referenceBytes.length);
        data.write(referenceBytes);
        data.writeInt(secretBytes.length);
        data.write(secretBytes);
        data.flush();
        Arrays.fill(secretBytes, (byte) 0);
        return output.toByteArray();
    }

    private String[] unpack(byte[] plaintext) throws IOException {
        DataInputStream data = new DataInputStream(new ByteArrayInputStream(plaintext));
        int referenceLength = data.readInt();
        if (referenceLength < 0 || referenceLength > plaintext.length - 8) {
            throw new IOException("Credential file is damaged");
        }
        byte[] referenceBytes = new byte[referenceLength];
        data.readFully(referenceBytes);
        int secretLength = data.readInt();
        if (secretLength < 0 || secretLength > plaintext.length - 8 - referenceLength) {
            throw new IOException("Credential file is damaged");
        }
        byte[] secretBytes = new byte[secretLength];
        data.readFully(secretBytes);
        String[] result = new String[2];
        result[0] = new String(referenceBytes, StandardCharsets.UTF_8);
        result[1] = new String(secretBytes, StandardCharsets.UTF_8);
        Arrays.fill(secretBytes, (byte) 0);
        return result;
    }

    private String fileName(String reference) throws IOException {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(reference.getBytes(StandardCharsets.UTF_8));
            StringBuilder name = new StringBuilder(hash.length * 2 + 5);
            for (int index = 0; index < hash.length; index++) {
                name.append(HEX[(hash[index] >> 4) & 0x0F]);
                name.append(HEX[hash[index] & 0x0F]);
            }
            return name.toString() + ".cred";
        } catch (NoSuchAlgorithmException error) {
            throw new IOException("SHA-256 is unavailable", error);
        }
    }

    private void restrictPermissions(Path file) {
        try {
            Files.setPosixFilePermissions(file, EnumSet.of(PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE));
        } catch (UnsupportedOperationException unsupported) {
            // POSIX permissions are unavailable on Windows; the file is encrypted.
        } catch (IOException refused) {
            // Some file systems refuse chmod; encryption remains the protection.
        }
    }

    private void requireReference(String reference) throws IOException {
        if (reference == null || reference.length() == 0) {
            throw new IOException("Credential reference is missing");
        }
    }
}
