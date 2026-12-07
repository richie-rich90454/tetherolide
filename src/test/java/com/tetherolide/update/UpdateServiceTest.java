package com.tetherolide.update;

import com.tetherolide.storage.Database;
import com.tetherolide.storage.SettingRepository;
import java.io.File;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** End-to-end checks of the update service against a local HTTP fixture. */
public class UpdateServiceTest {

    private static final String ARTIFACT_HASH =
        "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";

    private Path directory;
    private Database database;
    private SettingRepository settings;
    private UpdateHttpFixture fixture;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = Files.createTempDirectory("tetherolide-update-");
        this.database = new Database(this.directory);
        this.database.migrate();
        this.settings = new SettingRepository(this.database);
        this.fixture = new UpdateHttpFixture();
    }

    @AfterEach
    public void tearDown() {
        this.fixture.close();
        this.database.close();
        deleteTree(this.directory);
    }

    @Test
    public void newerVersionIsAvailableWithoutDownloading() throws Exception {
        String body = manifest("2.0.0", "https://example.com/Tetherolide-2.0.0.zip");
        this.settings.put(UpdateService.MANIFEST_URL_KEY, this.fixture.url("/manifest.txt"));
        this.fixture.respond(200, body);

        UpdateCheckResult result = new UpdateService(this.settings, "1.0.0").check();

        Assertions.assertEquals(UpdateCheckResult.Status.AVAILABLE, result.getStatus());
        Assertions.assertEquals("2.0.0", result.getLatestVersion());
        Assertions.assertEquals("https://example.com/Tetherolide-2.0.0.zip",
            result.getDownloadUrl());
        Assertions.assertFalse(result.isChecksumVerified());
        Assertions.assertTrue(result.getMessage().contains("2.0.0"));
        List<String> requested = this.fixture.requestedPaths();
        Assertions.assertEquals(1, requested.size());
        Assertions.assertEquals("/manifest.txt", requested.get(0));
    }

    @Test
    public void sameVersionIsUpToDate() throws Exception {
        this.settings.put(UpdateService.MANIFEST_URL_KEY, this.fixture.url("/manifest.txt"));
        this.fixture.respond(200, manifest("1.2.3", "https://example.com/Tetherolide-1.2.3.zip"));

        UpdateCheckResult result = new UpdateService(this.settings, "1.2.3").check();

        Assertions.assertEquals(UpdateCheckResult.Status.UP_TO_DATE, result.getStatus());
        Assertions.assertEquals("1.2.3", result.getLatestVersion());
        Assertions.assertTrue(result.getDownloadUrl().length() == 0);
    }

    @Test
    public void malformedManifestIsUnavailable() throws Exception {
        this.settings.put(UpdateService.MANIFEST_URL_KEY, this.fixture.url("/manifest.txt"));
        this.fixture.respond(200, "this is not a release manifest");

        UpdateCheckResult result = new UpdateService(this.settings, "1.0.0").check();

        Assertions.assertEquals(UpdateCheckResult.Status.UNAVAILABLE, result.getStatus());
        Assertions.assertTrue(result.getMessage().contains("Malformed"));
    }

    @Test
    public void checksumMismatchIsUnavailable() throws Exception {
        String zeros = "0000000000000000000000000000000000000000000000000000000000000000";
        this.settings.put(UpdateService.MANIFEST_URL_KEY, this.fixture.url("/manifest.txt"));
        this.settings.put(UpdateService.MANIFEST_SHA256_KEY, zeros);
        this.fixture.respond(200, manifest("2.0.0", "https://example.com/Tetherolide-2.0.0.zip"));

        UpdateCheckResult result = new UpdateService(this.settings, "1.0.0").check();

        Assertions.assertEquals(UpdateCheckResult.Status.UNAVAILABLE, result.getStatus());
        Assertions.assertTrue(result.getMessage().contains("checksum mismatch"));
    }

    @Test
    public void matchingChecksumIsVerified() throws Exception {
        String body = manifest("2.0.0", "https://example.com/Tetherolide-2.0.0.zip");
        this.settings.put(UpdateService.MANIFEST_URL_KEY, this.fixture.url("/manifest.txt"));
        this.settings.put(UpdateService.MANIFEST_SHA256_KEY, sha256(body));
        this.fixture.respond(200, body);

        UpdateCheckResult result = new UpdateService(this.settings, "1.0.0").check();

        Assertions.assertEquals(UpdateCheckResult.Status.AVAILABLE, result.getStatus());
        Assertions.assertTrue(result.isChecksumVerified());
    }

    @Test
    public void networkFailureIsUnavailable() throws Exception {
        ServerSocket probe = new ServerSocket(0);
        int port = probe.getLocalPort();
        probe.close();
        this.settings.put(UpdateService.MANIFEST_URL_KEY,
            "http://127.0.0.1:" + port + "/manifest.txt");

        UpdateCheckResult result = new UpdateService(this.settings, "1.0.0").check();

        Assertions.assertEquals(UpdateCheckResult.Status.UNAVAILABLE, result.getStatus());
        Assertions.assertTrue(result.getMessage().startsWith("Could not read"));
        Assertions.assertTrue(this.fixture.requestedPaths().isEmpty());
    }

    @Test
    public void missingUrlIsNotConfigured() {
        UpdateCheckResult result = new UpdateService(this.settings, "1.0.0").check();

        Assertions.assertEquals(UpdateCheckResult.Status.NOT_CONFIGURED, result.getStatus());
        Assertions.assertTrue(this.fixture.requestedPaths().isEmpty());
    }

    @Test
    public void plainHttpToARemoteHostIsRejectedBeforeAnyRequest() throws Exception {
        this.settings.put(UpdateService.MANIFEST_URL_KEY,
            "http://example.com/update-manifest.txt");

        UpdateCheckResult result = new UpdateService(this.settings, "1.0.0").check();

        Assertions.assertEquals(UpdateCheckResult.Status.UNAVAILABLE, result.getStatus());
        Assertions.assertTrue(result.getMessage().contains("https://"));
        Assertions.assertTrue(this.fixture.requestedPaths().isEmpty());
    }

    @Test
    public void httpErrorStatusIsUnavailable() throws Exception {
        this.settings.put(UpdateService.MANIFEST_URL_KEY, this.fixture.url("/missing.txt"));
        this.fixture.respond(404, "not found");

        UpdateCheckResult result = new UpdateService(this.settings, "1.0.0").check();

        Assertions.assertEquals(UpdateCheckResult.Status.UNAVAILABLE, result.getStatus());
        Assertions.assertTrue(result.getMessage().contains("404"));
    }

    private static String manifest(String version, String download) {
        return "# Tetherolide update manifest v1\n"
            + "# version: " + version + "\n"
            + "# download: " + download + "\n"
            + "# notes: https://example.com/notes\n"
            + ARTIFACT_HASH + "  Tetherolide.zip\n";
    }

    private static String sha256(String value) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < hash.length; index++) {
            int current = hash[index] & 0xFF;
            if (current < 16) {
                builder.append('0');
            }
            builder.append(Integer.toHexString(current));
        }
        return builder.toString();
    }

    private static void deleteTree(Path path) {
        File file = path.toFile();
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (int index = 0; index < children.length; index++) {
                    deleteTree(children[index].toPath());
                }
            }
        }
        file.delete();
    }
}
