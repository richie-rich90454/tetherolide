package com.tetherolide.ui.edit;

import com.tetherolide.domain.Project;
import com.tetherolide.ui.theme.ThemeManager;
import java.io.File;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.stage.DirectoryChooser;
import javafx.stage.Window;

/**
 * Project selection and project CRUD for the edit workbench: the header button
 * handlers plus the background load/save/rename/delete tasks and their callbacks.
 */
final class ProjectWorkbench {

    private final EditView view;

    ProjectWorkbench(EditView viewValue) {
        this.view = viewValue;
    }

    void reload() {
        this.view.submitTask(new LoadProjectsTask());
    }

    EventHandler<ActionEvent> newProjectHandler() {
        return new NewProjectHandler();
    }

    EventHandler<ActionEvent> fromWorkspaceHandler() {
        return new NewFromWorkspaceHandler();
    }

    EventHandler<ActionEvent> renameHandler() {
        return new RenameProjectHandler();
    }

    EventHandler<ActionEvent> deleteHandler() {
        return new DeleteProjectHandler();
    }

    private Window window() {
        return this.view.workspace.getScene() == null
            ? null : this.view.workspace.getScene().getWindow();
    }

    private File chooseFolder(String title) {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle(title);
        String current = this.view.workspace.getText();
        if (current != null && current.length() > 0) {
            File folder = new File(current);
            if (folder.isDirectory()) {
                chooser.setInitialDirectory(folder);
            }
        }
        return chooser.showDialog(window());
    }

    private void saveProject(String name, String rootPath) {
        Project project = new Project();
        project.setName(name);
        project.setRootPath(rootPath);
        this.view.submitTask(new SaveProjectTask(project));
    }

    private class NewProjectHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            File chosen = chooseFolder("Choose project folder");
            if (chosen == null) {
                return;
            }
            String name = view.askName("New project", chosen.getName());
            if (name != null) {
                view.workspace.setText(chosen.getAbsolutePath());
                saveProject(name, chosen.getAbsolutePath());
            }
        }
    }

    private class NewFromWorkspaceHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            String root = view.workspace.getText();
            if (root == null || root.trim().length() == 0) {
                view.setStatus("Choose a workspace folder first");
                return;
            }
            String name = view.askName("Project from workspace", new File(root).getName());
            if (name != null) {
                saveProject(name, root);
            }
        }
    }

    private class RenameProjectHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            Project selected = view.projectBox.getSelectionModel().getSelectedItem();
            if (selected == null) {
                view.setStatus("Select a project to rename");
                return;
            }
            String name = view.askName("Rename project", selected.getName());
            if (name != null) {
                view.submitTask(new RenameProjectTask(selected.getId(), name));
            }
        }
    }

    private class DeleteProjectHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            Project selected = view.projectBox.getSelectionModel().getSelectedItem();
            if (selected == null) {
                view.setStatus("Select a project to delete");
                return;
            }
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                "Delete project \"" + selected.getName() + "\"?", ButtonType.CANCEL,
                ButtonType.OK);
            confirm.setTitle("Delete project");
            confirm.setHeaderText(null);
            confirm.initOwner(window());
            ThemeManager.install(confirm, view.state);
            Optional<ButtonType> answer = confirm.showAndWait();
            if (!answer.isPresent() || answer.get() != ButtonType.OK) {
                return;
            }
            view.submitTask(new DeleteProjectTask(selected.getId()));
        }
    }

    private class LoadProjectsTask implements Runnable {
        public void run() {
            try {
                final List<Project> loaded =
                    view.state.getProjects().list(EditView.PROJECT_PAGE_SIZE, 0);
                Platform.runLater(new ShowProjects(loaded));
            } catch (RuntimeException error) {
                Platform.runLater(new SetStatus("Could not load projects: "
                    + error.getMessage()));
            }
        }
    }

    private class ShowProjects implements Runnable {
        private final List<Project> loaded;

        ShowProjects(List<Project> value) {
            this.loaded = value;
        }

        public void run() {
            UUID target = view.selectedProjectId;
            view.projectItems.clear();
            for (int index = 0; index < loaded.size(); index++) {
                view.projectItems.add(loaded.get(index));
            }
            int match = EditView.indexOfProject(view.projectItems, target);
            view.applyingProjectSelection = true;
            try {
                if (view.projectItems.size() > 0) {
                    view.projectBox.getSelectionModel().select(match < 0 ? 0 : match);
                }
            } finally {
                view.applyingProjectSelection = false;
            }
            if (view.projectBox.getSelectionModel().getSelectedItem() != null) {
                view.selectedProjectId =
                    view.projectBox.getSelectionModel().getSelectedItem().getId();
            }
            view.updateSelectionLabel();
        }
    }

    private class SaveProjectTask implements Runnable {
        private final Project project;

        SaveProjectTask(Project value) {
            this.project = value;
        }

        public void run() {
            try {
                view.state.getProjects().save(project);
                Platform.runLater(new ReloadProjects());
            } catch (RuntimeException error) {
                Platform.runLater(new SetStatus("Could not save project: "
                    + error.getMessage()));
            }
        }
    }

    private class RenameProjectTask implements Runnable {
        private final UUID id;
        private final String name;

        RenameProjectTask(UUID idValue, String nameValue) {
            this.id = idValue;
            this.name = nameValue;
        }

        public void run() {
            try {
                view.state.getProjects().rename(id, name);
                Platform.runLater(new ReloadProjects());
            } catch (RuntimeException error) {
                Platform.runLater(new SetStatus("Could not rename project: "
                    + error.getMessage()));
            }
        }
    }

    private class DeleteProjectTask implements Runnable {
        private final UUID id;

        DeleteProjectTask(UUID idValue) {
            this.id = idValue;
        }

        public void run() {
            try {
                view.state.getProjects().delete(id);
                Platform.runLater(new ReloadProjects());
            } catch (RuntimeException error) {
                Platform.runLater(new SetStatus("Could not delete project: "
                    + error.getMessage()));
            }
        }
    }

    private class ReloadProjects implements Runnable {
        public void run() {
            reload();
        }
    }

    private class SetStatus implements Runnable {
        private final String text;

        SetStatus(String textValue) {
            this.text = textValue;
        }

        public void run() {
            view.setStatus(text);
        }
    }
}
