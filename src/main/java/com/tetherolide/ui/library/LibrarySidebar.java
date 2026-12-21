package com.tetherolide.ui.library;

import com.tetherolide.app.AppState;
import com.tetherolide.knowledge.KnowledgeCollection;
import com.tetherolide.knowledge.KnowledgeCollectionRepository;
import com.tetherolide.ui.components.AppIcons;
import com.tetherolide.ui.theme.ThemeManager;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.TitledPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Navigation sidebar: library filters, tags and knowledge collections. */
final class LibrarySidebar {

    /** Library state the sidebar filters and collection commands act on. */
    interface Host {
        void applyFilter(String filter, boolean favoriteOnly, boolean archiveOnly, String tag);

        void applyCollectionFilter(KnowledgeCollection collection);

        void refresh();

        void submit(String activity, LibraryBackground.Work work);

        Window ownerWindow();

        String activeFilter();

        String selectedTag();

        UUID selectedCollection();
    }

    private final AppState state;
    private final KnowledgeCollectionRepository collections;
    private final Host host;
    private final VBox libraryNavigation = new VBox(2);
    private final VBox tagNavigation = new VBox(2);
    private final VBox collectionNavigation = new VBox(2);
    private final MenuButton narrowFilterChoice = new MenuButton("Filter");
    private final List<KnowledgeCollection> currentCollections =
        new ArrayList<KnowledgeCollection>();
    private final List<String> currentTags = new ArrayList<String>();
    private final List<Label> collectionCountLabels = new ArrayList<Label>();
    private boolean tagsBuilt;
    private boolean collectionsBuilt;
    private final Label allItemsCount = new Label("");
    private final Label favoritesCount = new Label("");
    private final Label archivedCount = new Label("");
    private Button allItemsNavButton;
    private Button favoritesNavButton;
    private Button archivedNavButton;
    private TitledPane tagsSection;
    private TitledPane collectionsSection;
    private BorderPane container;

    LibrarySidebar(AppState state, KnowledgeCollectionRepository collections, Host host) {
        this.state = state;
        this.collections = collections;
        this.host = host;
        buildButtons();
        buildContainer();
    }

    Parent node() {
        return container;
    }

    MenuButton narrowFilterChoice() {
        return narrowFilterChoice;
    }

    List<KnowledgeCollection> collections() {
        return currentCollections;
    }

    void showFilter(String filter) {
        narrowFilterChoice.setText("All items".equals(filter) ? "Filter" : filter);
    }

    void updateCounts(int items, int favorites, int archived) {
        allItemsCount.setText(Integer.toString(items));
        favoritesCount.setText(Integer.toString(favorites));
        archivedCount.setText(Integer.toString(archived));
    }

    private void buildButtons() {
        allItemsNavButton = navButton("All items", "library", allItemsCount, new Runnable() {
            public void run() {
                host.applyFilter("All items", false, false, null);
            }
        });
        favoritesNavButton = navButton("Favorites", "star", favoritesCount, new Runnable() {
            public void run() {
                host.applyFilter("Favorites", true, false, null);
            }
        });
        archivedNavButton = navButton("Archived", "archive", archivedCount, new Runnable() {
            public void run() {
                host.applyFilter("Archived", false, true, null);
            }
        });
        narrowFilterChoice.getStyleClass().addAll("library-filter-choice", "library-narrow-filter");
    }

