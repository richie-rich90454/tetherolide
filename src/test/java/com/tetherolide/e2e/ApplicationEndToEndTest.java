package com.tetherolide.e2e;

import com.sun.net.httpserver.HttpServer;
import com.tetherolide.agent.AgentBudget;
import com.tetherolide.agent.AgentExecutionTask;
import com.tetherolide.agent.AgentJson;
import com.tetherolide.agent.AgentRequest;
import com.tetherolide.agent.ApprovalHandler;
import com.tetherolide.app.AppState;
import com.tetherolide.context.ContextBuilder;
import com.tetherolide.context.ContextSnapshot;
import com.tetherolide.conversation.ConversationService;
import com.tetherolide.conversation.advanced.ConversationExporter;
import com.tetherolide.domain.AgentEvent;
import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.AgentState;
import com.tetherolide.domain.Attachment;
import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.Checkpoint;
import com.tetherolide.domain.Conversation;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.knowledge.KnowledgeItem;
import com.tetherolide.policy.AuditLog;
import com.tetherolide.policy.PermissionDecision;
import com.tetherolide.policy.PermissionOutcome;
import com.tetherolide.policy.PermissionRequest;
import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.InferenceRequest;
import com.tetherolide.provider.RequestMessage;
import com.tetherolide.search.SearchHit;
import com.tetherolide.search.SearchQuery;
import com.tetherolide.storage.AgentRepository;
import com.tetherolide.storage.AttachmentStore;
import com.tetherolide.storage.BackupService;
import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.storage.Database;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** One bounded flow that exercises the real services of the assembled application. */
public class ApplicationEndToEndTest {

    private static final String FAKE_KEY = "sk-e2e-fixture-7f3a91c4c1";
    private static final String STREAM_TOKEN = "harborlight";
    private static final String KNOWLEDGE_TOKEN = "seabird";
    private static final String AGENT_CONTENT = "Agent wrote this integration note.";

    @TempDir
    Path tempDirectory;

    private HttpServer server;
    private AppState state;
    private Database restored;
    private FixtureOpenAiHandler fixture;
    private ProviderAccount account;
    private String endpoint;
    private Path dataDirectory;
    private Conversation conversation;
    private ChatMessage userMessage;
    private ChatMessage assistantMessage;
    private ConversationService reloadedService;
    private Attachment storedAttachment;
    private byte[] attachmentPayload;
    private AgentRun agentRun;
    private String agentToolCall;
    private Path writtenFile;
    private int toolResultsBefore;

    @Test
    public void assembledApplicationWorksEndToEndWithoutNetworkOrUi() throws Exception {
        try {
            startApplication();
            verifyProviderCatalog();
            verifyStreamingTurn();
            verifyStoredConversation();

            verifyKnowledgeBranchAndExport();

            verifyAttachments();
            verifyPermissionsAndAudit();

            verifyAgentRun();
            verifyAgentReplay();

            verifyBackupAndRestore();
            verifyProviderErrors();
        } finally {
            if (restored != null) {
                restored.close();
            }
            if (state != null) {
                state.close();
            }
            if (server != null) {
                server.stop(0);
            }
        }
    }

    private void startApplication() throws Exception {
        fixture = new FixtureOpenAiHandler();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/models", fixture);
        server.createContext("/v1/chat/completions", fixture);
        server.setExecutor(null);
        server.start();
        endpoint = "http://127.0.0.1:" + server.getAddress().getPort();

        dataDirectory = tempDirectory.resolve("app-data");
        Files.createDirectories(dataDirectory);
        state = AppState.create(dataDirectory);
        assertCoreServices(state);
    }

    private void verifyProviderCatalog() throws Exception {
        account = state.getProviders().addAccount(
            "openai", "Local fixture", endpoint, FAKE_KEY);
        assertAccountStoredWithoutPlaintext(state.getDatabase(), dataDirectory, account);

        int savedModels = state.getProviders().discover(account.getId());
        Assertions.assertTrue(savedModels >= 2, "local model discovery saved no catalog");
        List<ModelDescriptor> models = state.getProviders().models(account.getId());
        Assertions.assertEquals(savedModels, models.size());
        ModelDescriptor discovered = findModel(models, FixtureOpenAiHandler.MODEL_ID);
        Assertions.assertNotNull(discovered, "discovered model was not persisted");
        Assertions.assertTrue(discovered.getMetadataJson().contains("fixture_vendor"));
        Assertions.assertTrue(discovered.getCapabilities().isTools());
        Assertions.assertEquals(128000L, discovered.getContextWindow());
    }

