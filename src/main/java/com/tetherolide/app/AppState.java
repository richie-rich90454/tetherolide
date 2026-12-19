package com.tetherolide.app;

import com.tetherolide.agent.AgentCoordinator;
import com.tetherolide.cache.CacheMetrics;
import com.tetherolide.conversation.ConversationService;
import com.tetherolide.conversation.advanced.ConversationBrancher;
import com.tetherolide.conversation.advanced.ConversationExporter;
import com.tetherolide.conversation.advanced.ConversationFlags;
import com.tetherolide.diagnostics.Diagnostics;
import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.Checkpoint;
import com.tetherolide.harness.HarnessRegistry;
import com.tetherolide.knowledge.KnowledgeRepository;
import com.tetherolide.knowledge.KnowledgeService;
import com.tetherolide.lab.ModelLabService;
import com.tetherolide.lab.PromptPresetStore;
import com.tetherolide.mcp.McpManager;
import com.tetherolide.platform.AppDataLocation;
import com.tetherolide.platform.RuntimeProfile;
import com.tetherolide.platform.TaskExecutor;
import com.tetherolide.plugin.PluginRegistry;
import com.tetherolide.policy.DefaultPermissionEngine;
import com.tetherolide.search.SearchService;
import com.tetherolide.token.adapters.TokenizerRegistry;
import com.tetherolide.policy.AuditLog;
import com.tetherolide.security.CredentialStore;
import com.tetherolide.security.CredentialStoreFactory;
import com.tetherolide.security.DatabaseKeyProvider;
import com.tetherolide.storage.AccountRepository;
import com.tetherolide.storage.AgentRepository;
import com.tetherolide.storage.AttachmentStore;
import com.tetherolide.storage.BackupScheduler;
import com.tetherolide.storage.BackupService;
import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.storage.Database;
import com.tetherolide.storage.DatabaseEncryption;
import com.tetherolide.storage.DatabaseKey;
import com.tetherolide.storage.ProjectRepository;
import com.tetherolide.storage.SettingRepository;
import com.tetherolide.tool.NativeTools;
import com.tetherolide.tool.SimpleToolRegistry;
import com.tetherolide.tool.Tool;
import com.tetherolide.tool.ToolBase;
import com.tetherolide.tool.ToolRegistry;
import com.tetherolide.update.UpdateService;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/** Composition root: owns every long-lived service and its lifecycle. */
public class AppState {

    // Diagnostics samples every two seconds; expensive sources stay cached for ten.
    private static final long SOURCE_CACHE_MILLIS = 10000L;

    private final Path dataDirectory;
    private final Path workspace;
    private final Database database;
    private final SettingRepository settings;
    private final ConversationRepository conversationRepository;
    private final ProjectRepository projects;
    private final AccountRepository accountRepository;
    private final AttachmentStore attachments;
    private final BackupService backups;
    private final BackupScheduler backupScheduler;
    private final AgentRepository agentStore;
    private final CredentialStore credentials;
    private final ProviderService providers;
    private final DefaultPermissionEngine permissions;
    private final McpManager mcp;
    private final HarnessRegistry harnesses;
    private final ToolRegistry tools;
    private final CacheMetrics cacheMetrics = new CacheMetrics();
    private final AgentCoordinator agents;
    private final ConversationService conversations;
    private final Diagnostics diagnostics;
    private final KnowledgeService knowledge;
    private final SearchService search;
    private final ModelLabService modelLab;
    private final PromptPresetStore promptPresets;
    private final TokenizerRegistry tokenizers;
    private final PluginRegistry plugins;
    private final UpdateService updates;
    private final TaskExecutor executor;
    private final List<String> recoveryNotices = new ArrayList<String>();
    private String theme = "dark";
    /** "not configured", or "AES (key from OS vault)" / "AES (key from passphrase)". */
    private final String databaseEncryption;