    private void buildContainer() {
        libraryNavigation.getChildren().setAll(allItemsNavButton, favoritesNavButton,
            archivedNavButton);
        tagNavigation.getStyleClass().add("library-sidebar-inner");
        tagNavigation.setPadding(new Insets(0, 0, 0, 14));
        collectionNavigation.getStyleClass().add("library-sidebar-inner");
        collectionNavigation.setPadding(new Insets(0, 0, 0, 14));
        tagsSection = section("Tags", tagNavigation);
        collectionsSection = section("Collections", collectionNavigation);
        VBox navBody = new VBox(10, libraryNavigation, tagsSection, collectionsSection);
        navBody.getStyleClass().add("library-sidebar-inner");
        navBody.setPadding(new Insets(0, 8, 8, 0));
        navBody.setMinWidth(184);
        navBody.setPrefWidth(204);
        ScrollPane scroll = new ScrollPane(navBody);
        scroll.setFitToWidth(true);
        scroll.setFitToHeight(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scroll.getStyleClass().add("library-sidebar-scroll");
        scroll.setMinWidth(184);
        scroll.setPrefWidth(204);
        container = new BorderPane();
        container.setCenter(scroll);
        container.getStyleClass().add("library-sidebar");
        container.setMinWidth(184);
        container.setPrefWidth(204);
    }

    private TitledPane section(String title, VBox content) {
        TitledPane pane = new TitledPane(title, content);
        pane.setExpanded(false);
        pane.setAnimated(false);
        return pane;
    }

    private Button navButton(String name, String icon, Label count, final Runnable action) {
        Label caption = new Label(name);
        caption.setTextOverrun(OverrunStyle.ELLIPSIS);
        caption.setMaxWidth(Double.MAX_VALUE);
        caption.setMinWidth(0);
        HBox.setHgrow(caption, Priority.ALWAYS);
        Tooltip.install(caption, new Tooltip(name));
        HBox graphic = new HBox(8, AppIcons.create(icon), caption);
        if (count != null) {
            count.getStyleClass().add("badge");
            graphic.getChildren().add(count);
        }
        graphic.setAlignment(Pos.CENTER_LEFT);
        Button button = new Button();
        button.setGraphic(graphic);
        button.getStyleClass().add("library-nav-item");
        button.setUserData(name);
        button.setAccessibleText(name);
        button.setMaxWidth(Double.MAX_VALUE);
        button.setAlignment(Pos.CENTER_LEFT);
        button.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                action.run();
            }
        });
        return button;
    }

    void updateSelection() {
        markSelected(libraryNavigation);
        markSelected(tagNavigation);
        markSelected(collectionNavigation);
        if (host.selectedTag() != null) {
            tagsSection.setExpanded(true);
        }
        if (host.selectedCollection() != null) {
            collectionsSection.setExpanded(true);
        }
    }

    private void markSelected(VBox group) {
        for (javafx.scene.Node node : group.getChildren()) {
            if (node instanceof Button) {
                Button button = (Button) node;
                button.getStyleClass().remove("active");
                Object key = button.getUserData();
                boolean active;
                if (group == collectionNavigation) {
                    active = host.selectedCollection() != null
                        && host.selectedCollection().toString().equals(key);
                } else {
                    active = key != null && host.activeFilter().equals(key.toString());
                }
                if (active) {
                    button.getStyleClass().add("active");
                }
            }
        }
    }

    void rebuildTags(List<String> tags) {
        narrowFilterChoice.setText("All items".equals(host.activeFilter())
            ? "Filter" : host.activeFilter());
        if (tagsBuilt && tags.equals(currentTags)) {
            updateSelection();
            return;
        }
        tagsBuilt = true;
        currentTags.clear();
        currentTags.addAll(tags);
        ArrayList<javafx.scene.Node> nodes = new ArrayList<javafx.scene.Node>();
        ArrayList<MenuItem> filters = new ArrayList<MenuItem>();
        filters.add(filterItem("All items", "All items", false, false, null));
        filters.add(filterItem("Favorites", "Favorites", true, false, null));
        filters.add(filterItem("Archived", "Archived", false, true, null));
        for (int index = 0; index < tags.size(); index++) {
            final String tag = tags.get(index);
            filters.add(filterItem(tag, tag, false, false, tag));
            Button button = navButton(tag, "tag", null, new Runnable() {
                public void run() {
                    host.applyFilter(tag, false, false, tag);
                }
            });
            nodes.add(button);
        }
        narrowFilterChoice.getItems().setAll(filters);
        tagNavigation.getChildren().setAll(nodes);
        updateSelection();
    }

    void rebuildCollections(List<KnowledgeCollection> list, List<Integer> counts) {
        boolean same = collectionsBuilt && sameCollections(list);
        currentCollections.clear();
        currentCollections.addAll(list);
        if (same) {
            // Only counts can differ, so update the existing labels instead of
            // recreating every button and dropping its focus.
            for (int index = 0; index < collectionCountLabels.size(); index++) {
                int count = index < counts.size() ? counts.get(index).intValue() : 0;
                collectionCountLabels.get(index).setText(Integer.toString(count));
            }
            updateSelection();
            return;
        }
        collectionsBuilt = true;
        collectionCountLabels.clear();
        ArrayList<javafx.scene.Node> nodes = new ArrayList<javafx.scene.Node>();
        nodes.add(navButton("New collection", "plus", null, new Runnable() {
            public void run() {
                createCollection();
            }
        }));
        for (int index = 0; index < list.size(); index++) {
            final KnowledgeCollection collection = list.get(index);
            int count = index < counts.size() ? counts.get(index).intValue() : 0;
            Label countLabel = new Label(Integer.toString(count));
            collectionCountLabels.add(countLabel);
            Button button = navButton(collection.getName(), "folder", countLabel,
                new Runnable() {
                    public void run() {
                        host.applyCollectionFilter(collection);
                    }
                });
            button.setUserData(collection.getId().toString());
            button.setContextMenu(collectionMenu(collection));
            nodes.add(button);
        }
        collectionNavigation.getChildren().setAll(nodes);
        updateSelection();
    }

    private boolean sameCollections(List<KnowledgeCollection> list) {
        if (list.size() != currentCollections.size()) {
            return false;
        }
        for (int index = 0; index < list.size(); index++) {
            KnowledgeCollection next = list.get(index);
            KnowledgeCollection current = currentCollections.get(index);
            if (!next.getId().equals(current.getId())
                    || !next.getName().equals(current.getName())) {
                return false;
            }
        }
        return true;
    }

    private MenuItem filterItem(String label, final String filter, final boolean favoriteOnly,
                                final boolean archiveOnly, final String tag) {
        MenuItem item = new MenuItem(label);
        item.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                host.applyFilter(filter, favoriteOnly, archiveOnly, tag);
            }
        });
        return item;
    }

    private ContextMenu collectionMenu(final KnowledgeCollection collection) {
        MenuItem rename = new MenuItem("Rename collection");
        rename.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                renameCollection(collection);
            }
        });
        MenuItem delete = new MenuItem("Delete collection");
        delete.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                deleteCollection(collection);
            }
        });
        return new ContextMenu(rename, delete);
    }

    private void createCollection() {
        String name = promptCollectionName("New collection", "Name the collection", "");
        if (name == null) {
            return;
        }
        final String value = name;
        host.submit("Creating collection...", new LibraryBackground.Work() {
            public void run() {
                collections.create(value);
                Platform.runLater(new Runnable() {
                    public void run() {
                        host.refresh();
                    }
                });
            }
        });
    }

    private void renameCollection(final KnowledgeCollection collection) {
        String name = promptCollectionName("Rename collection", "New name",
            collection.getName());
        if (name == null) {
            return;
        }
        final String value = name;
        host.submit("Renaming collection...", new LibraryBackground.Work() {
            public void run() {
                collections.rename(collection.getId(), value);
                Platform.runLater(new Runnable() {
                    public void run() {
                        host.refresh();
                    }
                });
            }
        });
    }

    private void deleteCollection(final KnowledgeCollection collection) {
        javafx.scene.control.Alert confirm =
            new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Delete collection");
        confirm.setHeaderText("Delete “" + collection.getName() + "”?");
        confirm.setContentText("The entries stay in the library; only the collection is removed.");
        confirm.initOwner(host.ownerWindow());
        ThemeManager.install(confirm, state);
        if (!confirm.showAndWait().orElse(javafx.scene.control.ButtonType.CANCEL)
                .equals(javafx.scene.control.ButtonType.OK)) {
            return;
        }
        host.submit("Deleting collection...", new DeleteCollectionWork(collection));
    }

    private void finishCollectionDelete(KnowledgeCollection collection) {
        if (collection.getId().equals(host.selectedCollection())) {
            host.applyFilter("All items", false, false, null);
        } else {
            host.refresh();
        }
    }

    private final class DeleteCollectionWork implements LibraryBackground.Work {
        private final KnowledgeCollection collection;

        private DeleteCollectionWork(KnowledgeCollection collection) {
            this.collection = collection;
        }

        public void run() {
            collections.delete(collection.getId());
            Platform.runLater(new Runnable() {
                public void run() {
                    finishCollectionDelete(collection);
                }
            });
        }
    }

    private String promptCollectionName(String title, String label, String initial) {
        TextInputDialog dialog = new TextInputDialog(initial);
        dialog.setTitle(title);
        dialog.setHeaderText(null);
        dialog.setContentText(label);
        dialog.initOwner(host.ownerWindow());
        ThemeManager.install(dialog, state);
        String value = dialog.showAndWait().orElse("");
        String clean = value == null ? "" : value.trim();
        return clean.length() == 0 ? null : clean;
    }
}
