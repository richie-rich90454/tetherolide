package com.tetherolide.ui.edit;

import com.tetherolide.agent.AgentBudget;
import com.tetherolide.agent.AgentCoordinator;
import com.tetherolide.agent.AgentListener;
import com.tetherolide.agent.AgentRequest;
import com.tetherolide.agent.ApprovalHandler;
import com.tetherolide.app.AppState;
import com.tetherolide.domain.AgentEvent;
import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.policy.PermissionRequest;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Edit environment driving the independent native agent harness. */
public class EditView {

    private final AppState state;
    private final TextField workspace = new TextField();
    private final TextArea task = new TextArea();
    private final ComboBox<String> modelBox = new ComboBox<String>();
    private final ArrayList<ProviderAccount> accounts = new ArrayList<ProviderAccount>();
    private final ObservableList<String> eventTexts = FXCollections.observableArrayList();
    private final ListView<String> events = new ListView<String>(eventTexts);
    private final Label approvalText = new Label("No pending approval");
    private final Button allowButton = new Button("Allow once");
    private final Button denyButton = new Button("Deny");
    private final Label stateLabel = new Label("Idle");
    private final UiApprovalHandler approvals = new UiApprovalHandler();
    private volatile UUID runId;

    public EditView(AppState stateValue) {
        this.state = stateValue;
        workspace.setText(state.getWorkspace().toString());
        task.setPromptText("Describe the change you want the native agent to make.");
        allowButton.setOnAction(new AllowHandler());
        denyButton.setOnAction(new DenyHandler());
        allowButton.setDisable(true);
        denyButton.setDisable(true);
        refreshModels();
    }

    public Parent root() {
        BorderPane root = new BorderPane();
        HBox top = new HBox(8, new Label("Workspace"), workspace, new Label("Model"),
            modelBox, button("Run agent", new RunHandler()),
            button("Cancel", new CancelHandler()));
        HBox.setHgrow(workspace, Priority.ALWAYS);
        top.setPadding(new Insets(12));
        VBox left = new VBox(8, new Label("Task"), task, new Label("Status"), stateLabel);
        VBox.setVgrow(task, Priority.ALWAYS);
        left.setPadding(new Insets(0, 12, 12, 12));
        HBox approval = new HBox(8, approvalText, allowButton, denyButton);
        approval.setPadding(new Insets(8, 12, 8, 12));
        VBox right = new VBox(8, new Label("Execution events"), events, approval);
        VBox.setVgrow(events, Priority.ALWAYS);
        right.setPadding(new Insets(12, 12, 12, 0));
        root.setTop(top);
        root.setLeft(left);
        root.setCenter(right);
        return root;
    }

    private Button button(String text, javafx.event.EventHandler<javafx.event.ActionEvent> handler) {
        Button button = new Button(text);
        button.setOnAction(handler);
        return button;
    }

    private void refreshModels() {
        accounts.clear();
        accounts.addAll(state.getProviders().listAccounts());
        ObservableList<String> ids = FXCollections.observableArrayList();
        for (int index = 0; index < accounts.size(); index++) {
            List<com.tetherolide.domain.ModelDescriptor> models =
                state.getProviders().models(accounts.get(index).getId());
            for (int position = 0; position < models.size(); position++) {
                ids.add(models.get(position).getId());
            }
        }
        modelBox.setItems(ids);
        if (ids.size() > 0) {
            modelBox.getSelectionModel().select(0);
        }
    }