    private AppState(Path dataDirectoryValue, DatabaseKey key) throws Exception {
        this.dataDirectory = dataDirectoryValue;
        Files.createDirectories(dataDirectory);
        this.workspace = dataDirectory.resolve("workspace");
        Files.createDirectories(workspace);
        this.database = new Database(dataDirectory, key);
        this.databaseEncryption = prepareEncryption(key);
        database.migrate();
        this.settings = new SettingRepository(database);
        this.conversationRepository = new ConversationRepository(database);
        this.projects = new ProjectRepository(database);
        this.accountRepository = new AccountRepository(database);
        this.attachments = new AttachmentStore(dataDirectory.resolve("attachments"), database);
        Path backupsDirectory = dataDirectory.resolve("backups");
        this.backups = createBackups(key);
        // Why: a crash can leave a half-written backup folder that must not count as usable.
        this.backups.recover(backupsDirectory);
        this.backupScheduler = new BackupScheduler(this.backups, settings, backupsDirectory);
        this.agentStore = new AgentRepository(database);
        this.credentials = CredentialStoreFactory.create(
            dataDirectory.resolve("credentials"), settings);
        this.providers = new ProviderService(accountRepository, credentials);
        this.permissions = createPermissions(dataDirectory, settings);
        this.tools = buildTools(workspace);
        com.tetherolide.mcp.http.CredentialTokenSource tokenSource =
            new com.tetherolide.mcp.http.CredentialTokenSource(credentials);
        this.mcp = new McpManager(dataDirectory.resolve("mcp-servers.json"), tools, tokenSource);
        mcp.start();
        this.harnesses = createHarnesses();
        this.agents = new AgentCoordinator(agentStore, cacheMetrics);
        // Mark state and record events only; startup must never wait on a model call.
        this.agents.recoverInterruptedRuns(new RecoveryNoticeHandler());
        this.conversations = new ConversationService(conversationRepository);
        this.diagnostics = new Diagnostics(database, agents, cacheMetrics);
        com.tetherolide.diagnostics.CrashReporter.installUncaughtHandler(
            new com.tetherolide.diagnostics.CrashReporter(dataDirectory));
        this.knowledge = new KnowledgeService(new KnowledgeRepository(database));
        this.search = new SearchService(database);
        this.modelLab = new ModelLabService(providers);
        this.promptPresets = new PromptPresetStore(dataDirectory.resolve("prompt-presets.json"));
        this.tokenizers = new TokenizerRegistry(null,
            settings.get("tokenizer.local.path", ""),
            settings.get("tokenizer.local.family", ""));
        this.plugins = createPlugins(dataDirectory);
        plugins.setTokenSource(tokenSource);
        loadPlugins();
        // Construct only: a check is user-initiated so startup stays local and fast.
        this.updates = new UpdateService(settings, UpdateService.currentVersion());
        this.executor = RuntimeProfile.detect().createExecutor();
        diagnostics.setSources(new LocalDiagnosticsSources());
        this.theme = settings.get("theme", "dark");
        this.backupScheduler.start();
    }

    private HarnessRegistry createHarnesses() {
        HarnessRegistry registry = new HarnessRegistry(
            settings.get("harness.codex.executable", ""),
            settings.get("harness.opencode.url", ""),
            settings.get("harness.claude.executable", ""),
            settings.get("harness.acp.executable", ""));
        // External harnesses are separate trust domains; Tetherolide still enforces its policy.
        registry.configurePolicy(
            new com.tetherolide.harness.EngineHarnessPermissionGate(permissions),
            new com.tetherolide.harness.HarnessResourceMonitor(null));
        return registry;
    }

    private BackupService createBackups(DatabaseKey key) {
        DatabaseKey backupKey = key == null ? null
                : DatabaseKeyProvider.forLocalVault(this.dataDirectory).resolveBackupKey();
        return new BackupService(this.database,
                this.dataDirectory.resolve("attachments"), backupKey);
    }