    private void verifyStreamingTurn() throws Exception {
        conversation = state.getConversations().create("E2E chat", "chat");
        userMessage = state.getConversations().append(conversation.getId(), "user",
            "Why does " + STREAM_TOKEN + " rise at dawn?");
        ContextBuilder builder = new ContextBuilder(state.getTokenizers(),
            FixtureOpenAiHandler.MODEL_ID);
        List<ChatMessage> history = state.getConversations().messages(
            conversation.getId(), 20, 0L);
        ContextSnapshot snapshot = builder.build("Stable system instructions",
            "Workspace instructions", "", null, null, history, 4096);
        InferenceRequest request = new InferenceRequest();
        request.setAccount(account);
        request.setModelId(FixtureOpenAiHandler.MODEL_ID);
        request.setBaseUrl(endpoint);
        request.setSystemInstruction(snapshot.getPrefix());
        for (int index = 0; index < snapshot.getMessages().size(); index++) {
            String rendered = snapshot.getMessages().get(index);
            String role = rendered.startsWith("assistant: ") ? "assistant" : "user";
            request.getMessages().add(new RequestMessage(role,
                rendered.substring(rendered.indexOf(':') + 2)));
        }
        request.setStreaming(true);
        request.setTemperature(0.0);
        request.setMaxTokens(128);
        RecordingStreamListener stream = new RecordingStreamListener();
        InferenceHandle handle = state.getProviders().execute(request, stream);
        Assertions.assertTrue(stream.await(5), "streaming response did not settle");
        Assertions.assertTrue(handle.isDone());
        Assertions.assertTrue(stream.isComplete());
        Assertions.assertEquals(3, stream.getDeltaChunks());
        Assertions.assertEquals(1, stream.getUsageChunks());
        Assertions.assertEquals(FixtureOpenAiHandler.STREAMED_TEXT, stream.getText());
        Assertions.assertEquals("stop", stream.getFinishReason());
        Assertions.assertNotNull(stream.getUsage());
        Assertions.assertEquals(FixtureOpenAiHandler.CACHED_TOKENS,
            stream.getUsage().getCachedTokens());
        // The chat view owns this aggregation in the running application; no UI here.
        state.getCacheMetrics().record(stream.getUsage());
        Assertions.assertEquals(1L, state.getCacheMetrics().getRequests());
        Assertions.assertEquals(FixtureOpenAiHandler.CACHED_TOKENS,
            state.getCacheMetrics().getCachedTokens());
        Assertions.assertEquals(6L, state.getCacheMetrics().getCompletionTokens());
        assistantMessage = state.getConversations().append(
            conversation.getId(), "assistant", stream.getText());
    }

    private void verifyStoredConversation() throws Exception {
        reloadedService = new ConversationService(
            new ConversationRepository(state.getDatabase()));
        List<ChatMessage> reloadedMessages = reloadedService.messages(
            conversation.getId(), 10, 0L);
        Assertions.assertEquals(2, reloadedMessages.size());
        Assertions.assertEquals(1L, reloadedMessages.get(0).getSequence());
        Assertions.assertEquals(2L, reloadedMessages.get(1).getSequence());
        Assertions.assertEquals("user", reloadedMessages.get(0).getRole());
        Assertions.assertEquals("assistant", reloadedMessages.get(1).getRole());
        Assertions.assertEquals(userMessage.getText(), reloadedMessages.get(0).getText());
        Assertions.assertEquals(FixtureOpenAiHandler.STREAMED_TEXT,
            reloadedMessages.get(1).getText());
    }

    private void verifyKnowledgeBranchAndExport() throws Exception {
        SearchQuery messageQuery = new SearchQuery();
        messageQuery.setText(STREAM_TOKEN);
        messageQuery.setLimit(20);
        List<SearchHit> hits = state.getSearch().search(messageQuery);
        Assertions.assertTrue(containsMessage(hits, userMessage.getId()),
            "indexed search did not find the stored message token");

        KnowledgeItem knowledge = state.getKnowledge().add("Fixture notes", "text",
            "e2e-case", "The " + KNOWLEDGE_TOKEN + " follows the tide at dawn.",
            new ArrayList<String>());
        List<KnowledgeItem> knowledgeHits = state.getKnowledge().search(
            KNOWLEDGE_TOKEN, 10, 0);
        Assertions.assertTrue(containsKnowledge(knowledgeHits, knowledge.getId()),
            "knowledge search did not find the indexed token");

        UUID branchId = state.getConversationBrancher().branch(
            conversation.getId(), userMessage.getId(), "E2E branch");
        List<ChatMessage> branchMessages = reloadedService.messages(branchId, 10, 0L);
        Assertions.assertEquals(1, branchMessages.size());
        Assertions.assertEquals(userMessage.getText(), branchMessages.get(0).getText());
        verifyImport();
    }

