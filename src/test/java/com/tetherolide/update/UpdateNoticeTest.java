package com.tetherolide.update;

import com.tetherolide.storage.Database;
import com.tetherolide.storage.SettingRepository;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Maps real update check results to notification text against the local fixture. */
public class UpdateNoticeTest {

    private static final String ARTIFACT_HASH =
        "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";

    private Path directory;
    private Database database;
    private SettingRepository settings;
    private UpdateHttpFixture fixture;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = Files.createTempDirectory("tetherolide-update-notice-");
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
    public void availableResultCarriesVersionAndLinkWithoutADownload() throws Exception {
        String download = "https://example.com/Tetherolide-2.0.0.zip";
        this.settings.put(UpdateService.MANIFEST_URL_KEY, this.fixture.url("/manifest.txt"));
        this.fixture.respond(200, manifest("2.0.0", download));

        UpdateCheckResult result = new UpdateService(this.settings, "1.0.0").check();

        Assertions.assertEquals("Update available", UpdateNotice.title(result));
        String detail = UpdateNotice.detail(result);
        Assertions.assertTrue(detail.contains("2.0.0"));
        Assertions.assertTrue(detail.contains(download));
        List<String> requested = this.fixture.requestedPaths();
        Assertions.assertEquals(1, requested.size());
        Assertions.assertEquals("/manifest.txt", requested.get(0));
        Assertions.assertFalse(requested.contains(download));
    }

    @Test
    public void upToDateResultSaysItIsCurrent() throws Exception {
        this.settings.put(UpdateService.MANIFEST_URL_KEY, this.fixture.url("/manifest.txt"));
        this.fixture.respond(200, manifest("1.2.3", "https://example.com/Tetherolide-1.2.3.zip"));

        UpdateCheckResult result = new UpdateService(this.settings, "1.2.3").check();

        Assertions.assertEquals("Up to date", UpdateNotice.title(result));
        Assertions.assertTrue(UpdateNotice.detail(result).contains("up to date"));
    }

    @Test
    public void unavailableResultKeepsTheReason() throws Exception {
        this.settings.put(UpdateService.MANIFEST_URL_KEY, this.fixture.url("/manifest.txt"));
        this.fixture.respond(200, "this is not a release manifest");

        UpdateCheckResult result = new UpdateService(this.settings, "1.0.0").check();

        Assertions.assertEquals("Update check unavailable", UpdateNotice.title(result));
        Assertions.assertTrue(UpdateNotice.detail(result).contains("Malformed"));
    }

    @Test
    public void notConfiguredIsOnlyASettingsHint() {
        UpdateCheckResult result = new UpdateService(this.settings, "1.0.0").check();

        Assertions.assertEquals("Update check not configured", UpdateNotice.title(result));
        String detail = UpdateNotice.detail(result);
        Assertions.assertTrue(detail.contains("Settings"));
        Assertions.assertFalse(detail.contains("http"));
        Assertions.assertTrue(this.fixture.requestedPaths().isEmpty());
    }

    private static String manifest(String version, String download) {
        return "# Tetherolide update manifest v1\n"
            + "# version: " + version + "\n"
            + "# download: " + download + "\n"
            + ARTIFACT_HASH + "  Tetherolide.zip\n";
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
