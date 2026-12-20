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
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextInputDialog;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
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
    private final VBox libraryNavigation = new VBox(4);
    private final VBox tagNavigation = new VBox(3);
    private final VBox collectionNavigation = new VBox(3);
    private final MenuButton narrowFilterChoice = new MenuButton("Filter");
    private final ImageView mountainImage = new ImageView();
    private final List<KnowledgeCollection> currentCollections =
        new ArrayList<KnowledgeCollection>();
    private Button libraryHomeButton;
    private Button allItemsNavButton;
    private Button favoritesNavButton;
    private Button tagsNavButton;
    private Button collectionsNavButton;
    private Button archivedNavButton;
    private boolean collectionsExpanded;
    private boolean tagsExpanded;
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

    ImageView mountainImage() {
        return mountainImage;
    }

    List<KnowledgeCollection> collections() {
        return currentCollections;
    }

    void showFilter(String filter) {
        narrowFilterChoice.setText("All items".equals(filter) ? "Filter" : filter);
    }

    void updateCounts(int items, int favorites, int archived) {
        allItemsNavButton.setText("All items   " + items);
        favoritesNavButton.setText("Favorites   " + favorites);
        archivedNavButton.setText("Archived   " + archived);
    }

    private void buildButtons() {
        libraryHomeButton = sidebarButton("Library", "library", new Runnable() {
            public void run() {
                host.applyFilter("All items", false, false, null);
            }
        });
        libraryHomeButton.getStyleClass().addAll("library-home", "active");
        allItemsNavButton = sidebarButton("All items", "library", new Runnable() {
            public void run() {
                host.applyFilter("All items", false, false, null);
            }
        });
        favoritesNavButton = sidebarButton("Favorites", "star", new Runnable() {
            public void run() {
                host.applyFilter("Favorites", true, false, null);
            }
        });
        archivedNavButton = sidebarButton("Archived", "archive", new Runnable() {
            public void run() {
                host.applyFilter("Archived", false, true, null);
            }
        });
        tagsNavButton = sidebarButton("Tags", "tag", new Runnable() {
            public void run() {
                tagsExpanded = !tagsExpanded;
                tagNavigation.setVisible(tagsExpanded);
                tagNavigation.setManaged(tagsExpanded);
                updateSelection();
            }
        });
        collectionsNavButton = sidebarButton("Collections", "folder", new Runnable() {
            public void run() {
                collectionsExpanded = !collectionsExpanded;
                collectionNavigation.setVisible(collectionsExpanded);
                collectionNavigation.setManaged(collectionsExpanded);
                updateSelection();
            }
        });
        narrowFilterChoice.getStyleClass().addAll("library-filter-choice", "library-narrow-filter");
        narrowFilterChoice.setVisible(false);
        narrowFilterChoice.setManaged(false);
    }

    private void buildContainer() {
        libraryNavigation.getChildren().setAll(allItemsNavButton, favoritesNavButton,
            tagsNavButton, collectionsNavButton, archivedNavButton);
        tagNavigation.setVisible(false);
        tagNavigation.setManaged(false);
        collectionNavigation.setVisible(false);
        collectionNavigation.setManaged(false);
        Image mountain = new Image(getClass().getResource("/images/library-mountains.png")
            .toExternalForm());
        mountainImage.setImage(mountain);
        mountainImage.setFitWidth(180);
        mountainImage.setFitHeight(100);
        mountainImage.setPreserveRatio(true);
        mountainImage.setSmooth(true);
        mountainImage.getStyleClass().add("library-mountain-art");
        VBox navBody = new VBox(8, libraryHomeButton, libraryNavigation, tagNavigation,
            collectionNavigation);
        navBody.getStyleClass().add("library-sidebar-inner");
        navBody.setPadding(new Insets(0, 8, 8, 0));
        navBody.setMinWidth(168);
        navBody.setPrefWidth(188);
        ScrollPane scroll = new ScrollPane(navBody);
        scroll.setFitToWidth(true);
        scroll.setFitToHeight(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scroll.getStyleClass().add("library-sidebar-scroll");
        scroll.setMinWidth(168);
        scroll.setPrefWidth(188);
        container = new BorderPane();
        container.setCenter(scroll);
        container.setBottom(mountainImage);
        BorderPane.setAlignment(mountainImage, Pos.CENTER);
        BorderPane.setMargin(mountainImage, new Insets(8, 6, 8, 0));
        container.getStyleClass().add("library-sidebar");
        container.setMinWidth(168);
        container.setPrefWidth(188);
    }

    private Button sidebarButton(String name, String icon, final Runnable action) {
        Button button = new Button(name, AppIcons.create(icon));
        button.getStyleClass().add("library-nav-item");
        button.setUserData(name);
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
        for (javafx.scene.Node node : libraryNavigation.getChildren()) {
            if (node instanceof Button) {
                Button button = (Button) node;
                button.getStyleClass().remove("active");
                if (button == tagsNavButton) {
                    if (host.selectedTag() != null || tagsExpanded) {
                        button.getStyleClass().add("active");
                    }
                } else if (button != allItemsNavButton
                        && host.activeFilter().equals(button.getUserData())) {
                    button.getStyleClass().add("active");
                }
            }
        }
        for (javafx.scene.Node node : tagNavigation.getChildren()) {
            if (node instanceof Button) {
                Button button = (Button) node;
                button.getStyleClass().remove("active");
                if (host.activeFilter().equals(button.getUserData())) {
                    button.getStyleClass().add("active");
                }
            }
        }
    }

    void rebuildTags(List<String> tags) {
        ArrayList<javafx.scene.Node> nodes = new ArrayList<javafx.scene.Node>();
        ArrayList<MenuItem> filters = new ArrayList<MenuItem>();
        filters.add(filterItem("All items", "All items", false, false, null));
        filters.add(filterItem("Favorites", "Favorites", true, false, null));
        filters.add(filterItem("Archived", "Archived", false, true, null));
        for (int index = 0; index < tags.size(); index++) {
            final String tag = tags.get(index);
            filters.add(filterItem(tag, tag, false, false, tag));
            Button button = sidebarButton(tag, "tag", new Runnable() {
                public void run() {
                    host.applyFilter(tag, false, false, tag);
                }
            });
            if (tag.equals(host.activeFilter())) {
                button.getStyleClass().add("active");
            }
            nodes.add(button);
        }
        narrowFilterChoice.getItems().setAll(filters);
        narrowFilterChoice.setText("All items".equals(host.activeFilter())
            ? "Filter" : host.activeFilter());
        tagNavigation.getChildren().setAll(nodes);
        updateSelection();
    }

    void rebuildCollections(List<KnowledgeCollection> list, List<Integer> counts) {
        currentCollections.clear();
        currentCollections.addAll(list);
        ArrayList<javafx.scene.Node> nodes = new ArrayList<javafx.scene.Node>();
        nodes.add(sidebarButton("New collection", "plus", new Runnable() {
            public void run() {
                createCollection();
            }
        }));
        for (int index = 0; index < list.size(); index++) {
            final KnowledgeCollection collection = list.get(index);
            int count = index < counts.size() ? counts.get(index).intValue() : 0;
            Button button = sidebarButton(collection.getName() + "   " + count, "folder",
                new Runnable() {
                    public void run() {
                        host.applyCollectionFilter(collection);
                    }
                });
            button.setContextMenu(collectionMenu(collection));
            if (collection.getId().equals(host.selectedCollection())) {
                button.getStyleClass().add("active");
            }
            nodes.add(button);
        }
        collectionNavigation.getChildren().setAll(nodes);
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
