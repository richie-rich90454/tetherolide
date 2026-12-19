package com.tetherolide.update;

import com.tetherolide.storage.SettingRepository;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Checks a signed release manifest for a newer version. The manifest keeps the
 * release verification contract's line format ({@code <sha256>  <relative path>})
 * so {@code scripts/package/verify-release.ps1} can still verify a distribution;
 * metadata travels in comment lines the script already skips.
 *
 * <pre>
 * # Tetherolide update manifest v1
 * # version: 0.2.0
 * # download: https://example.com/Tetherolide-0.2.0-windows.zip
 * # notes: https://example.com/releases/0.2.0
 * &lt;64 hex chars&gt;  Tetherolide-0.2.0-windows.zip
 * </pre>
 *
 * Detached signature verification stays with the release verification script,
 * because that contract delegates it to a configured external verifier. Here the
 * manifest body can be pinned with {@code update.manifestSha256}; without a pin
 * the result is reported as unverified. Nothing is ever downloaded or installed.
 */
public class UpdateService {

    public static final String MANIFEST_URL_KEY = "update.manifestUrl";
    public static final String MANIFEST_SHA256_KEY = "update.manifestSha256";
    public static final String FALLBACK_VERSION = "0.1.0";

    static final int MAX_MANIFEST_BYTES = 64 * 1024;
    static final int CONNECT_TIMEOUT_MILLIS = 5000;
    static final int READ_TIMEOUT_MILLIS = 10000;
    private static final int MAX_VERSION_LENGTH = 64;
    private static final int MAX_URL_LENGTH = 2048;
    private static final int MAX_PATH_LENGTH = 512;
    private static final int MAX_DETAIL_LENGTH = 240;

    private final SettingRepository settings;
    private final String currentVersion;

    public UpdateService(SettingRepository settingsValue, String currentVersionValue) {
        if (settingsValue == null) {
            throw new IllegalArgumentException("Settings are required");
        }
        this.settings = settingsValue;
        String candidate = currentVersionValue == null ? "" : currentVersionValue.trim();
        this.currentVersion = isValidVersion(candidate) ? candidate : FALLBACK_VERSION;
    }

    /** Version of the running build, taken from the jar when the package declares one. */
    public static String currentVersion() {
        Package owner = UpdateService.class.getPackage();
        String version = owner == null ? null : owner.getImplementationVersion();
        if (version == null || version.trim().length() == 0) {
            return FALLBACK_VERSION;
        }
        return version.trim();
    }

    public String getCurrentVersion() {
        return currentVersion;
    }

    public String getManifestUrl() {
        return settings.get(MANIFEST_URL_KEY, "").trim();
    }

    /**
     * Fetches and parses the manifest once. Never throws for network, parse or
     * checksum problems; those become {@link UpdateCheckResult.Status#UNAVAILABLE}.
     */
    public UpdateCheckResult check() {
        String manifestUrl = getManifestUrl();
        if (manifestUrl.length() == 0) {
            return UpdateCheckResult.notConfigured(currentVersion);
        }
        String problem = validateManifestUrl(manifestUrl);
        if (problem != null) {
            return UpdateCheckResult.unavailable(currentVersion,
                "Update manifest URL " + problem + ".");
        }

        byte[] body;
        try {
            body = fetch(manifestUrl);
        } catch (IOException error) {
            return UpdateCheckResult.unavailable(currentVersion,
                "Could not read the update manifest: " + safeDetail(error.getMessage()));
        }

        String pinned = settings.get(MANIFEST_SHA256_KEY, "").trim();
        boolean checksumVerified = false;
        if (pinned.length() > 0) {
            if (!isSha256(pinned)) {
                return UpdateCheckResult.unavailable(currentVersion,
                    "The pinned update manifest checksum is not a SHA-256 value.");
            }
            String actual = sha256Hex(body);
            if (!actual.equalsIgnoreCase(pinned)) {
                return UpdateCheckResult.unavailable(currentVersion,
                    "Update manifest checksum mismatch: pinned " + pinned.toLowerCase()
                        + " but received " + actual + ".");
            }
            checksumVerified = true;
        }

        Manifest manifest;
        try {
            manifest = parse(new String(body, StandardCharsets.UTF_8));
        } catch (IllegalArgumentException error) {
            return UpdateCheckResult.unavailable(currentVersion,
                "Malformed update manifest: " + safeDetail(error.getMessage()));
        }

        if (compareVersions(manifest.version, currentVersion) > 0) {
            return UpdateCheckResult.available(currentVersion, manifest.version,
                manifest.downloadUrl, manifest.notesUrl, checksumVerified);
        }
        return UpdateCheckResult.upToDate(currentVersion, manifest.version, checksumVerified);
    }

