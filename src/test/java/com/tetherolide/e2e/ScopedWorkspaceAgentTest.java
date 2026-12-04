package com.tetherolide.e2e;

import com.tetherolide.agent.AgentBudget;
import com.tetherolide.agent.AgentExecutionTask;
import com.tetherolide.agent.AgentJson;
import com.tetherolide.agent.AgentRequest;
import com.tetherolide.agent.ApprovalHandler;
import com.tetherolide.app.AppState;
import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.AgentState;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.policy.PermissionRequest;
import com.tetherolide.storage.AgentRepository;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** An agent given scoped tools writes into the chosen project, not the app workspace. */
public final class ScopedWorkspaceAgentTest {

    @TempDir
    Path temp;

    @Test
    public void agentToolCallOperatesOnExternalWorkspace() throws Exception {
        AppState state = null;
        try {
            state = AppState.create(this.temp.resolve("app-data"));
            Path external = Files.createDirectories(this.temp.resolve("project"));
            ProviderAccount account = state.getProviders().addAccount(
                "openai", "Local fixture", "http://127.0.0.1:1/v1", "sk-scoped-fixture");

            String arguments = "{\"path\":\"agent-note.txt\",\"content\":\"scoped agent note\"}";
            String toolCall = "{\"name\":\"write_file\",\"arguments\":"
                + AgentJson.quote(arguments) + "}";
            ToolCallAgentAdapter adapter = new ToolCallAgentAdapter(
                FixtureOpenAiHandler.MODEL_ID, toolCall);

            AgentRequest request = new AgentRequest();
            request.setTask("Write a note in the external project");
            request.setWorkspace(external.toString());
            request.setAccount(account);
            request.setModelId(FixtureOpenAiHandler.MODEL_ID);
            request.setAdapter(adapter);
            request.setTools(state.toolsFor(request.getWorkspace()));
            request.setPermissions(state.getPermissions());
            request.setApprovals(new AlwaysApprove());
            request.setTokenizers(state.getTokenizers());
            AgentBudget budget = new AgentBudget();
            budget.setMaxIterations(2);
            budget.setTimeoutSeconds(10);
            budget.setMaxToolCalls(2);
            budget.setMaxOutputTokens(256);
            request.setBudget(budget);

            RecordingAgentListener listener = new RecordingAgentListener();
            AgentExecutionTask task = new AgentExecutionTask(request,
                new AgentRepository(state.getDatabase()), listener, state.getCacheMetrics());
            task.run();

            AgentRun run = task.getRun();
            Assertions.assertNotNull(run);
            Assertions.assertEquals(AgentState.COMPLETED, run.getState(), listener.getError());
            Path written = external.resolve("agent-note.txt");
            Assertions.assertTrue(Files.exists(written),
                "agent did not write into the scoped workspace");
            Assertions.assertEquals("scoped agent note",
                new String(Files.readAllBytes(written), StandardCharsets.UTF_8));
            Assertions.assertFalse(Files.exists(state.getWorkspace().resolve("agent-note.txt")),
                "agent wrote into the default workspace");
        } finally {
            if (state != null) {
                state.close();
            }
        }
    }

    private static final class AlwaysApprove implements ApprovalHandler {

        public boolean approve(PermissionRequest request) {
            return true;
        }
    }
}