    private static DefaultPermissionEngine createPermissions(Path dataDirectory,
            SettingRepository settings) throws java.io.IOException {
        DefaultPermissionEngine engine = new DefaultPermissionEngine(
            new AuditLog(dataDirectory.resolve("audit")));
        engine.replaceUserRules(com.tetherolide.policy.UserRuleStore.decode(
            settings.get(com.tetherolide.policy.UserRuleStore.SETTINGS_KEY, "")));
        return engine;
    }

    private PluginRegistry createPlugins(Path directory) {
        return new PluginRegistry(directory.resolve("plugins"),
            new com.tetherolide.plugin.PluginTrustStore(directory.resolve("plugin-trust.json")),
            "true".equalsIgnoreCase(settings.get("plugin.allowUnsigned", "false")));
    }

    private void loadPlugins() {
        try {
            this.plugins.loadDirectory();
            this.plugins.registerTools(this.tools);
        } catch (java.io.IOException error) {
            this.settings.put("plugin.load.error", error.getMessage());
        }
    }

    public static AppState create(Path dataDirectory) throws Exception {
        DatabaseKeyProvider provider = DatabaseKeyProvider.forLocalVault(dataDirectory);
        DatabaseKey key = provider.resolve();
        if (key == null && provider.requiresPassphrase()) {
            throw new IllegalStateException("The database is encrypted and its key is unavailable. "
                    + "Unlock the OS credential vault or set -D"
                    + DatabaseKeyProvider.PASSPHRASE_PROPERTY + " / "
                    + DatabaseKeyProvider.PASSPHRASE_ENV + ".");
        }
        return new AppState(dataDirectory, key);
    }

    /** Opens the application with an already checked key, for example from the password dialog. */
    public static AppState create(Path dataDirectory, DatabaseKey key) throws Exception {
        return new AppState(dataDirectory, key);
    }

    /**
     * Opens the encrypted file once and writes the marker before migrations run.
     * H2 rejects CIPHER=AES on a plaintext file, so a successful connection proves
     * the file is encrypted; a crash after this point still leaves a consistent
     * marker-plus-encrypted-database pair.
     */
    private String prepareEncryption(DatabaseKey key) throws java.sql.SQLException {
        if (key == null) {
            return "not configured";
        }
        java.sql.Connection connection = this.database.connection();
        connection.close();
        if (!DatabaseEncryption.exists(this.dataDirectory)) {
            DatabaseEncryption.write(this.dataDirectory, key.reference(), key.keyId());
        }
        return "AES (key from " + key.source() + ")";
    }

    /** One-line encryption status for the Data and Diagnostics views; never the key. */
    public String databaseEncryptionStatus() {
        return this.databaseEncryption;
    }

    public static Path defaultDataDirectory() {
        Path preferred = AppDataLocation.detect().resolve();
        String override = System.getProperty(AppDataLocation.OVERRIDE_PROPERTY);
        if (override != null && override.length() > 0) {
            return preferred;
        }
        // why: keep an existing installation's data working after the location change.
        Path legacy = Paths.get(System.getProperty("user.home"), ".tetherolide");
        if (!Files.exists(preferred) && Files.exists(legacy)) {
            return legacy;
        }
        return preferred;
    }

    private SimpleToolRegistry buildTools(Path root) {
        SimpleToolRegistry registry = new SimpleToolRegistry();
        NativeTools.registerAll(registry, root);
        return registry;
    }

    public Path getDataDirectory() {
        return dataDirectory;
    }

    public Path getWorkspace() {
        return workspace;
    }

    public Database getDatabase() {
        return database;
    }

    public SettingRepository getSettings() {
        return settings;
    }

    public ProjectRepository getProjects() {
        return projects;
    }

    public AttachmentStore getAttachments() {
        return attachments;
    }

    public ProviderService getProviders() {
        return providers;
    }

    public DefaultPermissionEngine getPermissions() {
        return permissions;
    }

    public ToolRegistry getTools() {
        return tools;
    }

    public McpManager getMcp() {
        return mcp;
    }

