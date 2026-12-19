package com.tetherolide.storage;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * AES-256-GCM envelope for backup exports.
 *
 * <p>Layout: the magic bytes, a 12-byte random nonce, then ciphertext and tag.
 * The AES key is SHA-256 of the database-key text, so the key identifier in the
 * manifest still identifies the stored secret, not a derived value.</p>
 */
public final class BackupCipher {

    public static final String CIPHER_NAME = "AES-GCM";
    private static final byte[] MAGIC = {'T', 'E', 'T', 'H', 'B', 'K', '1'};
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;

    private BackupCipher() {
    }

    public static byte[] encrypt(byte[] plaintext, DatabaseKey key) {
        if (plaintext == null || key == null) {
            throw new IllegalArgumentException("Plaintext and key are required");
        }
        byte[] nonce = new byte[NONCE_BYTES];
        new SecureRandom().nextBytes(nonce);
        byte[] derived = derivedKey(key);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(derived, "AES"),
                    new GCMParameterSpec(TAG_BITS, nonce));
            byte[] sealedBytes = cipher.doFinal(plaintext);
            byte[] output = new byte[MAGIC.length + NONCE_BYTES + sealedBytes.length];
            System.arraycopy(MAGIC, 0, output, 0, MAGIC.length);
            System.arraycopy(nonce, 0, output, MAGIC.length, NONCE_BYTES);
            System.arraycopy(sealedBytes, 0, output, MAGIC.length + NONCE_BYTES, sealedBytes.length);
            return output;
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("Backup encryption failed: " + error.getMessage(), error);
        } finally {
            Arrays.fill(derived, (byte) 0);
        }
    }

    public static byte[] decrypt(byte[] payload, DatabaseKey key) {
        if (payload == null || key == null) {
            throw new IllegalArgumentException("Payload and key are required");
        }
        if (payload.length <= MAGIC.length + NONCE_BYTES) {
            throw new IllegalStateException("Encrypted backup is damaged or truncated");
        }
        for (int index = 0; index < MAGIC.length; index++) {
            if (payload[index] != MAGIC[index]) {
                throw new IllegalStateException("Encrypted backup has an unknown format");
            }
        }
        byte[] nonce = Arrays.copyOfRange(payload, MAGIC.length, MAGIC.length + NONCE_BYTES);
        byte[] sealedBytes = Arrays.copyOfRange(payload, MAGIC.length + NONCE_BYTES, payload.length);
        byte[] derived = derivedKey(key);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(derived, "AES"),
                    new GCMParameterSpec(TAG_BITS, nonce));
            return cipher.doFinal(sealedBytes);
        } catch (AEADBadTagException wrongKey) {
            throw new IllegalStateException("The backup key does not match this encrypted backup");
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("Backup decryption failed: " + error.getMessage(), error);
        } finally {
            Arrays.fill(derived, (byte) 0);
        }
    }

    private static byte[] derivedKey(DatabaseKey key) {
        char[] characters = key.copy();
        byte[] encoded = new String(characters).getBytes(StandardCharsets.UTF_8);
        Arrays.fill(characters, '\0');
        try {
            return MessageDigest.getInstance("SHA-256").digest(encoded);
        } catch (java.security.NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        } finally {
            Arrays.fill(encoded, (byte) 0);
        }
    }
}