    /**
     * Returns the first problem with a manifest URL, or null when it is usable.
     * A blank value is accepted; it means updates are not configured.
     */
    public static String validateManifestUrl(String value) {
        if (value == null || value.trim().length() == 0) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() > MAX_URL_LENGTH) {
            return "is too long";
        }
        URI uri;
        try {
            uri = new URI(trimmed);
        } catch (URISyntaxException error) {
            return "is not a valid URL";
        }
        String scheme = uri.getScheme();
        if (scheme == null) {
            return "must start with https://";
        }
        scheme = scheme.toLowerCase();
        if (!"https".equals(scheme) && !"http".equals(scheme)) {
            return "must use https://";
        }
        String host = uri.getHost();
        if (host == null || host.length() == 0) {
            return "must include a host";
        }
        if (uri.getUserInfo() != null) {
            return "must not contain credentials";
        }
        if ("http".equals(scheme) && !isLoopback(host)) {
            return "must use https:// except for a loopback test address";
        }
        return null;
    }

    private static boolean isLoopback(String host) {
        String value = host.toLowerCase();
        return "localhost".equals(value) || "127.0.0.1".equals(value)
            || "::1".equals(value) || "[::1]".equals(value);
    }

    private byte[] fetch(String manifestUrl) throws IOException {
        URL url = URI.create(manifestUrl).toURL();
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) url.openConnection();
            // Redirects are not followed: a redirect could downgrade https to http.
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MILLIS);
            connection.setReadTimeout(READ_TIMEOUT_MILLIS);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("Accept", "text/plain, application/octet-stream");
            connection.setRequestProperty("User-Agent", "Tetherolide-UpdateCheck");
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) {
                throw new IOException("the server returned HTTP " + status);
            }
            long declared = connection.getContentLengthLong();
            if (declared > MAX_MANIFEST_BYTES) {
                throw new IOException("the manifest exceeds the 64 KiB limit");
            }
            InputStream input = connection.getInputStream();
            try {
                return readBounded(input);
            } finally {
                input.close();
            }
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static byte[] readBounded(InputStream input) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int read = input.read(chunk);
        while (read != -1) {
            if (buffer.size() + read > MAX_MANIFEST_BYTES) {
                throw new IOException("the manifest exceeds the 64 KiB limit");
            }
            buffer.write(chunk, 0, read);
            read = input.read(chunk);
        }
        return buffer.toByteArray();
    }

    private static Manifest parse(String text) {
        ManifestFields fields = new ManifestFields();
        String[] lines = text.split("\n", -1);
        for (int index = 0; index < lines.length; index++) {
            String line = lines[index].trim();
            if (line.length() == 0) {
                continue;
            }
            if (line.charAt(0) == '#') {
                parseMetadata(line, fields);
            } else {
                parseArtifactLine(line, index + 1);
            }
        }
        return fields.toManifest();
    }

    private static void parseMetadata(String line, ManifestFields fields) {
        String metadata = line.substring(1).trim();
        int colon = metadata.indexOf(':');
        if (colon <= 0) {
            return;
        }
        String key = metadata.substring(0, colon).trim().toLowerCase();
        String value = metadata.substring(colon + 1).trim();
        if ("version".equals(key)) {
            fields.version = requireNew(fields.version, value, "version");
        } else if ("download".equals(key)) {
            fields.downloadUrl = requireNew(fields.downloadUrl, value, "download");
        } else if ("notes".equals(key)) {
            fields.notesUrl = value;
        }
    }

    private static String requireNew(String existing, String value, String label) {
        if (existing != null) {
            throw new IllegalArgumentException("duplicate " + label + " entry");
        }
        return value;
    }

    private static void parseArtifactLine(String line, int lineNumber) {
        if (line.length() < 67) {
            throw new IllegalArgumentException("line " + lineNumber
                + " is neither metadata nor an artifact entry");
        }
        String hash = line.substring(0, 64);
        if (!isSha256(hash)) {
            throw new IllegalArgumentException("line " + lineNumber
                + " does not start with a SHA-256 value");
        }
        if (!Character.isWhitespace(line.charAt(64))) {
            throw new IllegalArgumentException("line " + lineNumber
                + " needs whitespace between hash and path");
        }
        String path = line.substring(65).trim();
        if (path.length() == 0) {
            throw new IllegalArgumentException("line " + lineNumber + " has an empty path");
        }
        if (path.length() > MAX_PATH_LENGTH) {
            throw new IllegalArgumentException("line " + lineNumber + " path is too long");
        }
        String normalized = path.replace('\\', '/');
        if (normalized.startsWith("/")) {
            throw new IllegalArgumentException("line " + lineNumber + " path is absolute");
        }
        String[] segments = normalized.split("/", -1);
        for (int index = 0; index < segments.length; index++) {
            if ("..".equals(segments[index])) {
                throw new IllegalArgumentException("line " + lineNumber + " path escapes its root");
            }
        }
    }

    private static String validateLink(String value) {
        if (value.length() > MAX_URL_LENGTH) {
            return "is too long";
        }
        URI uri;
        try {
            uri = new URI(value);
        } catch (URISyntaxException error) {
            return "is not a valid URL";
        }
        String scheme = uri.getScheme();
        if (scheme == null) {
            return "must start with https://";
        }
        scheme = scheme.toLowerCase();
        if (!"https".equals(scheme) && !"http".equals(scheme)) {
            return "must use https://";
        }
        if (uri.getHost() == null || uri.getHost().length() == 0) {
            return "must include a host";
        }
        if (uri.getUserInfo() != null) {
            return "must not contain credentials";
        }
        return null; // why: null means the URL is valid
    }

    private static boolean isSha256(String value) {
        if (value == null || value.length() != 64) {
            return false;
        }
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            boolean hex = (current >= '0' && current <= '9')
                || (current >= 'a' && current <= 'f')
                || (current >= 'A' && current <= 'F');
            if (!hex) {
                return false;
            }
        }
        return true;
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(bytes);
            StringBuilder builder = new StringBuilder(hash.length * 2);
            for (int index = 0; index < hash.length; index++) {
                int value = hash[index] & 0xFF;
                if (value < 16) {
                    builder.append('0');
                }
                builder.append(Integer.toHexString(value));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private static boolean isValidVersion(String value) {
        if (value == null || value.length() == 0 || value.length() > MAX_VERSION_LENGTH) {
            return false;
        }
        String core = value;
        int dash = value.indexOf('-');
        if (dash >= 0) {
            core = value.substring(0, dash);
            if (!isValidSuffix(value.substring(dash + 1))) {
                return false;
            }
        }
        String[] parts = core.split("\\.", -1);
        if (parts.length > 9) {
            return false;
        }
        for (int index = 0; index < parts.length; index++) {
            if (!isNumericComponent(parts[index])) {
                return false;
            }
        }
        return true;
    }

    private static boolean isValidSuffix(String value) {
        if (value.length() == 0 || value.length() > 32) {
            return false;
        }
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            boolean allowed = (current >= '0' && current <= '9')
                || (current >= 'a' && current <= 'z')
                || (current >= 'A' && current <= 'Z')
                || current == '.' || current == '-';
            if (!allowed) {
                return false;
            }
        }
        return true;
    }

    private static boolean isNumericComponent(String value) {
        if (value.length() == 0 || value.length() > 9) {
            return false;
        }
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (current < '0' || current > '9') {
                return false;
            }
        }
        return true;
    }

    /** Positive when left is newer, negative when older, zero when equivalent. */
    static int compareVersions(String left, String right) {
        String[] leftParts = coreOf(left).split("\\.", -1);
        String[] rightParts = coreOf(right).split("\\.", -1);
        int count = Math.max(leftParts.length, rightParts.length);
        for (int index = 0; index < count; index++) {
            long leftValue = index < leftParts.length ? Long.parseLong(leftParts[index]) : 0L;
            long rightValue = index < rightParts.length ? Long.parseLong(rightParts[index]) : 0L;
            if (leftValue != rightValue) {
                return leftValue > rightValue ? 1 : -1;
            }
        }
        String leftSuffix = suffixOf(left);
        String rightSuffix = suffixOf(right);
        if (leftSuffix.equals(rightSuffix)) {
            return 0;
        }
        if (leftSuffix.length() == 0) {
            return 1;
        }
        if (rightSuffix.length() == 0) {
            return -1;
        }
        return leftSuffix.compareTo(rightSuffix);
    }

    private static String coreOf(String version) {
        int dash = version.indexOf('-');
        return dash < 0 ? version : version.substring(0, dash);
    }

    private static String suffixOf(String version) {
        int dash = version.indexOf('-');
        return dash < 0 ? "" : version.substring(dash + 1);
    }

    private static String safeDetail(String value) {
        if (value == null || value.trim().length() == 0) {
            return "unknown error";
        }
        String singleLine = value.replace('\r', ' ').replace('\n', ' ').trim();
        if (singleLine.length() > MAX_DETAIL_LENGTH) {
            return singleLine.substring(0, MAX_DETAIL_LENGTH) + "...";
        }
        return singleLine;
    }

    /** Mutable accumulator for the metadata lines before validation. */
    private static final class ManifestFields {

        private String version;
        private String downloadUrl;
        private String notesUrl = "";

        private Manifest toManifest() {
            if (version == null) {
                throw new IllegalArgumentException("missing version entry");
            }
            if (!isValidVersion(version)) {
                throw new IllegalArgumentException("invalid version: " + version);
            }
            if (downloadUrl == null) {
                throw new IllegalArgumentException("missing download entry");
            }
            String downloadProblem = validateLink(downloadUrl);
            if (downloadProblem != null) {
                throw new IllegalArgumentException("download URL " + downloadProblem);
            }
            if (notesUrl.length() > 0) {
                String notesProblem = validateLink(notesUrl);
                if (notesProblem != null) {
                    throw new IllegalArgumentException("notes URL " + notesProblem);
                }
            }
            return new Manifest(version, downloadUrl, notesUrl);
        }
    }

    /** Manifest metadata after validation; artifact lines are checked but not retained. */
    private static final class Manifest {

        private final String version;
        private final String downloadUrl;
        private final String notesUrl;

        Manifest(String versionValue, String downloadUrlValue, String notesUrlValue) {
            this.version = versionValue;
            this.downloadUrl = downloadUrlValue;
            this.notesUrl = notesUrlValue;
        }
    }
}
