package com.tetherolide.ui.agents;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Source-level guards for the resume action on persisted agent runs. */
public final class AgentsResumeWiringTest {

    @Test
    public void resumeButtonIsGatedBySelectedResumableRun() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/agents/AgentsView.java");
        Assertions.assertTrue(source.contains("new ResumeHandler()"));
        Assertions.assertTrue(source.contains("FocusSupport.install(resumeButton"));
        Assertions.assertTrue(source.contains(
            "new ToolBar(refreshButton, resumeButton, cancelButton,"));
        Assertions.assertTrue(source.contains(
            "selectedItemProperty().addListener(new SelectionListener())"));
        Assertions.assertTrue(source.contains(
            "boolean canResume = !busy && isResumable(selected)"));
        Assertions.assertTrue(source.contains("resumeButton.setDisable(!canResume)"));
        Assertions.assertTrue(source.contains(
            "boolean canCancel = !busy && isCancellable(selected)"));
        Assertions.assertTrue(source.contains("cancelButton.setDisable(!canCancel)"));
        Assertions.assertTrue(source.contains("refreshButton.setDisable(busy)"));
        Assertions.assertTrue(source.contains("resuming = true;"));
        Assertions.assertTrue(source.contains(
            "value == AgentState.PAUSED || value == AgentState.WAITING_FOR_APPROVAL"));
        Assertions.assertTrue(source.contains(
            "|| value == AgentState.CANCELLED || value == AgentState.FAILED"));
    }

    @Test
    public void resumeBuildsFullRequestAndRunsOnBoundedWorker() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/agents/AgentsView.java");
        Assertions.assertTrue(source.contains(
            "state.getExecutor().submit(new ResumeTask(runId, selected))"));
        Assertions.assertTrue(source.contains("AgentRequest request = buildRequest(this.run)"));
        Assertions.assertTrue(source.contains(
            "state.getAgents().resume(this.runId, request, new ResumeListener())"));
        Assertions.assertTrue(source.contains("request.setTask(run.getTask())"));
        Assertions.assertTrue(source.contains("request.setWorkspace(run.getWorkspace())"));
        Assertions.assertTrue(source.contains("findAccount(run.getProviderAccountId())"));
        Assertions.assertTrue(source.contains("request.setModelId(run.getModelId())"));
        Assertions.assertTrue(source.contains(
            "request.setAdapter(state.getProviders().adapter(account))"));
        Assertions.assertTrue(source.contains("state.toolsFor(run.getWorkspace())"));
        Assertions.assertTrue(source.contains("request.setTools(scoped)"));
        Assertions.assertTrue(source.contains("request.setTokenizers(state.getTokenizers())"));
        Assertions.assertTrue(source.contains("request.setPermissions(state.getPermissions())"));
        Assertions.assertTrue(source.contains("request.setApprovals(new DenyApprovals())"));
        Assertions.assertTrue(source.contains("request.setBudget(new AgentBudget())"));
        Assertions.assertTrue(source.contains("Platform.runLater(new ResumeFailed("));
        Assertions.assertTrue(source.contains("Platform.runLater(new ResumeProgress(run))"));
        Assertions.assertTrue(source.contains("Platform.runLater(new ResumeSucceeded(run))"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