    private void verifyImport() throws Exception {
        ConversationExporter exporter = state.getConversationExporter();
        String exported = exporter.export(conversation.getId());
        UUID importedFirst = exporter.importConversation(exported);
        UUID importedAgain = exporter.importConversation(exported);
        Assertions.assertEquals(importedFirst, importedAgain, "import was not idempotent");
        Assertions.assertEquals(2, reloadedService.messages(importedFirst, 10, 0L).size());
        SearchQuery importedQuery = new SearchQuery();
        importedQuery.setText(STREAM_TOKEN);
        importedQuery.setLimit(50);
        List<SearchHit> importedHits = state.getSearch().search(importedQuery);
        Assertions.assertTrue(containsConversation(importedHits, importedFirst),
            "imported conversation was not indexed for search");
    }

    private void verifyAttachments() throws Exception {
        attachmentPayload = "attachment-bytes-for-e2e".getBytes(StandardCharsets.UTF_8);
        Path originalAttachment = tempDirectory.resolve("attachment-original.txt");
        Path duplicateAttachment = tempDirectory.resolve("attachment-duplicate.txt");
        Files.write(originalAttachment, attachmentPayload);
        Files.write(duplicateAttachment, attachmentPayload);
        storedAttachment = state.getAttachments().store(
            originalAttachment, "original.txt", "text/plain");
        Attachment duplicate = state.getAttachments().store(
            duplicateAttachment, "duplicate.txt", "text/plain");
        Assertions.assertEquals(storedAttachment.getId(), duplicate.getId(),
            "SHA-256 dedup failed");
        Assertions.assertEquals(storedAttachment.getSha256(), duplicate.getSha256());
        Assertions.assertEquals(1,
            countAttachment(state.getAttachments().list(), storedAttachment.getId()));
        Path opened = state.getAttachments().open(storedAttachment.getId());
        Assertions.assertNotNull(opened);
        Assertions.assertArrayEquals(attachmentPayload, Files.readAllBytes(opened));
        state.getAttachments().addReference(assistantMessage.getId(), storedAttachment.getId());
        Assertions.assertTrue(hasReference(state.getDatabase(),
            assistantMessage.getId(), storedAttachment.getId()),
            "message reference was not stored");
    }

    private void verifyPermissionsAndAudit() throws Exception {
        AuditLog audit = new AuditLog(dataDirectory.resolve("audit"));
        PermissionRequest outside = new PermissionRequest();
        outside.setWorkspace(state.getWorkspace().toString());
        outside.setTool("write_file");
        outside.setOperation("write");
        outside.setPath(tempDirectory.resolve("outside-target.txt").toString());
        outside.setCommand("echo " + FAKE_KEY);
        outside.setOutsideWorkspace(true);
        PermissionDecision decision = state.getPermissions().evaluate(outside);
        Assertions.assertEquals(PermissionOutcome.DENY, decision.getOutcome());
        state.getPermissions().record(outside, decision);
        Assertions.assertTrue(audit.verify(), "audit hash chain is invalid");
        String auditText = new String(Files.readAllBytes(dataDirectory.resolve("audit")
            .resolve(AuditLog.DEFAULT_FILE_NAME)), StandardCharsets.UTF_8);
        Assertions.assertFalse(auditText.contains(FAKE_KEY), "audit leaked the credential");
    }

