package com.tetherolide.plugin;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Streaming SHA-256 verification for plugin entrypoint files. */
public final class PluginIntegrity {

    private static final int BUFFER_BYTES = 8192;

    private PluginIntegrity() {
    }

    public static String sha256(Path file) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException error) {
            throw new IOException("SHA-256 is unavailable on this runtime", error);
        }
        InputStream source = Files.newInputStream(file);
        try {
            byte[] chunk = new byte[BUFFER_BYTES];
            int count = source.read(chunk);
            while (count != -1) {
                digest.update(chunk, 0, count);
                count = source.read(chunk);
            }
        } finally {
            source.close();
        }
        byte[] hash = digest.digest();
        StringBuilder builder = new StringBuilder(hash.length * 2);
        for (int index = 0; index < hash.length; index++) {
            int value = hash[index] & 0xff;
            builder.append(hex(value >> 4)).append(hex(value & 0x0f));
        }
        return builder.toString();
    }

    public static boolean matches(Path file, String expectedHex) throws IOException {
        if (!isSha256Hex(expectedHex)) {
            return false;
        }
        return sha256(file).equalsIgnoreCase(expectedHex.trim());
    }

    public static boolean isSha256Hex(String value) {
        if (value == null || value.trim().length() != 64) {
            return false;
        }
        String text = value.trim();
        for (int index = 0; index < text.length(); index++) {
            char current = text.charAt(index);
            boolean hexadecimal = (current >= '0' && current <= '9')
                || (current >= 'a' && current <= 'f') || (current >= 'A' && current <= 'F');
            if (!hexadecimal) {
                return false;
            }
        }
        return true;
    }

    private static char hex(int value) {
        if (value < 10) {
            return (char) ('0' + value);
        }
        return (char) ('a' + value - 10);
    }
}