    private void run() {
        if (runId != null && state.getAgents().activeCount() > 0) {
            stateLabel.setText("An agent is already running");
            return;
        }
        ProviderAccount account = accounts.size() > 0 ? accounts.get(0) : null;
        String model = modelBox.getSelectionModel().getSelectedItem();
        if (account == null || model == null) {
            stateLabel.setText("Configure a provider and discover models first");
            return;
        }
        AgentRequest request = new AgentRequest();
        request.setTask(task.getText());
        request.setWorkspace(workspace.getText());
        request.setAccount(account);
        request.setModelId(model);
        request.setAdapter(state.getProviders().adapter(account));
        request.setTools(state.getTools());
        request.setPermissions(state.getPermissions());
        request.setApprovals(approvals);
        request.setBudget(new AgentBudget());
        eventTexts.clear();
        runId = state.getAgents().submit(request, new UiAgentListener());
        stateLabel.setText("Run " + runId + " queued");
    }

    private void post(String text) {
        eventTexts.add(text);
        if (eventTexts.size() > 500) {
            eventTexts.remove(0, eventTexts.size() - 500);
        }
    }

    private class RunHandler implements javafx.event.EventHandler<javafx.event.ActionEvent> {
        public void handle(javafx.event.ActionEvent event) {
            refreshModels();
            run();
        }
    }

    private class CancelHandler implements javafx.event.EventHandler<javafx.event.ActionEvent> {
        public void handle(javafx.event.ActionEvent event) {
            if (runId != null) {
                state.getAgents().cancel(runId);
                stateLabel.setText("Cancellation requested");
            }
        }
    }

    private class AllowHandler implements javafx.event.EventHandler<javafx.event.ActionEvent> {
        public void handle(javafx.event.ActionEvent event) {
            approvals.allow();
        }
    }

    private class DenyHandler implements javafx.event.EventHandler<javafx.event.ActionEvent> {
        public void handle(javafx.event.ActionEvent event) {
            approvals.deny();
        }
    }

    private class UiAgentListener implements AgentListener {
        public void onEvent(final AgentEvent event) {
            Platform.runLater(new PostEvent(event.getEventType() + ": " + event.getPayloadJson()));
        }
        public void onState(final AgentRun run) {
            Platform.runLater(new PostState(run.getState().name()));
        }
        public void onOutput(final String text) {
            Platform.runLater(new PostEvent("answer: " + text));
        }
        public void onComplete(final AgentRun run) {
            Platform.runLater(new PostState("Completed " + run.getId()));
        }
        public void onError(final String message) {
            Platform.runLater(new PostState("Error: " + message));
        }
    }

    private class PostEvent implements Runnable {
        private final String text;
        PostEvent(String value) {
            this.text = value;
        }
        public void run() {
            post(text);
        }
    }

    private class PostState implements Runnable {
        private final String text;
        PostState(String value) {
            this.text = value;
        }
        public void run() {
            stateLabel.setText(text);
        }
    }

    private class UiApprovalHandler implements ApprovalHandler {
        private final Object lock = new Object();
        private volatile CountDownLatch latch;
        private volatile boolean result;

        public boolean approve(PermissionRequest request) {
            synchronized (lock) {
                latch = new CountDownLatch(1);
                result = false;
            }
            Platform.runLater(new ShowApproval(request));
            try {
                latch.await(120, TimeUnit.SECONDS);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            }
            Platform.runLater(new HideApproval());
            return result;
        }

        void allow() {
            finish(true);
        }

        void deny() {
            finish(false);
        }

        private void finish(boolean value) {
            synchronized (lock) {
                result = value;
                CountDownLatch current = latch;
                if (current != null) {
                    current.countDown();
                }
            }
        }
    }

    private class ShowApproval implements Runnable {
        private final PermissionRequest request;
        ShowApproval(PermissionRequest value) {
            this.request = value;
        }
        public void run() {
            approvalText.setText("Allow " + request.getOperation() + " on "
                + (request.getPath().length() > 0 ? request.getPath() : request.getCommand()));
            allowButton.setDisable(false);
            denyButton.setDisable(false);
        }
    }

    private class HideApproval implements Runnable {
        public void run() {
            approvalText.setText("No pending approval");
            allowButton.setDisable(true);
            denyButton.setDisable(true);
        }
    }
}
