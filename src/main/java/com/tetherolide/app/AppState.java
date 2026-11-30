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
import com.tetherolide.domain.Ids;
import com.tetherolide.harness.HarnessRegistry;
import com.tetherolide.knowledge.KnowledgeRepository;
import com.tetherolide.knowledge.KnowledgeService;
import com.tetherolide.lab.ModelLabService;
import com.tetherolide.lab.PromptPresetStore;
import com.tetherolide.mcp.McpManager;
import com.tetherolide.platform.RuntimeProfile;
import com.tetherolide.platform.TaskExecutor;
import com.tetherolide.plugin.PluginRegistry;
import com.tetherolide.policy.DefaultPermissionEngine;
import com.tetherolide.search.SearchService;
import com.tetherolide.token.adapters.TokenizerRegistry;
import com.tetherolide.policy.AuditLog;
import com.tetherolide.security.CredentialStore;
import com.tetherolide.security.EncryptedCredentialStore;
import com.tetherolide.storage.AccountRepository;
import com.tetherolide.storage.AgentRepository;
import com.tetherolide.storage.AttachmentStore;
import com.tetherolide.storage.BackupService;
import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.storage.Database;
import com.tetherolide.storage.ProjectRepository;
import com.tetherolide.storage.SettingRepository;
import com.tetherolide.tool.DeleteFileTool;
import com.tetherolide.tool.GitTool;
import com.tetherolide.tool.ListDirectoryTool;
import com.tetherolide.tool.MoveFileTool;
import com.tetherolide.tool.ReadFileTool;
import com.tetherolide.tool.ReplaceInFileTool;
import com.tetherolide.tool.SearchFilesTool;
import com.tetherolide.tool.SimpleToolRegistry;
import com.tetherolide.tool.TerminalTool;
import com.tetherolide.tool.ToolRegistry;
import com.tetherolide.tool.WriteFileTool;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/** Composition root: owns every long-lived service and its lifecycle. */
public class AppState {

    private final Path dataDirectory;
    private final Path workspace;
    private final Database database;
    private final SettingRepository settings;
    private final ConversationRepository conversationRepository;
    private final ProjectRepository projects;
    private final AccountRepository accountRepository;
    private final AttachmentStore attachments;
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
    private final TaskExecutor executor;
    private final List<String> recoveryNotices = new ArrayList<String>();
    private String theme = "dark";

    private AppState(Path dataDirectoryValue) throws Exception {
        this.dataDirectory = dataDirectoryValue;
        Files.createDirectories(dataDirectory);
        this.workspace = dataDirectory.resolve("workspace");
        Files.createDirectories(workspace);
        this.database = new Database(dataDirectory);
        database.migrate();
        this.settings = new SettingRepository(database);
        this.conversationRepository = new ConversationRepository(database);
        this.projects = new ProjectRepository(database);
        this.accountRepository = new AccountRepository(database);
        this.attachments = new AttachmentStore(dataDirectory.resolve("attachments"), database);
        this.agentStore = new AgentRepository(database);
        String password = settings.get("credential.password", "");
        if (password.length() == 0) {
            password = Ids.newId().toString() + Ids.newId().toString();
            settings.put("credential.password", password);
        }
        this.credentials = new EncryptedCredentialStore(dataDirectory.resolve("credentials"),
            password.toCharArray());
        this.providers = new ProviderService(accountRepository, credentials);
        this.permissions = new DefaultPermissionEngine(
            new AuditLog(dataDirectory.resolve("audit")));
        this.tools = buildTools(workspace);
        this.mcp = new McpManager(dataDirectory.resolve("mcp-servers.json"), tools);
        mcp.start();
        this.harnesses = new HarnessRegistry(
            settings.get("harness.codex.executable", ""),
            settings.get("harness.opencode.url", ""),
            settings.get("harness.claude.executable", ""),
            settings.get("harness.acp.executable", ""));
        this.agents = new AgentCoordinator(agentStore, cacheMetrics);
        // Mark state and record events only; startup must never wait on a model call.
        this.agents.recoverInterruptedRuns(new RecoveryNoticeHandler());
        this.conversations = new ConversationService(conversationRepository);
        this.diagnostics = new Diagnostics(database, agents, cacheMetrics);
        this.knowledge = new KnowledgeService(new KnowledgeRepository(database));
        this.search = new SearchService(database);
        this.modelLab = new ModelLabService(providers);
        this.promptPresets = new PromptPresetStore(dataDirectory.resolve("prompt-presets.json"));
        this.tokenizers = new TokenizerRegistry(null);
        this.plugins = new PluginRegistry(dataDirectory.resolve("plugins"));
        try {
            plugins.loadDirectory();
        } catch (java.io.IOException error) {
            settings.put("plugin.load.error", error.getMessage());
        }
        this.executor = RuntimeProfile.detect().createExecutor();
        this.theme = settings.get("theme", "dark");
    }

    public static AppState create(Path dataDirectory) throws Exception {
        return new AppState(dataDirectory);
    }

    public static Path defaultDataDirectory() {
        String override = System.getProperty("tetherolide.data.dir");
        if (override != null && override.length() > 0) {
            return Paths.get(override);
        }
        return Paths.get(System.getProperty("user.home"), ".tetherolide");
    }

    private ToolRegistry buildTools(Path root) {
        SimpleToolRegistry registry = new SimpleToolRegistry();
        registry.register(new ReadFileTool(root));
        registry.register(new WriteFileTool(root));
        registry.register(new ReplaceInFileTool(root));
        registry.register(new MoveFileTool(root));
        registry.register(new DeleteFileTool(root));
        registry.register(new ListDirectoryTool(root));
        registry.register(new SearchFilesTool(root));
        registry.register(new TerminalTool(root));
        registry.register(new GitTool(root));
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
        return new BackupService(database);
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

    public void close() {
        agents.shutdown();
        executor.shutdown();
        modelLab.close();
        mcp.stop();
        plugins.stopAll();
        database.close();
    }
}
