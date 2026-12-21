package com.tetherolide.ui.models;

import com.tetherolide.domain.ProviderAccount;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * Inspector behavior for the Models workspace: the details scroll area, the
 * add/import panel and the manual-entry selection.
 */
final class ModelInspectorController {

    private final ModelsView view;

    ModelInspectorController(ModelsView viewValue) {
        this.view = viewValue;
    }

    ScrollPane detailsScroll() {
        ScrollPane scroll = new ScrollPane(view.detailArea);
        scroll.getStyleClass().add("page-scroll");
        scroll.setFitToWidth(true);
        scroll.setId("models-detail-scroll");
        return scroll;
    }

    VBox inspectorContent() {
        VBox accountBox = new VBox(4,
            view.fieldLabel("Provider account", view.manualAccountChoice),
            view.manualAccountChoice);
        VBox idBox = new VBox(4, view.fieldLabel("Model identifier", view.manualModelId),
            view.manualModelId);
        VBox nameBox = new VBox(4, view.fieldLabel("Display name", view.manualDisplayName),
            view.manualDisplayName);
        HBox.setHgrow(idBox, Priority.ALWAYS);
        HBox.setHgrow(nameBox, Priority.ALWAYS);
        StackRow manualRow = view.row(8, accountBox, idBox, nameBox, view.addManualButton);
        StackRow importRow = view.row(8, view.importCatalogButton, view.applyMetadataButton);
        return new VBox(8, manualRow.node(), view.manualStatus, importRow.node());
    }

    ProviderAccount selectedManualAccount() {
        int index = view.manualAccountChoice.getSelectionModel().getSelectedIndex();
        if (index < 0 || index >= view.accounts.size()) {
            // why: nothing valid is selected in the manual account choice.
            return null;
        }
        return view.accounts.get(index);
    }
}
