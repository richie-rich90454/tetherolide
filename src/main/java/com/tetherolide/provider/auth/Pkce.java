package com.tetherolide.provider.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

/** Proof Key for Code Exchange verifier and S256 challenge from RFC 7636. */
public final class Pkce {

    private static final String UNRESERVED =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~";
    private static final int VERIFIER_LENGTH = 43;
    private static final int MAX_VERIFIER_LENGTH = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private Pkce() {
    }

    public static String createVerifier() {
        StringBuilder builder = new StringBuilder(VERIFIER_LENGTH);
        for (int index = 0; index < VERIFIER_LENGTH; index++) {
            builder.append(UNRESERVED.charAt(RANDOM.nextInt(UNRESERVED.length())));
        }
        return builder.toString();
    }

    public static String challenge(String verifier) {
        if (verifier == null || verifier.length() < VERIFIER_LENGTH
                || verifier.length() > MAX_VERIFIER_LENGTH) {
            throw new IllegalArgumentException("PKCE verifier length must be 43 to 128");
        }
        for (int index = 0; index < verifier.length(); index++) {
            if (UNRESERVED.indexOf(verifier.charAt(index)) < 0) {
                throw new IllegalArgumentException("PKCE verifier has a reserved character");
            }
        }
        // RFC 7636 hashes the ASCII bytes of the verifier, not Java UTF-16 characters.
        byte[] verifierBytes = verifier.getBytes(StandardCharsets.US_ASCII);
        byte[] digest;
        try {
            digest = MessageDigest.getInstance("SHA-256").digest(verifierBytes);
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is unavailable", unavailable);
        }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
    }
}