    /** Fresh native tools rooted at the given folder; MCP and plugin tools are shared. */
    public ToolRegistry toolsFor(String path) {
        Path root = this.workspace;
        if (path != null && path.trim().length() > 0) {
            root = Paths.get(path).toAbsolutePath().normalize();
            if (!Files.isDirectory(root)) {
                throw new IllegalArgumentException("Workspace is not a directory: " + root);
            }
        }
        SimpleToolRegistry scoped = buildTools(root);
        List<Tool> registered = this.tools.all();
        for (int index = 0; index < registered.size(); index++) {
            Tool tool = registered.get(index);
            if (!(tool instanceof ToolBase)) {
                scoped.register(tool);
            }
        }
        return scoped;
    }

    public HarnessRegistry getHarnesses() {
        return harnesses;
    }

    public KnowledgeService getKnowledge() {
        return knowledge;
    }

    public SearchService getSearch() {
        return search;
    }

    public ModelLabService getModelLab() {
        return modelLab;
    }

    public PromptPresetStore getPromptPresets() {
        return promptPresets;
    }

    public TokenizerRegistry getTokenizers() {
        return tokenizers;
    }

    public PluginRegistry getPlugins() {
        return plugins;
    }

    public TaskExecutor getExecutor() {
        return executor;
    }

    public UpdateService getUpdates() {
        return updates;
    }

    public ConversationExporter getConversationExporter() {
        return new ConversationExporter(database);
    }

    public ConversationBrancher getConversationBrancher() {
        return new ConversationBrancher(database);
    }

    public ConversationFlags getConversationFlags() {
        return new ConversationFlags(database);
    }

    public BackupService getBackups() {
        return backups;
    }

    public BackupScheduler getBackupScheduler() {
        return backupScheduler;
    }

    public CacheMetrics getCacheMetrics() {
        return cacheMetrics;
    }

    public AgentCoordinator getAgents() {
        return agents;
    }

    public List<String> getRecoveryNotices() {
        return new ArrayList<String>(recoveryNotices);
    }

    public ConversationService getConversations() {
        return conversations;
    }

    public Diagnostics getDiagnostics() {
        return diagnostics;
    }

    public String getTheme() {
        return theme;
    }

    public void setTheme(String value) {
        this.theme = value;
        settings.put("theme", value);
    }

    private class RecoveryNoticeHandler implements AgentCoordinator.RecoveryHandler {

        public void onRecovered(AgentRun run, Checkpoint checkpoint) {
            long sequence = checkpoint == null ? 0L : checkpoint.getSequence();
            recoveryNotices.add("Recovered run " + run.getId() + " at checkpoint "
                + sequence + "; paused for manual resume.");
        }

        public void onSkipped(AgentRun run, String reason) {
            recoveryNotices.add("Skipped run " + run.getId() + ": " + reason);
        }
    }

