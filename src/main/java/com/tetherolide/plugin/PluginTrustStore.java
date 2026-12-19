package com.tetherolide.plugin;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeMap;

/**
 * The set of publisher keys the user trusts, persisted as JSON next to the plugin
 * directory. The keyId is always recomputed from the key material; a stored or
 * supplied keyId is never trusted. Malformed input fails closed with no keys.
 */
public final class PluginTrustStore {

    public static final String ALGORITHM = "ed25519";
    private static final long MAX_BYTES = 1024L * 1024L;
    private static final int MAX_KEYS = 64;
    private static final int MAX_KEY_BYTES = 1024;
    private static final Set<PosixFilePermission> FILE_PERMISSIONS =
        PosixFilePermissions.fromString("rw-------");
    private static final Set<PosixFilePermission> DIRECTORY_PERMISSIONS =
        PosixFilePermissions.fromString("rwx------");

    private final Path file;
    private final TreeMap<String, TrustedKey> keys = new TreeMap<String, TrustedKey>();
    private volatile String permissionWarning;

    public PluginTrustStore(Path fileValue) {
        if (fileValue == null) {
            throw new IllegalArgumentException("Plugin trust store file is required");
        }
        this.file = fileValue;
    }

    public Path getFile() {
        return file;
    }

    /**
     * A user-visible warning when owner-only permissions cannot be proven, for
     * example on Windows where the trust file inherits the parent NTFS ACL.
     * Null when the trust store was never saved or owner-only access was verified.
     */
    public String getPermissionWarning() {
        return permissionWarning;
    }

    /** Replaces the in-memory keys from disk. Missing file means no keys. */
    public synchronized void load() throws IOException {
        keys.clear();
        if (!Files.exists(file)) {
            return;
        }
        try {
            if (Files.size(file) > MAX_BYTES) {
                throw new IOException("Plugin trust store exceeds the size limit");
            }
            byte[] bytes = Files.readAllBytes(file);
            String json = new String(bytes, StandardCharsets.UTF_8);
            parse(json);
        } catch (IOException error) {
            // why: a partially parsed store must trust nothing
            keys.clear();
            throw error;
        }
    }

    public synchronized List<TrustedKey> keys() {
        return new ArrayList<TrustedKey>(keys.values());
    }

    public synchronized PublicKey publicKey(String keyId) {
        if (keyId == null) {
            return null; // why: an absent key id matches no key
        }
        TrustedKey key = keys.get(keyId.trim().toLowerCase(Locale.ROOT));
        return key == null ? null : key.getPublicKey();
    }

    public synchronized boolean contains(String keyId) {
        return keyId != null && keys.containsKey(keyId.trim().toLowerCase(Locale.ROOT));
    }

    /**
     * Adds one PEM or base64 SubjectPublicKeyInfo key. The fingerprint is
     * recomputed, duplicates are rejected and the file is replaced atomically.
     */
    public synchronized TrustedKey importKey(String text) throws IOException {
        PublicKey publicKey = decodePublicKey(text);
        String keyId = PluginSignature.keyId(publicKey);
        if (keys.containsKey(keyId)) {
            throw new IOException("A key with fingerprint " + keyId + " is already trusted");
        }
        if (keys.size() >= MAX_KEYS) {
            throw new IOException("Plugin trust store already holds the maximum of "
                + MAX_KEYS + " keys");
        }
        TrustedKey key = new TrustedKey(keyId, publicKey);
        keys.put(keyId, key);
        try {
            save();
        } catch (IOException error) {
            keys.remove(keyId);
            throw error;
        }
        return key;
    }

    public synchronized boolean remove(String keyId) throws IOException {
        if (keyId == null) {
            return false;
        }
        String normalized = keyId.trim().toLowerCase(Locale.ROOT);
        TrustedKey removed = keys.remove(normalized);
        if (removed == null) {
            return false;
        }
        try {
            save();
        } catch (IOException error) {
            keys.put(normalized, removed);
            throw error;
        }
        return true;
    }

    /** Parses a PEM or bare base64 SPKI value into an Ed25519 public key. */
    public static PublicKey decodePublicKey(String text) throws IOException {
        if (text == null) {
            throw new IOException("Public key is empty");
        }
        String body = stripWhitespace(stripPemLines(text));
        if (body.length() == 0) {
            throw new IOException("Public key is empty");
        }
        byte[] encoded;
        try {
            encoded = Base64.getDecoder().decode(body);
        } catch (IllegalArgumentException error) {
            throw new IOException("Public key is not valid base64", error);
        }
        if (encoded.length == 0 || encoded.length > MAX_KEY_BYTES) {
            throw new IOException("Public key has an unsupported size");
        }
        try {
            KeyFactory factory = KeyFactory.getInstance("Ed25519");
            return factory.generatePublic(new X509EncodedKeySpec(encoded));
        } catch (GeneralSecurityException error) {
            throw new IOException("Public key is not a valid Ed25519 SPKI value", error);
        }
    }