    private void verifyAgentRun() throws Exception {
        AgentRepository agentStore = new AgentRepository(state.getDatabase());
        String arguments = "{\"path\":\"agent-note.txt\",\"content\":\""
            + AGENT_CONTENT + "\"}";
        agentToolCall = "{\"name\":\"write_file\",\"arguments\":"
            + AgentJson.quote(arguments) + "}";
        ToolCallAgentAdapter adapter = new ToolCallAgentAdapter(
            FixtureOpenAiHandler.MODEL_ID, agentToolCall);
        AgentRequest agentRequest = buildAgentRequest(state, account, adapter);
        RecordingAgentListener agentListener = new RecordingAgentListener();
        AgentExecutionTask agentTask = new AgentExecutionTask(
            agentRequest, agentStore, agentListener, state.getCacheMetrics());
        agentTask.run();
        agentRun = agentTask.getRun();
        Assertions.assertNotNull(agentRun);
        Assertions.assertEquals(AgentState.COMPLETED, agentRun.getState(),
            "agent failed: " + agentListener.getError());
        Assertions.assertTrue(agentListener.isComplete());
        Assertions.assertNotNull(agentRun.getCheckpointId());
        Checkpoint persistedCheckpoint = agentStore.loadLatestCheckpoint(agentRun.getId());
        Assertions.assertNotNull(persistedCheckpoint);
        Assertions.assertFalse(persistedCheckpoint.getIdempotencyKey().isEmpty());
        writtenFile = state.getWorkspace().resolve("agent-note.txt");
        Assertions.assertTrue(Files.exists(writtenFile), "agent tool did not write the file");
        Assertions.assertEquals(AGENT_CONTENT,
            new String(Files.readAllBytes(writtenFile), StandardCharsets.UTF_8));
        List<AgentEvent> events = agentStore.loadEvents(agentRun.getId());
        Assertions.assertTrue(hasEventType(events, "permission"));
        Assertions.assertTrue(hasEventType(events, "tool_result"));
        Assertions.assertTrue(hasEventType(events, "checkpoint"));
        Assertions.assertTrue(hasEventType(events, "completed"));
        toolResultsBefore = countEventType(events, "tool_result");
        Assertions.assertTrue(adapter.getInvocations() >= 2, "agent did not iterate twice");
    }

    private void verifyAgentReplay() throws Exception {
        AgentRepository agentStore = new AgentRepository(state.getDatabase());
        Files.write(writtenFile, "sentinel".getBytes(StandardCharsets.UTF_8));
        AgentRun replayRun = agentStore.loadRun(agentRun.getId());
        replayRun.setState(AgentState.CREATED);
        agentStore.saveRun(replayRun);
        AgentRequest replayRequest = buildAgentRequest(state, account,
            new ToolCallAgentAdapter(FixtureOpenAiHandler.MODEL_ID, agentToolCall));
        replayRequest.setResumeRun(replayRun);
        AgentBudget replayBudget = new AgentBudget();
        replayBudget.setMaxIterations(2);
        replayBudget.setTimeoutSeconds(10);
        replayRequest.setBudget(replayBudget);
        AgentExecutionTask replayTask = new AgentExecutionTask(replayRequest, agentStore,
            new RecordingAgentListener(), state.getCacheMetrics());
        replayTask.run();
        Assertions.assertEquals(toolResultsBefore, countEventType(
            agentStore.loadEvents(agentRun.getId()), "tool_result"),
            "tool was executed again on replay of the same idempotency key");
        Assertions.assertEquals("sentinel",
            new String(Files.readAllBytes(writtenFile), StandardCharsets.UTF_8));
    }

    private void verifyBackupAndRestore() throws Exception {
        BackupService backups = state.getBackups();
        Path backupDirectory = backups.backup(tempDirectory.resolve("backups"));
        backups.verify(backupDirectory);
        Path restoreTarget = tempDirectory.resolve("restored-data");
        backups.restore(backupDirectory, restoreTarget);
        restored = new Database(restoreTarget);
        ConversationService restoredConversations = new ConversationService(
            new ConversationRepository(restored));
        List<ChatMessage> restoredMessages = restoredConversations.messages(
            conversation.getId(), 10, 0L);
        Assertions.assertEquals(2, restoredMessages.size());
        Assertions.assertEquals(FixtureOpenAiHandler.STREAMED_TEXT,
            restoredMessages.get(1).getText());
        AttachmentStore restoredAttachments = new AttachmentStore(
            restoreTarget.resolve("attachments"), restored);
        Path restoredOpened = restoredAttachments.open(storedAttachment.getId());
        Assertions.assertNotNull(restoredOpened);
        Assertions.assertArrayEquals(attachmentPayload, Files.readAllBytes(restoredOpened));
        verifyTamperedManifestRejected(backups, backupDirectory);
    }

