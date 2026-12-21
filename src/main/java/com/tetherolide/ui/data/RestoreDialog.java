package com.tetherolide.ui.data;

import com.tetherolide.app.AppState;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.theme.ThemeManager;
import java.io.File;
import java.nio.file.Path;
import java.util.Optional;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.Window;

/** Confirmed restore form; the target is chosen here and the word gates the button. */
final class RestoreDialog {

    private static final String CONFIRM_WORD = "RESTORE";

    private final Path backupDirectory;
    private final AppState state;
    private final Window owner;
    private final TextField targetField = new TextField();
    private final TextField confirmField = new TextField();
    private Node restoreNode;
    private Path target;

    RestoreDialog(Path backup, AppState stateValue, Window ownerValue) {
        this.backupDirectory = backup;
        this.state = stateValue;
        this.owner = ownerValue;
    }

    Path show() {
        Dialog<ButtonType> dialog = new Dialog<ButtonType>();
        ThemeManager.install(dialog, state);
        dialog.initOwner(owner);
        dialog.setTitle("Restore backup");
        dialog.setHeaderText("Restore into a separate, empty folder");
        ButtonType restoreType = new ButtonType("Restore", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL, restoreType);

        targetField.setEditable(false);
        targetField.setPromptText("Choose a restore target folder");
        targetField.setAccessibleText("Restore target folder");
        confirmField.setPromptText("Type RESTORE to confirm");
        confirmField.setAccessibleText("Restore confirmation word");
        confirmField.textProperty().addListener(new ConfirmListener());

        Label warning = Ui.muted("The target folder is replaced by the restored data. "
            + "If it already exists it must be empty; anything inside it is removed. "
            + "This cannot be undone.");
        warning.setWrapText(true);
        Button chooseTarget = Ui.button("Choose target folder", "subtle-button",
            new ChooseTargetHandler());
        restoreNode = dialog.getDialogPane().lookupButton(restoreType);
        restoreNode.setDisable(true);

        Label confirmation = new Label("Confirmation");
        confirmation.setLabelFor(confirmField);
        VBox content = new VBox(8, warning, targetField, chooseTarget,
            confirmation, confirmField,
            Ui.status("Source: " + backupDirectory));
        dialog.getDialogPane().setContent(content);
        Optional<ButtonType> answer = dialog.showAndWait();
        if (answer.isPresent() && answer.get() == restoreType) {
            return target;
        }
        // why: the dialog was cancelled, so there is no target to restore into.
        return null;
    }

    private void updateRestoreState() {
        if (restoreNode != null) {
            restoreNode.setDisable(target == null
                || !CONFIRM_WORD.equals(confirmField.getText()));
        }
    }

    private final class ChooseTargetHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            DirectoryChooser chooser = new DirectoryChooser();
            chooser.setTitle("Choose restore target folder");
            chooser.setInitialDirectory(state.getDataDirectory().toFile());
            File chosen = chooser.showDialog(owner);
            if (chosen == null) {
                return;
            }
            target = chosen.toPath().toAbsolutePath().normalize();
            targetField.setText(target.toString());
            updateRestoreState();
        }
    }

    private final class ConfirmListener implements ChangeListener<String> {
        public void changed(ObservableValue<? extends String> source, String oldText,
                String newText) {
            updateRestoreState();
        }
    }
}
