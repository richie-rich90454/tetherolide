package com.tetherolide.ui.library;

import com.tetherolide.app.AppState;
import com.tetherolide.knowledge.KnowledgeCollection;
import com.tetherolide.knowledge.KnowledgeCollectionRepository;
import com.tetherolide.knowledge.KnowledgeItem;
import com.tetherolide.ui.theme.ThemeManager;
import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.TextInputDialog;
import javafx.stage.Window;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Multi-selection operations on knowledge entries. */
final class LibraryBulk {

    /** Library state the bulk commands read and update. */
    interface Host {
        Window ownerWindow();

        UUID selectedCollection();

        List<KnowledgeCollection> currentCollections();

        void refresh();

        void clearForm();

        void clearKnowledgeSelection();

        void showError(String message);

        void showSuccess(String message);
    }

    private final AppState state;
    private final KnowledgeCollectionRepository collections;
    private final KnowledgeTablePart table;
    private final LibraryBackground background;
    private final LibraryBackground.ErrorSink errors;
    private final Host host;

    LibraryBulk(AppState state, KnowledgeCollectionRepository collections,
                 KnowledgeTablePart table, LibraryBackground background,
                 LibraryBackground.ErrorSink errors, Host host) {
        this.state = state;
        this.collections = collections;
        this.table = table;
        this.background = background;
        this.errors = errors;
        this.host = host;
    }

    private List<UUID> selectedIds(List<KnowledgeItem> selected) {
        ArrayList<UUID> ids = new ArrayList<UUID>();
        for (int index = 0; index < selected.size(); index++) {
            ids.add(selected.get(index).getId());
        }
        return ids;
    }

    private boolean confirm(String title, String header, String text) {
        Alert dialog = new Alert(Alert.AlertType.CONFIRMATION);
        dialog.setTitle(title);
        dialog.setHeaderText(header);
        dialog.setContentText(text);
        dialog.initOwner(host.ownerWindow());
        ThemeManager.install(dialog, state);
        return dialog.showAndWait().orElse(ButtonType.CANCEL).equals(ButtonType.OK);
    }

    void deleteSelected() {
        List<KnowledgeItem> selected = table.selectedItems();
        if (selected.isEmpty()) {
            host.showError("Select one or more entries first.");
            return;
        }
        if (!confirm("Delete entries", "Delete " + selected.size() + " selected entries?",
                "This removes the entries and their search index.")) {
            return;
        }
        final List<UUID> ids = selectedIds(selected);
        background.submit("Deleting entries...", new LibraryBackground.Work() {
            public void run() {
                final int changed = state.getKnowledge().deleteAll(ids);
                collections.invalidate();
                Platform.runLater(new Runnable() {
                    public void run() {
                        host.clearKnowledgeSelection();
                        host.clearForm();
                        host.refresh();
                        host.showSuccess("Deleted " + changed + " of " + ids.size()
                            + " selected entries.");
                    }
                });
            }
        }, errors);
    }

    void archive(final boolean archived) {
        List<KnowledgeItem> selected = table.selectedItems();
        if (selected.isEmpty()) {
            host.showError("Select one or more entries first.");
            return;
        }
        String verb = archived ? "Archive" : "Restore";
        if (!confirm(verb + " entries", verb + " " + selected.size() + " selected entries?",
                archived ? "Archived entries leave the main library view."
                    : "Restored entries return to the main library view.")) {
            return;
        }
        final List<UUID> ids = selectedIds(selected);
        background.submit(verb + " entries...", new LibraryBackground.Work() {
            public void run() {
                final int changed = state.getKnowledge().archiveAll(ids, archived);
                Platform.runLater(new Runnable() {
                    public void run() {
                        host.refresh();
                        host.showSuccess(changed + " of " + ids.size() + " selected entries "
                            + (archived ? "archived." : "restored."));
                    }
                });
            }
        }, errors);
    }

    void tag() {
        List<KnowledgeItem> selected = table.selectedItems();
        if (selected.isEmpty()) {
            host.showError("Select one or more entries first.");
            return;
        }
        TextInputDialog dialog = new TextInputDialog("");
        dialog.setTitle("Add tag");
        dialog.setHeaderText(null);
        dialog.setContentText("Tag for " + selected.size() + " selected entries");
        dialog.initOwner(host.ownerWindow());
        ThemeManager.install(dialog, state);
        String tag = dialog.showAndWait().orElse("").trim();
        if (tag.length() == 0) {
            return;
        }
        final String value = tag;
        final List<UUID> ids = selectedIds(selected);
        background.submit("Tagging entries...", new LibraryBackground.Work() {
            public void run() {
                final int changed = state.getKnowledge().addTagAll(ids, value);
                Platform.runLater(new Runnable() {
                    public void run() {
                        host.refresh();
                        host.showSuccess("Tagged " + changed + " of " + ids.size()
                            + " selected entries with “" + value + "”.");
                    }
                });
            }
        }, errors);
    }

    void addToCollection() {
        List<KnowledgeItem> selected = table.selectedItems();
        if (selected.isEmpty()) {
            host.showError("Select one or more entries first.");
            return;
        }
        final List<KnowledgeCollection> known = host.currentCollections();
        if (known.isEmpty()) {
            host.showError("Create a collection first.");
            return;
        }
        ArrayList<String> names = new ArrayList<String>();
        for (int index = 0; index < known.size(); index++) {
            names.add(known.get(index).getName());
        }
        ChoiceDialog<String> dialog = new ChoiceDialog<String>(names.get(0), names);
        dialog.setTitle("Add to collection");
        dialog.setHeaderText(null);
        dialog.setContentText("Collection");
        dialog.initOwner(host.ownerWindow());
        ThemeManager.install(dialog, state);
        String chosen = dialog.showAndWait().orElse("");
        KnowledgeCollection target = null;
        for (int index = 0; index < known.size(); index++) {
            if (known.get(index).getName().equals(chosen)) {
                target = known.get(index);
                break;
            }
        }
        if (target == null) {
            return;
        }
        final KnowledgeCollection collection = target;
        final List<UUID> ids = selectedIds(selected);
        background.submit("Adding to collection...", new LibraryBackground.Work() {
            public void run() {
                int added = 0;
                for (int index = 0; index < ids.size(); index++) {
                    if (collections.addItem(collection.getId(), ids.get(index))) {
                        added++;
                    }
                }
                final int count = added;
                Platform.runLater(new Runnable() {
                    public void run() {
                        host.refresh();
                        host.showSuccess("Added " + count + " of " + ids.size()
                            + " entries to “" + collection.getName() + "”.");
                    }
                });
            }
        }, errors);
    }

    void removeFromCollection() {
        if (host.selectedCollection() == null) {
            host.showError("Open a collection first.");
            return;
        }
        List<KnowledgeItem> selected = table.selectedItems();
        if (selected.isEmpty()) {
            host.showError("Select one or more entries first.");
            return;
        }
        final UUID collectionId = host.selectedCollection();
        final List<UUID> ids = selectedIds(selected);
        background.submit("Removing from collection...", new LibraryBackground.Work() {
            public void run() {
                int removed = 0;
                for (int index = 0; index < ids.size(); index++) {
                    if (collections.removeItem(collectionId, ids.get(index))) {
                        removed++;
                    }
                }
                final int count = removed;
                Platform.runLater(new Runnable() {
                    public void run() {
                        host.refresh();
                        host.showSuccess("Removed " + count + " of " + ids.size()
                            + " entries from the collection.");
                    }
                });
            }
        }, errors);
    }
}
