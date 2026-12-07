package com.tetherolide.context;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Deterministic SHA-256 fingerprints for context identity and prefix signatures. */
public final class Hashing {

    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private Hashing() {
    }

    public static String sha256Hex(String text) {
        String value = text == null ? "" : text;
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException error) {
            // Every Java platform is required to provide SHA-256.
            throw new IllegalStateException("SHA-256 unavailable", error);
        }
        byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        char[] out = new char[bytes.length * 2];
        for (int index = 0; index < bytes.length; index++) {
            int current = bytes[index] & 0xff;
            out[index * 2] = HEX[current >>> 4];
            out[index * 2 + 1] = HEX[current & 0x0f];
        }
        return new String(out);
    }
}