    private class LocalDiagnosticsSources
            implements com.tetherolide.diagnostics.DiagnosticsSources {

        private int cachedAccountCount;
        private long accountCountReadAt;
        private boolean hasAccountCount;
        private int cachedModelCount;
        private long modelCountReadAt;
        private boolean hasModelCount;
        private long cachedStorageBytes;
        private long storageReadAt;
        private boolean hasStorageBytes;

        public int activeStreamCount() {
            return modelLab.activeCount();
        }

        public synchronized int providerAccountCount() {
            long now = System.currentTimeMillis();
            if (hasAccountCount && now - accountCountReadAt < SOURCE_CACHE_MILLIS) {
                return cachedAccountCount;
            }
            int measured = providers.listAccounts().size();
            cachedAccountCount = measured;
            accountCountReadAt = now;
            hasAccountCount = true;
            return measured;
        }

        public synchronized int discoveredModelCount() {
            long now = System.currentTimeMillis();
            if (hasModelCount && now - modelCountReadAt < SOURCE_CACHE_MILLIS) {
                return cachedModelCount;
            }
            List<com.tetherolide.domain.ProviderAccount> all = providers.listAccounts();
            int total = 0;
            for (int index = 0; index < all.size(); index++) {
                total += providers.models(all.get(index).getId()).size();
            }
            cachedModelCount = total;
            modelCountReadAt = now;
            hasModelCount = true;
            return total;
        }

        public int pluginCount() {
            return plugins.getDescriptors().size();
        }

        public int registeredToolCount() {
            return tools.all().size();
        }

        public synchronized long storageBytes() {
            long now = System.currentTimeMillis();
            if (hasStorageBytes && now - storageReadAt < SOURCE_CACHE_MILLIS) {
                return cachedStorageBytes;
            }
            long measured = directorySize(dataDirectory);
            cachedStorageBytes = measured;
            storageReadAt = now;
            hasStorageBytes = true;
            return measured;
        }

        public int pluginRegisteredCount() {
            int total = 0;
            List<com.tetherolide.plugin.PluginDescriptor> all = plugins.getDescriptors();
            for (int index = 0; index < all.size(); index++) {
                if (all.get(index).getStatus() == com.tetherolide.plugin.PluginDescriptor.Status.REGISTERED) {
                    total++;
                }
            }
            return total;
        }

        public int pluginStartedCount() {
            int total = 0;
            List<com.tetherolide.plugin.PluginDescriptor> all = plugins.getDescriptors();
            for (int index = 0; index < all.size(); index++) {
                if (plugins.getProcess(all.get(index).getManifest().getId()) != null) {
                    total++;
                }
            }
            return total;
        }

        public int pluginFailedCount() {
            int total = 0;
            List<com.tetherolide.plugin.PluginDescriptor> all = plugins.getDescriptors();
            for (int index = 0; index < all.size(); index++) {
                com.tetherolide.plugin.PluginDescriptor.Status status = all.get(index).getStatus();
                if (status == com.tetherolide.plugin.PluginDescriptor.Status.START_FAILED
                        || status == com.tetherolide.plugin.PluginDescriptor.Status.INTEGRITY_FAILED) {
                    total++;
                }
            }
            return total;
        }

        public String searchIndexStatus() {
            return search.indexStatus();
        }

        public long searchDocumentCount() {
            return search.indexedDocumentCount();
        }

        public String databaseEncryptionStatus() {
            return AppState.this.databaseEncryptionStatus();
        }

        public int schemaVersionCount() {
            java.sql.Connection connection = null;
            try {
                connection = database.connection();
                java.sql.Statement statement = connection.createStatement();
                try {
                    java.sql.ResultSet rows = statement.executeQuery(
                        "SELECT COUNT(*) FROM schema_version");
                    if (rows.next()) {
                        return rows.getInt(1);
                    }
                } finally {
                    statement.close();
                }
            } catch (Exception error) {
                return 0;
            } finally {
                if (connection != null) {
                    try {
                        connection.close();
                    } catch (Exception ignored) {
                        diagnostics.recordError("Could not close a diagnostics connection");
                    }
                }
            }
            return 0;
        }

        private long directorySize(Path root) {
            if (root == null || !java.nio.file.Files.isDirectory(root)) {
                return 0L;
            }
            SizeVisitor visitor = new SizeVisitor();
            try {
                java.nio.file.Files.walkFileTree(root, visitor);
            } catch (java.io.IOException error) {
                return visitor.total();
            }
            return visitor.total();
        }
    }

    private static class SizeVisitor extends java.nio.file.SimpleFileVisitor<Path> {

        private long bytes;

        @Override
        public java.nio.file.FileVisitResult visitFile(Path file,
                java.nio.file.attribute.BasicFileAttributes attributes) {
            if (attributes.isRegularFile()) {
                bytes += attributes.size();
            }
            return java.nio.file.FileVisitResult.CONTINUE;
        }

        long total() {
            return bytes;
        }
    }

    public void close() {
        backupScheduler.shutdown();
        agents.shutdown();
        executor.shutdown();
        modelLab.close();
        mcp.stop();
        harnesses.close();
        plugins.stopAll();
        database.close();
    }
}