    private void verifyTamperedManifestRejected(BackupService backups, Path backupDirectory)
            throws Exception {
        Path manifest = backupDirectory.resolve("manifest.txt");
        String[] manifestLines = new String(Files.readAllBytes(manifest),
            StandardCharsets.UTF_8).split("\n");
        StringBuilder tampered = new StringBuilder();
        for (int index = 0; index < manifestLines.length; index++) {
            if (index == 0) {
                tampered.append(zeros(64)).append("  database.sql\n");
            } else {
                tampered.append(manifestLines[index]).append('\n');
            }
        }
        Files.write(manifest, tampered.toString().getBytes(StandardCharsets.UTF_8));
        Path tamperedTarget = tempDirectory.resolve("tampered-data");
        boolean rejected = false;
        try {
            backups.restore(backupDirectory, tamperedTarget);
        } catch (IllegalStateException expected) {
            rejected = true;
        }
        Assertions.assertTrue(rejected, "tampered manifest was accepted");
        Assertions.assertFalse(Files.exists(tamperedTarget),
            "restore wrote to the target before verification");
    }

    private void verifyProviderErrors() throws Exception {
        InferenceRequest failing = new InferenceRequest();
        failing.setAccount(account);
        failing.setModelId(FixtureOpenAiHandler.ERROR_MODEL_ID);
        failing.setBaseUrl(endpoint);
        failing.setStreaming(true);
        failing.setTemperature(0.0);
        failing.setMaxTokens(32);
        RecordingStreamListener errorListener = new RecordingStreamListener();
        state.getProviders().execute(failing, errorListener);
        Assertions.assertTrue(errorListener.await(5), "error response did not settle");
        Assertions.assertFalse(errorListener.isComplete());
        String errorText = errorListener.getError();
        Assertions.assertTrue(errorText.length() > 0);
        Assertions.assertTrue(errorText.contains("429"));
        Assertions.assertFalse(errorText.contains(FAKE_KEY));
        Assertions.assertFalse(errorText.contains("Authorization"));
        Assertions.assertFalse(errorText.contains("Bearer"));
        Assertions.assertEquals("Bearer " + FAKE_KEY, fixture.authorization);
    }

    private static void assertCoreServices(AppState state) {
        Assertions.assertTrue(state.getProviders().profiles().size() >= 30,
            "built-in provider profiles are incomplete");
        Assertions.assertNotNull(state.getDatabase());
        Assertions.assertNotNull(state.getConversations());
        Assertions.assertNotNull(state.getProviders());
        Assertions.assertNotNull(state.getPermissions());
        Assertions.assertNotNull(state.getTools());
        Assertions.assertNotNull(state.getKnowledge());
        Assertions.assertNotNull(state.getSearch());
        Assertions.assertNotNull(state.getCacheMetrics());
        Assertions.assertNotNull(state.getAgents());
        Assertions.assertNotNull(state.getAttachments());
        Assertions.assertNotNull(state.getTokenizers());
        Assertions.assertNotNull(state.getSettings());
        Assertions.assertNotNull(state.getConversationExporter());
        Assertions.assertNotNull(state.getConversationBrancher());
        Assertions.assertNotNull(state.getBackups());
        Assertions.assertTrue(Files.isDirectory(state.getWorkspace()));
    }

    private static void assertAccountStoredWithoutPlaintext(Database database,
            Path dataDirectory, ProviderAccount account) throws Exception {
        Connection connection = database.connection();
        try {
            PreparedStatement statement = connection.prepareStatement(
                "SELECT provider_id, display_name, auth_type, endpoint, credential_ref, "
                + "metadata_json FROM provider_accounts WHERE display_name = ?");
            try {
                statement.setString(1, account.getDisplayName());
                ResultSet result = statement.executeQuery();
                Assertions.assertTrue(result.next(), "provider account row is missing");
                StringBuilder row = new StringBuilder();
                row.append(result.getString("provider_id")).append('|')
                    .append(result.getString("auth_type")).append('|')
                    .append(result.getString("endpoint")).append('|')
                    .append(result.getString("credential_ref")).append('|')
                    .append(result.getString("metadata_json"));
                Assertions.assertEquals(account.getCredentialRef(),
                    result.getString("credential_ref"));
                Assertions.assertFalse(row.toString().contains(FAKE_KEY),
                    "plaintext credential in provider_accounts");
            } finally {
                statement.close();
            }
        } finally {
            connection.close();
        }
        int files = 0;
        DirectoryStream<Path> stream = Files.newDirectoryStream(
            dataDirectory.resolve("credentials"));
        try {
            for (Path file : stream) {
                if (Files.isRegularFile(file)) {
                    files++;
                    Assertions.assertFalse(containsBytes(Files.readAllBytes(file), FAKE_KEY),
                        "plaintext credential in credential store file");
                }
            }
        } finally {
            stream.close();
        }
        Assertions.assertTrue(files > 0, "no credential files were written");
    }

