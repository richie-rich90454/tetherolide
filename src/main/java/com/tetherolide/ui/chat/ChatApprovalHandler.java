package com.tetherolide.ui.chat;

import com.tetherolide.agent.ApprovalHandler;
import com.tetherolide.app.AppState;
import com.tetherolide.policy.PermissionRequest;
import com.tetherolide.ui.theme.ThemeManager;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Alert.AlertType;
import javafx.scene.control.ButtonBar.ButtonData;
import javafx.stage.Window;

/** Shows a themed, explicit one-time approval prompt for Chat tool execution. */
public final class ChatApprovalHandler implements ApprovalHandler {

    /** User-facing message when nobody answers the approval prompt in time. */
    public static final String TIMEOUT_MESSAGE = "Approval timed out; action denied.";

    private static final long APPROVAL_TIMEOUT_SECONDS = 120L;

    private final AppState state;
    private final AtomicBoolean cancelled;
    private volatile TimeoutNotice notice;
    private volatile Window owner;

    public ChatApprovalHandler(AppState stateValue, AtomicBoolean cancelledValue) {
        this.state = stateValue;
        this.cancelled = cancelledValue;
    }

    /** The chat window that should own the approval prompt. */
    public void setOwner(Window value) {
        this.owner = value;
    }

    /** Receives the timeout message so the owning view can surface it. */
    public void setNotice(TimeoutNotice value) {
        this.notice = value;
    }

    /** True when the wait ended because time ran out rather than a cancel. */
    static boolean timedOut(long remainingNanos, boolean cancelledValue) {
        return remainingNanos <= 0L && !cancelledValue;
    }

    public boolean approve(PermissionRequest request) {
        ApprovalPrompt prompt = new ApprovalPrompt(request);
        Platform.runLater(prompt);
        long remaining = TimeUnit.SECONDS.toNanos(APPROVAL_TIMEOUT_SECONDS);
        long interval = TimeUnit.MILLISECONDS.toNanos(250L);
        boolean expired = false;
        try {
            while (remaining > 0L && !cancelled.get()) {
                long wait = Math.min(interval, remaining);
                if (prompt.finished.await(wait, TimeUnit.NANOSECONDS)) {
                    return prompt.approved;
                }
                remaining -= wait;
            }
            expired = timedOut(remaining, cancelled.get());
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        }
        prompt.dismiss();
        if (expired) {
            TimeoutNotice target = this.notice;
            if (target != null) {
                target.approvalTimedOut();
            }
        }
        return false;
    }

    /** Callback for a timeout; the denial itself always stands. */
    public interface TimeoutNotice {
        void approvalTimedOut();
    }

    private String detail(PermissionRequest request) {
        StringBuilder text = new StringBuilder();
        text.append("Tool: ").append(clip(request.getTool(), 120));
        text.append("\nOperation: ").append(clip(request.getOperation(), 80));
        String workspace = request.getWorkspace();
        if (workspace != null && workspace.length() > 0) {
            text.append("\nWorkspace: ").append(clip(workspace, 500));
        }
        String path = request.getPath();
        if (path != null && path.length() > 0) {
            text.append("\nPath: ").append(clip(path, 500));
        }
        String command = request.getCommand();
        if (command != null && command.length() > 0) {
            text.append("\nCommand: ").append(clip(command, 700));
        }
        String destination = request.getNetworkDestination();
        if (destination != null && destination.length() > 0) {
            text.append("\nDestination: ").append(clip(destination, 500));
        }
        if (request.isDestructive()) {
            text.append("\nThis action may replace or remove data.");
        }
        text.append("\n\nThe model cannot approve this action. Allow it once?");
        return text.toString();
    }

    private String clip(String value, int limit) {
        if (value == null || value.length() == 0) {
            return "(not supplied)";
        }
        if (value.length() <= limit) {
            return value;
        }
        return value.substring(0, limit) + "…";
    }

    private final class ApprovalPrompt implements Runnable {

        private final PermissionRequest request;
        private final CountDownLatch finished = new CountDownLatch(1);
        private volatile Alert alert;
        private volatile boolean approved;
        private volatile boolean dismissed;

        ApprovalPrompt(PermissionRequest value) {
            this.request = value;
        }

        public void run() {
            if (dismissed || cancelled.get()) {
                finished.countDown();
                return;
            }
            Alert dialog = new Alert(AlertType.CONFIRMATION);
            alert = dialog;
            ThemeManager.install(dialog, state);
            Window ownerWindow = owner;
            if (ownerWindow != null) {
                dialog.initOwner(ownerWindow);
            }
            dialog.setTitle("Tool approval");
            dialog.setHeaderText("Allow this model-requested action?");
            dialog.setContentText(detail(request));
            ButtonType allow = new ButtonType("Allow once", ButtonData.OK_DONE);
            ButtonType deny = new ButtonType("Deny", ButtonData.CANCEL_CLOSE);
            dialog.getButtonTypes().setAll(allow, deny);
            Optional<ButtonType> selected = dialog.showAndWait();
            approved = !dismissed && !cancelled.get()
                && selected.isPresent() && selected.get() == allow;
            finished.countDown();
        }

        void dismiss() {
            dismissed = true;
            Alert dialog = alert;
            if (dialog != null) {
                Platform.runLater(new ClosePrompt(dialog));
            }
        }
    }

    private static final class ClosePrompt implements Runnable {

        private final Alert dialog;

        ClosePrompt(Alert value) {
            this.dialog = value;
        }

        public void run() {
            dialog.close();
        }
    }
}
