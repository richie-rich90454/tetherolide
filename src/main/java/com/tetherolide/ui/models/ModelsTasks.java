package com.tetherolide.ui.models;

import com.tetherolide.app.AppState;
import com.tetherolide.app.ProviderService;
import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.lab.ComparisonCost;
import com.tetherolide.lab.ComparisonDiff;
import com.tetherolide.lab.ComparisonEntry;
import com.tetherolide.lab.ComparisonExport;
import com.tetherolide.lab.ComparisonRequest;
import com.tetherolide.lab.ComparisonResult;
import com.tetherolide.lab.ComparisonSide;
import com.tetherolide.lab.ComparisonStore;
import com.tetherolide.lab.ModelLabService;
import com.tetherolide.lab.PromptPreset;
import com.tetherolide.lab.PromptPresetStore;
import com.tetherolide.lab.SideResult;
import com.tetherolide.provider.ProviderHealth;
import com.tetherolide.storage.AccountRepository;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.components.EmptyState;
import com.tetherolide.ui.components.PageHeader;
import com.tetherolide.ui.components.SectionCard;
import com.tetherolide.ui.components.TextFormat;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.components.UiThreadFactory;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.util.Callback;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Background tasks, handlers and FX callbacks for the Models view catalog,
 * comparison, preset and manual-entry features.
 */
final class ModelsTasks {

    private final ModelsView view;

    ModelsTasks(ModelsView viewValue) {
        this.view = viewValue;
    }

    class FilterListener implements ChangeListener<String> {
        public void changed(ObservableValue<? extends String> source,
                            String oldValue, String newValue) {
            // Filtering runs against the already-loaded catalog, not the database.
            view.filterDebounce.playFromStart();
        }
    }