    private static ModelDescriptor findModel(List<ModelDescriptor> models, String id) {
        for (int index = 0; index < models.size(); index++) {
            if (id.equals(models.get(index).getId())) {
                return models.get(index);
            }
        }
        return null;
    }

    private static boolean containsMessage(List<SearchHit> hits, UUID messageId) {
        for (int index = 0; index < hits.size(); index++) {
            if (messageId.equals(hits.get(index).getMessageId())) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsConversation(List<SearchHit> hits, UUID conversationId) {
        for (int index = 0; index < hits.size(); index++) {
            if (conversationId.equals(hits.get(index).getConversationId())) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsKnowledge(List<KnowledgeItem> items, UUID id) {
        for (int index = 0; index < items.size(); index++) {
            if (id.equals(items.get(index).getId())) {
                return true;
            }
        }
        return false;
    }

    private static int countAttachment(List<Attachment> attachments, UUID id) {
        int count = 0;
        for (int index = 0; index < attachments.size(); index++) {
            if (id.equals(attachments.get(index).getId())) {
                count++;
            }
        }
        return count;
    }

    private static boolean hasEventType(List<AgentEvent> events, String type) {
        return countEventType(events, type) > 0;
    }

    private static int countEventType(List<AgentEvent> events, String type) {
        int count = 0;
        for (int index = 0; index < events.size(); index++) {
            if (type.equals(events.get(index).getEventType())) {
                count++;
            }
        }
        return count;
    }

    private static boolean containsBytes(byte[] bytes, String text) {
        byte[] needle = text.getBytes(StandardCharsets.UTF_8);
        for (int start = 0; start + needle.length <= bytes.length; start++) {
            boolean match = true;
            for (int offset = 0; offset < needle.length; offset++) {
                if (bytes[start + offset] != needle[offset]) {
                    match = false;
                    break;
                }
            }
            if (match) {
                return true;
            }
        }
        return false;
    }

    private static byte[] uuidBytes(UUID value) {
        ByteBuffer buffer = ByteBuffer.allocate(16);
        buffer.putLong(value.getMostSignificantBits());
        buffer.putLong(value.getLeastSignificantBits());
        return buffer.array();
    }

    private static boolean hasReference(Database database, UUID messageId, UUID attachmentId)
            throws Exception {
        Connection connection = database.connection();
        PreparedStatement statement = null;
        try {
            statement = connection.prepareStatement(
                "SELECT 1 FROM message_attachments WHERE message_id = ? AND attachment_id = ?");
            statement.setBytes(1, uuidBytes(messageId));
            statement.setBytes(2, uuidBytes(attachmentId));
            ResultSet result = statement.executeQuery();
            return result.next();
        } finally {
            if (statement != null) {
                statement.close();
            }
            connection.close();
        }
    }

    private static String zeros(int count) {
        StringBuilder value = new StringBuilder();
        for (int index = 0; index < count; index++) {
            value.append('0');
        }
        return value.toString();
    }

    private static AgentRequest buildAgentRequest(AppState state, ProviderAccount account,
            ToolCallAgentAdapter adapter) {
        AgentRequest request = new AgentRequest();
        request.setTask("Write the integration note");
        request.setWorkspace(state.getWorkspace().toString());
        request.setAccount(account);
        request.setModelId(FixtureOpenAiHandler.MODEL_ID);
        request.setAdapter(adapter);
        request.setTools(state.getTools());
        request.setPermissions(state.getPermissions());
        request.setApprovals(new AlwaysApprove());
        request.setTokenizers(state.getTokenizers());
        AgentBudget budget = new AgentBudget();
        budget.setMaxIterations(2);
        budget.setTimeoutSeconds(10);
        budget.setMaxToolCalls(2);
        budget.setMaxOutputTokens(256);
        request.setBudget(budget);
        return request;
    }

    private static final class AlwaysApprove implements ApprovalHandler {

        public boolean approve(PermissionRequest request) {
            return true;
        }
    }
}
