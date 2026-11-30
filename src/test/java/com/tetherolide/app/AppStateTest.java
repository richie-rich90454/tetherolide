package com.tetherolide.app;

import com.tetherolide.domain.Project;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.storage.Database;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Smoke test for the composition root using an isolated data directory. */
public class AppStateTest {

    @Test
    public void applicationStartsWithAllCoreServices() throws Exception {
        Path root = Files.createTempDirectory("tetherolide-app-");
        AppState state = AppState.create(root);
        try {
            Assertions.assertTrue(Files.exists(root.resolve("workspace")));
            Assertions.assertTrue(state.getProviders().profiles().size() >= 30);
            Assertions.assertTrue(state.getTools().find("read_file") != null);
            Assertions.assertTrue(state.getTools().find("run_command") != null);
            Assertions.assertTrue(state.getTools().find("git") != null);
            Assertions.assertTrue(state.getDiagnostics().sample().isDatabaseHealthy());
            Assertions.assertNotNull(state.getProjects());
            Project project = new Project();
            project.setName("Wired project");
            state.getProjects().save(project);
            Assertions.assertEquals("Wired project",
                state.getProjects().find(project.getId()).getName());
            ProviderAccount account = state.getProviders().addAccount("custom-test",
                "Local fixture", "http://127.0.0.1:9/v1", "not-a-real-key");
            Assertions.assertEquals("Local fixture",
                state.getProviders().listAccounts().get(0).getDisplayName());
            Assertions.assertTrue(account.getCredentialRef().startsWith("credential-"));
        } finally {
            state.close();
        }
    }

    @Test
    public void credentialsNeverAppearInOrdinaryStorage() throws Exception {
        Path root = Files.createTempDirectory("tetherolide-secrets-");
        AppState state = AppState.create(root);
        try {
            state.getProviders().addAccount("custom-test", "Fixture",
                "http://127.0.0.1:9/v1", "SUPER_SECRET_VALUE_123");
            Database database = state.getDatabase();
            java.sql.Connection connection = database.connection();
            try {
                java.sql.ResultSet rows = connection.createStatement().executeQuery(
                    "SELECT * FROM provider_accounts");
                StringBuilder contents = new StringBuilder();
                while (rows.next()) {
                    for (int column = 1; column <= rows.getMetaData().getColumnCount(); column++) {
                        contents.append(rows.getString(column));
                    }
                }
                Assertions.assertFalse(contents.toString().contains("SUPER_SECRET_VALUE_123"));
            } finally {
                connection.close();
            }
        } finally {
            state.close();
        }
    }
}