    class FilterDebounceHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            view.applyFilterInMemory();
        }
    }

    class RefreshCatalogHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            Ui.setStatus(view.status, "Reloading the model catalog...");
            view.submit(new LoadCatalogTask());
        }
    }

    private ProviderAccount selectedImportAccount() {
        ProviderAccount owner = view.accountFor(view.list.getSelectionModel().getSelectedItem());
        if (owner != null) {
            return owner;
        }
        return view.selectedManualAccount();
    }

    private File chooseJsonFile(String title) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(title);
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON", "*.json"));
        return chooser.showOpenDialog(view.ownerWindow());
    }

    class ImportCatalogHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            ProviderAccount account = selectedImportAccount();
            if (account == null) {
                Ui.setStatus(view.status, "Select a provider account or model first.");
                return;
            }
            File file = chooseJsonFile("Import model catalog");
            if (file == null) {
                return;
            }
            view.importCatalogButton.setDisable(true);
            Ui.setStatus(view.status, "Importing model catalog...");
            if (!view.submit(new ImportCatalogTask(account, file.toPath()))) {
                view.importCatalogButton.setDisable(false);
            }
        }
    }

    class ApplyMetadataHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            File file = chooseJsonFile("Apply community metadata");
            if (file == null) {
                return;
            }
            view.applyMetadataButton.setDisable(true);
            Ui.setStatus(view.status, "Applying community metadata...");
            if (!view.submit(new ApplyMetadataTask(file.toPath()))) {
                view.applyMetadataButton.setDisable(false);
            }
        }
    }

    class ImportCatalogTask implements Runnable {

        private final ProviderAccount account;
        private final Path file;

        ImportCatalogTask(ProviderAccount accountValue, Path fileValue) {
            this.account = accountValue;
            this.file = fileValue;
        }

        public void run() {
            // Reading the file and writing models are disk I/O, never the FX thread.
            try {
                ProviderService.ImportResult result =
                    view.state.getProviders().importCatalog(this.account, this.file);
                Platform.runLater(new ImportCatalogFinished(result.summary(), null));
            } catch (Exception error) {
                String message = error.getMessage();
                Platform.runLater(new ImportCatalogFinished(null,
                    message == null ? error.toString() : message));
            }
        }
    }

    class ImportCatalogFinished implements Runnable {

        private final String summary;
        private final String error;

        ImportCatalogFinished(String summaryValue, String errorValue) {
            this.summary = summaryValue;
            this.error = errorValue;
        }

        public void run() {
            view.importCatalogButton.setDisable(false);
            if (this.error != null) {
                Ui.setStatusError(view.status, "Catalog import failed: " + this.error);
                return;
            }
            Ui.setStatusSuccess(view.status, "Catalog imported: " + this.summary);
            view.submit(new LoadCatalogTask());
        }
    }

    class ApplyMetadataTask implements Runnable {

        private final Path file;

        ApplyMetadataTask(Path fileValue) {
            this.file = fileValue;
        }

        public void run() {
            // Overlay reads and model writes are disk I/O, never the FX thread.
            try {
                ProviderService.OverlayResult result =
                    view.state.getProviders().applyCommunityMetadata(this.file);
                Platform.runLater(new ApplyMetadataFinished(result.summary(), null));
            } catch (Exception error) {
                String message = error.getMessage();
                Platform.runLater(new ApplyMetadataFinished(null,
                    message == null ? error.toString() : message));
            }
        }
    }

    class ApplyMetadataFinished implements Runnable {

        private final String summary;
        private final String error;

        ApplyMetadataFinished(String summaryValue, String errorValue) {
            this.summary = summaryValue;
            this.error = errorValue;
        }

        public void run() {
            view.applyMetadataButton.setDisable(false);
            if (this.error != null) {
                Ui.setStatusError(view.status, "Metadata overlay failed: " + this.error);
                return;
            }
            Ui.setStatusSuccess(view.status, "Metadata applied: " + this.summary);
            view.submit(new LoadCatalogTask());
        }
    }

    class RefreshHealthHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            ArrayList<ProviderAccount> snapshot = new ArrayList<ProviderAccount>();
            snapshot.addAll(view.accounts);
            if (snapshot.size() == 0) {
                Ui.setStatus(view.status, "Add a provider account before checking health.");
                return;
            }
            Ui.setStatus(view.status, "Checking provider health...");
            view.refreshHealthButton.setDisable(true);
            if (!view.submit(new CheckHealthTask(snapshot))) {
                view.refreshHealthButton.setDisable(false);
            }
        }
    }

    class CheckHealthTask implements Runnable {

        private final ArrayList<ProviderAccount> targets;

        CheckHealthTask(ArrayList<ProviderAccount> snapshot) {
            this.targets = snapshot;
        }

        public void run() {
            // Health probes perform network I/O, so they never run on the JavaFX thread.
            String failure = null;
            for (int index = 0; index < targets.size(); index++) {
                try {
                    view.state.getProviders().checkHealth(targets.get(index).getId());
                } catch (Exception error) {
                    failure = error.getMessage() == null ? error.toString() : error.getMessage();
                }
            }
            Platform.runLater(new HealthChecked(failure));
        }
    }

    class HealthChecked implements Runnable {

        private final String failure;

        HealthChecked(String message) {
            this.failure = message;
        }

        public void run() {
            view.refreshHealthButton.setDisable(false);
            if (failure != null) {
                Ui.setStatusError(view.status, "Health check failed: " + failure);
                return;
            }
            Ui.setStatusSuccess(view.status, "Provider health updated.");
            view.details.showDetail(view.list.getSelectionModel().getSelectedItem());
        }
    }

    class DetailListener implements ChangeListener<ModelDescriptor> {
        public void changed(ObservableValue<? extends ModelDescriptor> source,
                            ModelDescriptor oldValue, ModelDescriptor newValue) {
            view.details.showDetail(newValue);
        }
    }

    class ComparisonListener implements ChangeListener<String> {
        public void changed(ObservableValue<? extends String> source,
                            String oldValue, String newValue) {
            view.details.updateComparison();
        }
    }

    class AccountListener implements ChangeListener<String> {

        private final int side;

        AccountListener(int sideValue) {
            this.side = sideValue;
        }

        public void changed(ObservableValue<? extends String> source,
                            String oldValue, String newValue) {
            if (side == ModelsView.FIRST) {
                view.updateModelOptions(ModelsView.FIRST, view.leftChoice, view.leftOptions);
            } else {
                view.updateModelOptions(ModelsView.SECOND, view.rightChoice, view.rightOptions);
            }
        }
    }

    class PresetSelectedListener implements ChangeListener<String> {
        public void changed(ObservableValue<? extends String> source,
                            String oldValue, String newValue) {
            if (newValue == null) {
                return;
            }
            for (int index = 0; index < view.presets.size(); index++) {
                PromptPreset preset = view.presets.get(index);
                if (newValue.equals(preset.getName())) {
                    view.prompt.setText(preset.getPrompt());
                    return;
                }
            }
        }
    }

    class CompareHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            ComparisonRequest request = view.buildRequest();
            if (request == null) {
                return;
            }
            Ui.setStatus(view.status, "Comparing in the background...");
            view.compareButton.setDisable(true);
            ModelDescriptor firstModel = view.selectedModel(ModelsView.FIRST);
            ModelDescriptor secondModel = view.selectedModel(ModelsView.SECOND);
            if (!view.submit(new CompareTask(request, firstModel, secondModel))) {
                view.compareButton.setDisable(false);
            }
        }
    }

    class SavePresetHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            String name = view.presetName.getText();
            String body = view.prompt.getText();
            if (name == null || name.trim().length() == 0) {
                Ui.setStatus(view.status, "Enter a preset name first.");
                return;
            }
            if (body == null || body.trim().length() == 0) {
                Ui.setStatus(view.status, "Enter a prompt first.");
                return;
            }
            PromptPreset preset = new PromptPreset();
            preset.setName(name.trim());
            preset.setPrompt(body);
            ArrayList<PromptPreset> snapshot = new ArrayList<PromptPreset>();
            for (int index = 0; index < view.presets.size(); index++) {
                snapshot.add(view.presets.get(index));
            }
            int existing = -1;
            for (int index = 0; index < snapshot.size(); index++) {
                if (preset.getName().equals(snapshot.get(index).getName())) {
                    existing = index;
                }
            }
            if (existing >= 0) {
                snapshot.set(existing, preset);
            } else {
                snapshot.add(preset);
            }
            Ui.setStatus(view.status, "Saving preset in the background...");
            view.savePresetButton.setDisable(true);
            if (!view.submit(new SavePresetsTask(snapshot, preset.getName()))) {
                view.savePresetButton.setDisable(false);
            }
        }
    }

    class ClearResultsHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            view.resultArea.getChildren().setAll(view.resultEmpty);
            Ui.setStatus(view.status, "Results cleared.");
        }
    }

    class ExportMarkdownHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            exportLastResult(true);
        }
    }

    class ExportJsonHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            exportLastResult(false);
        }
    }

    private void exportLastResult(boolean markdown) {
        if (view.lastResult == null) {
            Ui.setStatus(view.status, "Run a comparison first.");
            return;
        }
        String content = markdown
            ? ComparisonExport.toMarkdown(view.lastResult) : ComparisonExport.toJson(view.lastResult);
        String name = "comparison-" + System.currentTimeMillis()
            + (markdown ? ".md" : ".json");
        Path directory = view.state.getDataDirectory().resolve("exports");
        Ui.setStatus(view.status, "Exporting comparison...");
        view.submit(new ExportTask(directory, name, content));
    }

    class ExportTask implements Runnable {

        private final Path directory;
        private final String name;
        private final String content;

        ExportTask(Path directoryValue, String nameValue, String contentValue) {
            this.directory = directoryValue;
            this.name = nameValue;
            this.content = contentValue;
        }

        public void run() {
            // File writes are disk I/O, so they stay off the JavaFX thread.
            try {
                Files.createDirectories(this.directory);
                Path target = this.directory.resolve(this.name);
                Files.write(target, this.content.getBytes(StandardCharsets.UTF_8));
                Platform.runLater(new ExportFinished(target.toString(), null));
            } catch (IOException error) {
                Platform.runLater(new ExportFinished(null, error.getMessage()));
            }
        }
    }

    class ExportFinished implements Runnable {

        private final String path;
        private final String message;

        ExportFinished(String pathValue, String messageValue) {
            this.path = pathValue;
            this.message = messageValue;
        }

        public void run() {
            if (this.message != null) {
                Ui.setStatusError(view.status, "Export failed: " + this.message);
                return;
            }
            Ui.setStatusSuccess(view.status, "Exported to " + this.path);
        }
    }

    class LoadComparisonsTask implements Runnable {
        public void run() {
            // Comparison history is disk I/O, so it stays off the JavaFX thread.
            try {
                List<ComparisonEntry> loaded = view.comparisonStore.load();
                Platform.runLater(new ComparisonsLoaded(loaded, null));
            } catch (IOException error) {
                Platform.runLater(new ComparisonsLoaded(null,
                    "Could not load comparisons: " + error.getMessage()));
            }
        }
    }

    class SaveComparisonsTask implements Runnable {

        private final ComparisonResult result;

        SaveComparisonsTask(ComparisonResult resultValue) {
            this.result = resultValue;
        }

        public void run() {
            try {
                ComparisonEntry first = ComparisonEntry.fromSide(this.result.getFirst(),
                    this.result.getCreatedAt());
                ComparisonEntry second = ComparisonEntry.fromSide(this.result.getSecond(),
                    this.result.getCreatedAt());
                view.comparisonStore.append(first);
                List<ComparisonEntry> bounded = view.comparisonStore.append(second);
                Platform.runLater(new ComparisonsLoaded(bounded, null));
            } catch (IOException error) {
                Platform.runLater(new ComparisonsLoaded(null,
                    "Could not save comparison: " + error.getMessage()));
            }
        }
    }

    class ComparisonsLoaded implements Runnable {

        private final List<ComparisonEntry> loaded;
        private final String message;

        ComparisonsLoaded(List<ComparisonEntry> loadedValue, String messageValue) {
            this.loaded = loadedValue;
            this.message = messageValue;
        }

        public void run() {
            if (this.loaded != null) {
                view.storedEntries.clear();
                view.storedEntries.addAll(this.loaded);
                renderStored();
            }
            if (this.message != null) {
                Ui.setStatusError(view.status, this.message);
            }
        }
    }

    private void renderStored() {
        view.storedArea.getChildren().clear();
        if (view.storedEntries.size() == 0) {
            view.storedArea.getChildren().add(Ui.muted("Stored comparisons: none yet."));
            return;
        }
        view.storedArea.getChildren().add(Ui.muted("Stored comparisons: "
            + view.storedEntries.size() + " (newest first, bounded history)"));
        int shown = 0;
        for (int index = view.storedEntries.size() - 1; index >= 0 && shown < ModelsView.MAX_STORED_ROWS;
             index--) {
            ComparisonEntry entry = view.storedEntries.get(index);
            Label line = new Label(entry.getModelId() + " - " + entry.getLatencyMillis()
                + " ms, " + entry.getTotalTokens() + " tokens, finish "
                + view.text(entry.getFinishReason()) + " at " + ModelsView.timeLabel(entry.getTimestamp()));
            line.getStyleClass().add("list-title");
            line.setWrapText(true);
            view.storedArea.getChildren().add(line);
            if (entry.getOutput().length() > 0) {
                Label preview = Ui.muted(shorten(entry.getOutput()));
                preview.setWrapText(true);
                view.storedArea.getChildren().add(preview);
            }
            shown++;
        }
    }

    private static String shorten(String raw) {
        String single = raw.replace('\n', ' ');
        return TextFormat.truncate(single, 120);
    }

    class AddManualModelHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            ProviderAccount account = view.selectedManualAccount();
            String problem = ModelsView.manualEntryProblem(account, view.manualModelId.getText(),
                view.manualDisplayName.getText());
            if (problem != null) {
                Ui.setStatusError(view.manualStatus, problem);
                return;
            }
            ModelDescriptor model = new ModelDescriptor();
            model.setAccountId(account.getId().toString());
            model.setProviderId(account.getProviderId());
            model.setId(view.manualModelId.getText().trim());
            model.setDisplayName(view.manualDisplayName.getText().trim());
            model.setCapabilities(new ModelCapabilities());
            view.addManualButton.setDisable(true);
            Ui.setStatus(view.manualStatus, "Saving model...");
            if (!view.submit(new SaveManualModelTask(model))) {
                view.addManualButton.setDisable(false);
            }
        }
    }

    class SaveManualModelTask implements Runnable {

        private final ModelDescriptor model;

        SaveManualModelTask(ModelDescriptor modelValue) {
            this.model = modelValue;
        }

        public void run() {
            // The repository write is disk I/O, so it never runs on the JavaFX thread.
            try {
                AccountRepository repository = new AccountRepository(view.state.getDatabase());
                repository.saveModel(this.model);
                Platform.runLater(new ManualModelSaved(this.model.getId(), null));
            } catch (Exception error) {
                String message = error.getMessage();
                Platform.runLater(new ManualModelSaved(this.model.getId(),
                    message == null ? error.toString() : message));
            }
        }
    }

    class ManualModelSaved implements Runnable {

        private final String modelId;
        private final String message;

        ManualModelSaved(String modelIdValue, String messageValue) {
            this.modelId = modelIdValue;
            this.message = messageValue;
        }

        public void run() {
            view.addManualButton.setDisable(false);
            if (this.message != null) {
                Ui.setStatusError(view.manualStatus, "Could not save model: " + this.message);
                return;
            }
            view.manualModelId.clear();
            view.manualDisplayName.clear();
            Ui.setStatusSuccess(view.manualStatus, "Saved model: " + this.modelId);
            view.submit(new LoadCatalogTask());
        }
    }

    class CompareTask implements Runnable {

        private final ComparisonRequest request;
        private final ModelDescriptor firstModel;
        private final ModelDescriptor secondModel;

        CompareTask(ComparisonRequest requestValue, ModelDescriptor firstModelValue,
                    ModelDescriptor secondModelValue) {
            this.request = requestValue;
            this.firstModel = firstModelValue;
            this.secondModel = secondModelValue;
        }

        public void run() {
            // Comparison blocks on provider I/O, so it never runs on the JavaFX thread.
            try {
                ModelLabService lab = view.state.getModelLab();
                ComparisonResult result = lab.compare(this.request);
                Platform.runLater(new ComparisonPosted(result, this.firstModel,
                    this.secondModel));
            } catch (Exception error) {
                String message = error.getMessage();
                if (message == null || message.length() == 0) {
                    message = error.getClass().getSimpleName();
                }
                Platform.runLater(new ComparisonFailed(message));
            }
        }
    }

    class ComparisonPosted implements Runnable {

        private final ComparisonResult result;
        private final ModelDescriptor firstModel;
        private final ModelDescriptor secondModel;

        ComparisonPosted(ComparisonResult resultValue, ModelDescriptor firstModelValue,
                          ModelDescriptor secondModelValue) {
            this.result = resultValue;
            this.firstModel = firstModelValue;
            this.secondModel = secondModelValue;
        }

        public void run() {
            view.compareButton.setDisable(false);
            view.lastResult = this.result;
            view.lastFirstModel = this.firstModel;
            view.lastSecondModel = this.secondModel;
            view.exportMarkdownButton.setDisable(false);
            view.exportJsonButton.setDisable(false);
            view.showResult(this.result, this.firstModel, this.secondModel);
            Ui.setStatusSuccess(view.status, "Comparison complete.");
            view.submit(new SaveComparisonsTask(this.result));
        }
    }

    class ComparisonFailed implements Runnable {

        private final String message;

        ComparisonFailed(String messageValue) {
            this.message = messageValue;
        }

        public void run() {
            view.compareButton.setDisable(false);
            Ui.setStatusError(view.status, "Comparison failed: " + this.message);
        }
    }

    // Account and model reads hit storage, so the catalog is loaded off the JavaFX thread.
    class LoadCatalogTask implements Runnable {
        public void run() {
            try {
                List<ProviderAccount> found = view.state.getProviders().listAccounts();
                ArrayList<ProviderAccount> loadedAccounts = new ArrayList<ProviderAccount>();
                loadedAccounts.addAll(found);
                Map<String, ArrayList<ModelDescriptor>> loadedModels =
                    new HashMap<String, ArrayList<ModelDescriptor>>();
                for (int index = 0; index < loadedAccounts.size(); index++) {
                    ProviderAccount account = loadedAccounts.get(index);
                    ArrayList<ModelDescriptor> descriptors =
                        new ArrayList<ModelDescriptor>(view.state.getProviders().models(account.getId()));
                    loadedModels.put(account.getId().toString(), descriptors);
                }
                Platform.runLater(new CatalogPosted(loadedAccounts, loadedModels));
            } catch (Exception error) {
                String message = error.getMessage();
                Platform.runLater(new CatalogFailed(message == null ? error.toString() : message));
            }
        }
    }

    class CatalogPosted implements Runnable {
        private final ArrayList<ProviderAccount> loadedAccounts;
        private final Map<String, ArrayList<ModelDescriptor>> loadedModels;

        CatalogPosted(ArrayList<ProviderAccount> accountValues,
                      Map<String, ArrayList<ModelDescriptor>> modelValues) {
            this.loadedAccounts = accountValues;
            this.loadedModels = modelValues;
        }

        public void run() {
            view.accounts.clear();
            view.accounts.addAll(this.loadedAccounts);
            view.modelsByAccount.clear();
            view.modelsByAccount.putAll(this.loadedModels);
            view.refresh();
            view.setCatalogLoading(false);
        }
    }

    class CatalogFailed implements Runnable {
        private final String message;

        CatalogFailed(String value) {
            this.message = value;
        }

        public void run() {
            view.setCatalogLoading(false);
            view.listArea.getChildren().setAll(Ui.muted("Could not load the model catalog."));
            Ui.setStatusError(view.status, "Could not load the model catalog: " + this.message);
        }
    }

    class LoadPresetsTask implements Runnable {
        public void run() {
            // Preset storage is disk I/O, so it stays off the JavaFX thread too.
            try {
                PromptPresetStore store = view.state.getPromptPresets();
                Platform.runLater(new PresetsLoaded(store.load(), null));
            } catch (IOException error) {
                Platform.runLater(new PresetsLoaded(null,
                    "Could not load presets: " + error.getMessage()));
            }
        }
    }

    class PresetsLoaded implements Runnable {

        private final List<PromptPreset> loaded;
        private final String message;

        PresetsLoaded(List<PromptPreset> loadedValue, String messageValue) {
            this.loaded = loadedValue;
            this.message = messageValue;
        }

        public void run() {
            if (this.loaded != null) {
                view.applyPresets(this.loaded);
            }
            if (this.message != null) {
                Ui.setStatusError(view.status, this.message);
            } else {
                Ui.setStatus(view.status, "");
            }
        }
    }

    class SavePresetsTask implements Runnable {

        private final ArrayList<PromptPreset> snapshot;
        private final String name;

        SavePresetsTask(ArrayList<PromptPreset> snapshotValue, String nameValue) {
            this.snapshot = snapshotValue;
            this.name = nameValue;
        }

        public void run() {
            // The combo updates only after a successful write, so failures keep the old list.
            try {
                PromptPresetStore store = view.state.getPromptPresets();
                store.save(this.snapshot);
                Platform.runLater(new PresetsSaved(this.snapshot, this.name, null));
            } catch (IOException error) {
                Platform.runLater(new PresetsSaved(null, this.name,
                    "Could not save preset: " + error.getMessage()));
            }
        }
    }

    class PresetsSaved implements Runnable {

        private final List<PromptPreset> saved;
        private final String name;
        private final String message;

        PresetsSaved(List<PromptPreset> savedValue, String nameValue, String messageValue) {
            this.saved = savedValue;
            this.name = nameValue;
            this.message = messageValue;
        }

        public void run() {
            view.savePresetButton.setDisable(false);
            if (this.saved != null) {
                view.applyPresets(this.saved);
                Ui.setStatusSuccess(view.status, "Saved preset: " + this.name);
            } else {
                Ui.setStatusError(view.status, this.message);
            }
        }
    }

    class WidthListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> source,
                            Number oldValue, Number newValue) {
            view.applyWidth(newValue.doubleValue());
        }
    }
}

