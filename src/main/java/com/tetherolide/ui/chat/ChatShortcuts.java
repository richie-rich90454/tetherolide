package com.tetherolide.ui.chat;

import com.tetherolide.ui.accessibility.Shortcuts;
import com.tetherolide.ui.components.Ui;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;

/**
 * Composer configuration plus the scene-level send/cancel shortcut routing.
 * Extracted from ChatView so the view stays a thin public entry point.
 */
final class ChatShortcuts {

    /** Where keyboard focus sits when a chat-wide shortcut fires. */
    enum ShortcutFocus {
        ELSEWHERE, TEXT_INPUT, COMPOSER
    }

    private final ChatView view;

    ChatShortcuts(ChatView view) {
        this.view = view;
    }

    /** Classifies the focused node so each shortcut can decide whether it acts. */
    static ShortcutFocus classify(Node owner, Node composer) {
        if (owner == composer) {
            return ShortcutFocus.COMPOSER;
        }
        if (owner instanceof TextInputControl) {
            return ShortcutFocus.TEXT_INPUT;
        }
        return ShortcutFocus.ELSEWHERE;
    }

    /** Only the composer accepts Ctrl+Enter; other text fields keep the key. */
    static boolean sendAllowed(ShortcutFocus focus) {
        return focus != ShortcutFocus.TEXT_INPUT;
    }

    /** The composer keeps its own Escape handler. */
    static boolean cancelApplies(ShortcutFocus focus) {
        return focus != ShortcutFocus.COMPOSER;
    }

    private ShortcutFocus focus() {
        Scene scene = view.rootPane == null ? null : view.rootPane.getScene();
        Node owner = scene == null ? null : scene.getFocusOwner();
        return classify(owner, view.composer);
    }

    boolean handleSend() {
        if (!sendAllowed(focus())) {
            return false;
        }
        view.send();
        return true;
    }

    boolean handleCancel() {
        if (!cancelApplies(focus())) {
            return false;
        }
        view.cancel();
        return true;
    }

    void configureComposer() {
        view.composer.getStyleClass().add("composer-input");
        view.composer.setWrapText(true);
        view.composer.setPromptText("Message Tetherolide. "
            + Shortcuts.displayName() + "+Enter sends; Escape stops.");
        view.composer.setAccessibleText("Message composer");
        view.composer.setPrefRowCount(3);
        view.composer.setOnKeyPressed(new ComposerKeyHandler());
        view.accountBox.getSelectionModel().selectedIndexProperty()
            .addListener(new AccountSelectionListener());
        view.accountBox.setAccessibleText("Provider account");
        view.modelBox.getSelectionModel().selectedIndexProperty()
            .addListener(new ModelSelectionListener());
        view.modelBox.setAccessibleText("Model");
        view.workspaceTools.setTooltip(new Tooltip(
            "Allow this model to request native workspace tools. Unknown model support must be enabled here."));
        view.workspaceTools.getStyleClass().add("workspace-tool-toggle");
        view.workspaceTools.setAccessibleText("Enable workspace tools");
        view.workspaceTools.setDisable(true);
        view.presetBox.setPromptText("Preset");
        view.presetBox.setAccessibleText("Prompt preset");
        view.presetBox.getSelectionModel().selectedIndexProperty()
            .addListener(view.new PresetSelectionListener());
        view.templateBox.setPromptText("Template");
        view.templateBox.setAccessibleText("Prompt template");
        view.templateBox.getSelectionModel().selectedIndexProperty()
            .addListener(view.new TemplateSelectionListener());
    }

    private class ComposerKeyHandler implements EventHandler<KeyEvent> {
        public void handle(KeyEvent event) {
            if (event.getCode() == KeyCode.ENTER
                    && (event.isControlDown() || event.isMetaDown())) {
                view.send();
                event.consume();
            } else if (event.getCode() == KeyCode.ESCAPE) {
                view.cancel();
                event.consume();
            }
        }
    }

    private class AccountSelectionListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> source,
                            Number oldValue, Number newValue) {
            if (newValue == null) {
                return;
            }
            int index = newValue.intValue();
            if (index >= 0 && index < view.accountList.size()) {
                view.loadingModels = true;
                view.updateSendAvailability();
                Ui.setStatus(view.statusLine, "Loading models...");
                view.submitBackground(view.new LoadModels(view.accountList.get(index)));
            }
        }
    }

    private class ModelSelectionListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> source,
                            Number oldValue, Number newValue) {
            view.updateToolAvailability();
        }
    }
}