    private static String stripPemLines(String text) {
        StringBuilder body = new StringBuilder();
        String[] lines = text.split("\n");
        for (int index = 0; index < lines.length; index++) {
            String line = lines[index].trim();
            if (line.startsWith("-----")) {
                continue;
            }
            body.append(line).append('\n');
        }
        return body.toString();
    }

    private static String stripWhitespace(String text) {
        StringBuilder body = new StringBuilder(text.length());
        for (int index = 0; index < text.length(); index++) {
            char current = text.charAt(index);
            if (!Character.isWhitespace(current)) {
                body.append(current);
            }
        }
        return body.toString();
    }

    private void parse(String json) throws IOException {
        JsonParser parser = new JsonFactory().createParser(json);
        try {
            if (parser.nextToken() != JsonToken.START_OBJECT) {
                throw new IOException("Plugin trust store must be a JSON object");
            }
            String field = "";
            while (parser.nextToken() != null) {
                JsonToken token = parser.currentToken();
                if (token == JsonToken.END_OBJECT) {
                    break;
                } else if (token == JsonToken.FIELD_NAME) {
                    field = parser.currentName();
                } else if (token == JsonToken.START_ARRAY && "keys".equals(field)) {
                    readKeys(parser);
                } else if (token == JsonToken.START_OBJECT || token == JsonToken.START_ARRAY) {
                    parser.skipChildren();
                }
            }
        } finally {
            parser.close();
        }
    }

    private void readKeys(JsonParser parser) throws IOException {
        while (true) {
            JsonToken token = parser.nextToken();
            if (token == null) {
                throw new IOException("Unterminated keys array in plugin trust store");
            }
            if (token == JsonToken.END_ARRAY) {
                return;
            }
            if (token != JsonToken.START_OBJECT) {
                throw new IOException("Plugin trust store keys must be JSON objects");
            }
            readKey(parser);
        }
    }

    private void readKey(JsonParser parser) throws IOException {
        KeyFields fields = new KeyFields();
        while (true) {
            JsonToken token = parser.nextToken();
            if (token == null) {
                throw new IOException("Unterminated key object in plugin trust store");
            }
            if (token == JsonToken.END_OBJECT) {
                break;
            }
            if (token != JsonToken.FIELD_NAME) {
                throw new IOException("Malformed key object in plugin trust store");
            }
            readKeyMember(parser, fields);
        }
        addKey(fields);
    }

    private static void readKeyMember(JsonParser parser, KeyFields fields)
            throws IOException {
        String name = parser.currentName();
        JsonToken memberToken = parser.nextToken();
        if (memberToken == JsonToken.START_OBJECT || memberToken == JsonToken.START_ARRAY) {
            parser.skipChildren();
            return;
        }
        if (memberToken != JsonToken.VALUE_STRING) {
            return;
        }
        String value = parser.getText();
        if ("keyId".equals(name)) {
            if (fields.seenKeyId) {
                throw new IOException("Duplicate keyId in plugin trust store");
            }
            fields.declaredKeyId = value;
            fields.seenKeyId = true;
        } else if ("algorithm".equals(name)) {
            if (fields.seenAlgorithm) {
                throw new IOException("Duplicate algorithm in plugin trust store");
            }
            fields.algorithm = value;
            fields.seenAlgorithm = true;
        } else if ("publicKey".equals(name)) {
            if (fields.seenPublicKey) {
                throw new IOException("Duplicate publicKey in plugin trust store");
            }
            fields.publicKeyText = value;
            fields.seenPublicKey = true;
        }
    }

    private void addKey(KeyFields fields) throws IOException {
        if (!fields.seenPublicKey || fields.publicKeyText.trim().length() == 0) {
            throw new IOException("Plugin trust store entry is missing publicKey");
        }
        if (fields.seenAlgorithm && !ALGORITHM.equalsIgnoreCase(fields.algorithm)) {
            throw new IOException("Unsupported plugin trust key algorithm '"
                + fields.algorithm + "'");
        }
        PublicKey publicKey = decodePublicKey(fields.publicKeyText);
        String keyId = PluginSignature.keyId(publicKey);
        if (fields.declaredKeyId.length() > 0 && !fields.declaredKeyId.equalsIgnoreCase(keyId)) {
            throw new IOException("Plugin trust store keyId does not match its public key");
        }
        if (keys.containsKey(keyId)) {
            throw new IOException("Duplicate keyId in plugin trust store: " + keyId);
        }
        if (keys.size() >= MAX_KEYS) {
            throw new IOException("Plugin trust store exceeds " + MAX_KEYS + " keys");
        }
        keys.put(keyId, new TrustedKey(keyId, publicKey));
    }

