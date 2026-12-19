package com.tetherolide.plugin;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.util.Base64;

/** Ed25519 verification of a plugin manifest against one trusted public key. */
public final class PluginSignature {

    public static final String ALGORITHM = "ed25519";
    private static final int SIGNATURE_BYTES = 64;

    private PluginSignature() {
    }

    /**
     * Verifies the manifest signature. A missing signature is UNSIGNED, a missing
     * key is SIGNED_UNKNOWN_KEY, and every malformed or mismatching value is
     * INVALID_SIGNATURE; only a full cryptographic match is SIGNED_TRUSTED.
     */
    public static PluginTrustStatus verify(PluginManifest manifest, PublicKey key) {
        if (manifest == null || !manifest.isSigned()) {
            return PluginTrustStatus.UNSIGNED;
        }
        if (!ALGORITHM.equalsIgnoreCase(manifest.getSignatureAlgorithm())) {
            return PluginTrustStatus.INVALID_SIGNATURE;
        }
        if (key == null) {
            return PluginTrustStatus.SIGNED_UNKNOWN_KEY;
        }
        String declaredKeyId = manifest.getSignatureKeyId();
        String actualKeyId = keyId(key);
        if (declaredKeyId == null || !declaredKeyId.equalsIgnoreCase(actualKeyId)) {
            return PluginTrustStatus.INVALID_SIGNATURE;
        }
        byte[] signature;
        try {
            signature = Base64.getDecoder().decode(manifest.getSignatureValue());
        } catch (IllegalArgumentException error) {
            return PluginTrustStatus.INVALID_SIGNATURE;
        }
        if (signature.length != SIGNATURE_BYTES) {
            return PluginTrustStatus.INVALID_SIGNATURE;
        }
        try {
            Signature verifier = Signature.getInstance("Ed25519");
            verifier.initVerify(key);
            verifier.update(manifest.canonicalBytes());
            if (verifier.verify(signature)) {
                return PluginTrustStatus.SIGNED_TRUSTED;
            }
            return PluginTrustStatus.INVALID_SIGNATURE;
        } catch (GeneralSecurityException error) {
            return PluginTrustStatus.INVALID_SIGNATURE;
        }
    }

    /** Hex SHA-256 of the key's X.509 SubjectPublicKeyInfo encoding. */
    public static String keyId(PublicKey key) {
        if (key == null) {
            return "";
        }
        return sha256Hex(key.getEncoded());
    }

    public static String sha256Hex(byte[] data) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(data);
            StringBuilder text = new StringBuilder(hash.length * 2);
            for (int index = 0; index < hash.length; index++) {
                int value = hash[index] & 0xff;
                text.append(hex(value >> 4)).append(hex(value & 0x0f));
            }
            return text.toString();
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("SHA-256 is unavailable on this runtime", error);
        }
    }

    private static char hex(int value) {
        if (value < 10) {
            return (char) ('0' + value);
        }
        return (char) ('a' + value - 10);
    }

    /** Signs canonical bytes with a private key; used by tools and tests. */
    public static byte[] sign(PluginManifest manifest, java.security.PrivateKey key)
            throws GeneralSecurityException {
        Signature signer = Signature.getInstance("Ed25519");
        signer.initSign(key);
        signer.update(manifest.canonicalBytes());
        return signer.sign();
    }

    /** UTF-8 helper kept here so callers never disagree about the canonical encoding. */
    public static String canonicalText(PluginManifest manifest) {
        return new String(manifest.canonicalBytes(), StandardCharsets.UTF_8);
    }
}
