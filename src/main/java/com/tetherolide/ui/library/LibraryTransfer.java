package com.tetherolide.ui.library;

import com.tetherolide.app.AppState;
import com.tetherolide.knowledge.KnowledgeCollectionRepository;
import com.tetherolide.knowledge.KnowledgeExporter;
import com.tetherolide.knowledge.KnowledgeImporter;
import com.tetherolide.knowledge.KnowledgeItem;
import javafx.application.Platform;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** File import and export for the knowledge library. */
final class LibraryTransfer {

    /** Library state the choosers and result messages need. */
    interface Host {
        Window ownerWindow();

        UUID selectedCollection();

        void showSuccess(String message);

        void applyFilter(String filter, boolean favoriteOnly, boolean archiveOnly, String tag);
    }

    private final AppState state;
    private final KnowledgeCollectionRepository collections;
    private final KnowledgeImporter importer = new KnowledgeImporter();
    private final LibraryBackground background;
    private final LibraryBackground.ErrorSink errors;
    private final Host host;

    LibraryTransfer(AppState state, KnowledgeCollectionRepository collections,
                     LibraryBackground background, LibraryBackground.ErrorSink errors,
                     Host host) {
        this.state = state;
        this.collections = collections;
        this.background = background;
        this.errors = errors;
        this.host = host;
    }

    void importFiles() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Import knowledge files");
        chooser.getExtensionFilters().addAll(
            new FileChooser.ExtensionFilter("Documents",
                "*.txt", "*.md", "*.markdown", "*.pdf", "*.json", "*.csv"),
            new FileChooser.ExtensionFilter("All files", "*.*"));
        List<java.io.File> files = chooser.showOpenMultipleDialog(host.ownerWindow());
        if (files == null || files.isEmpty()) {
            return;
        }
        final List<Path> paths = new ArrayList<Path>();
        for (int index = 0; index < files.size(); index++) {
            paths.add(files.get(index).toPath());
        }
        background.submit("Importing " + paths.size() + " file(s)...",
            new LibraryBackground.Work() {
                public void run() throws Exception {
                    List<KnowledgeItem> importedItems = importer.importFiles(paths);
                    state.getKnowledge().addAll(importedItems);
                    final int count = importedItems.size();
                    Platform.runLater(new Runnable() {
                        public void run() {
                            host.applyFilter("All items", false, false, null);
                            host.showSuccess("Imported " + count + " knowledge item(s).");
                        }
                    });
                }
            }, errors);
    }

    void exportLibrary() {
        UUID collection = host.selectedCollection();
        FileChooser chooser = new FileChooser();
        chooser.setTitle(collection == null
            ? "Export knowledge library" : "Export collection");
        chooser.setInitialFileName(collection == null
            ? "tetherolide-library.json" : "tetherolide-collection.json");
        chooser.getExtensionFilters().addAll(
            new FileChooser.ExtensionFilter("JSON", "*.json"),
            new FileChooser.ExtensionFilter("Markdown", "*.md"));
        java.io.File file = chooser.showSaveDialog(host.ownerWindow());
        if (file == null) {
            return;
        }
        final Path target = file.toPath();
        final boolean markdown = file.getName().toLowerCase(Locale.ROOT).endsWith(".md");
        final UUID selected = collection;
        background.submit("Preparing library export...", new LibraryBackground.Work() {
            public void run() throws Exception {
                final int count = exportTo(target, markdown, selected);
                Platform.runLater(new Runnable() {
                    public void run() {
                        host.showSuccess("Exported " + count + " entries to "
                            + target.getFileName() + ".");
                    }
                });
            }
        }, errors);
    }

    /** Streams items into a temporary file, then moves it over the target. */
    private int exportTo(Path target, boolean markdown, UUID collection) throws IOException {
        Path destination = target.toAbsolutePath();
        Path parent = destination.getParent();
        Path temporary = Files.createTempFile(parent, "tetherolide-export-", ".tmp");
        int count = 0;
        try {
            BufferedWriter writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8);
            try {
                KnowledgeExporter exporter = markdown
                    ? KnowledgeExporter.markdown(writer) : KnowledgeExporter.json(writer);
                if (collection == null) {
                    state.getKnowledge().exportAll(200, exporter.sink());
                } else {
                    collections.exportCollection(collection, 200, exporter.sink());
                }
                count = exporter.finish();
            } finally {
                writer.close();
            }
        } catch (IOException error) {
            Files.deleteIfExists(temporary);
            throw error;
        }
        moveAtomically(temporary, destination);
        return count;
    }

    private void moveAtomically(Path temporary, Path destination) throws IOException {
        try {
            Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
        } catch (FileAlreadyExistsException targetExists) {
            Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