    /** Mutable values of one stored key while its JSON object is being read. */
    private static final class KeyFields {

        private String declaredKeyId = "";
        private String algorithm = "";
        private String publicKeyText = "";
        private boolean seenKeyId;
        private boolean seenAlgorithm;
        private boolean seenPublicKey;
    }

    private void save() throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        String warning = null;
        if (parent != null) {
            Files.createDirectories(parent);
            warning = enforceOwnerOnly(parent, DIRECTORY_PERMISSIONS);
        }
        StringBuilder json = new StringBuilder(128);
        json.append("{\"version\":1,\"keys\":[");
        boolean first = true;
        for (TrustedKey key : keys.values()) {
            if (!first) {
                json.append(',');
            }
            first = false;
            json.append("{\"algorithm\":").append(PluginJson.quote(ALGORITHM));
            json.append(",\"keyId\":").append(PluginJson.quote(key.getKeyId()));
            json.append(",\"publicKey\":").append(PluginJson.quote(
                Base64.getEncoder().encodeToString(key.getPublicKey().getEncoded())));
            json.append('}');
        }
        json.append("]}");
        Path temp = Files.createTempFile(parent, ".plugin-trust-", ".tmp");
        try {
            Files.write(temp, json.toString().getBytes(StandardCharsets.UTF_8));
            warning = merge(warning, enforceOwnerOnly(temp, FILE_PERMISSIONS));
            try {
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException error) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException error) {
                // why: some filesystems refuse atomic replacement of an existing file
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            warning = merge(warning, enforceOwnerOnly(file, FILE_PERMISSIONS));
        } finally {
            Files.deleteIfExists(temp);
        }
        this.permissionWarning = warning;
    }

    /**
     * Applies owner-only access and verifies it. On POSIX the file mode is set
     * and read back; a mismatch fails closed. Windows has no POSIX mode, so the
     * inherited ACL is documented and the effective owner is returned as a
     * warning for the UI.
     */
    static String enforceOwnerOnly(Path path, Set<PosixFilePermission> expected)
            throws IOException {
        if (path.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            try {
                Files.setPosixFilePermissions(path, expected);
            } catch (IOException error) {
                throw new IOException("Cannot enforce owner-only permissions on " + path
                    + ": " + error.getMessage(), error);
            }
            Set<PosixFilePermission> actual = Files.getPosixFilePermissions(path);
            if (!actual.equals(expected)) {
                throw new IOException("Owner-only permissions were not applied to " + path
                    + ": expected " + PosixFilePermissions.toString(expected)
                    + " but found " + PosixFilePermissions.toString(actual));
            }
            // why: POSIX permissions were read back and verified, so there is no ACL warning
            return null;
        }
        // why: Windows has no POSIX mode; the file inherits the parent NTFS ACL,
        // so report the effective owner instead of rewriting the ACL.
        String owner;
        try {
            owner = Files.getOwner(path).getName();
        } catch (IOException error) {
            owner = "unknown (" + error.getMessage() + ")";
        }
        return "Plugin trust store relies on inherited ACLs; effective owner is " + owner;
    }

    /** True when no group or other permission bit is set; always true off POSIX. */
    static boolean isOwnerOnly(Path path) throws IOException {
        if (!path.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            return true; // why: Windows ACLs are inherited and reported separately
        }
        for (PosixFilePermission permission : Files.getPosixFilePermissions(path)) {
            String name = permission.name();
            if (name.startsWith("GROUP_") || name.startsWith("OTHERS_")) {
                return false;
            }
        }
        return true;
    }

    private static String merge(String first, String second) {
        return second != null ? second : first;
    }

    /** One trusted publisher key; the keyId is always the recomputed fingerprint. */
    public static final class TrustedKey {

        private final String keyId;
        private final PublicKey publicKey;

        TrustedKey(String keyIdValue, PublicKey publicKeyValue) {
            this.keyId = keyIdValue;
            this.publicKey = publicKeyValue;
        }

        public String getKeyId() {
            return keyId;
        }

        public PublicKey getPublicKey() {
            return publicKey;
        }

        public String getAlgorithm() {
            return publicKey.getAlgorithm();
        }
    }
}
