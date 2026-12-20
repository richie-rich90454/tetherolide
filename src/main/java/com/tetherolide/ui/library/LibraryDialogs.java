package com.tetherolide.ui.library;

import com.tetherolide.app.AppState;
import com.tetherolide.domain.ChatMessage;
import com.tetherolide.knowledge.KnowledgeItem;
import com.tetherolide.knowledge.KnowledgePage;
import com.tetherolide.search.SearchHit;
import com.tetherolide.search.SearchQuery;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.theme.ThemeManager;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import java.util.List;
import java.util.UUID;

/** Entry preview paging and conversation message dialogs. */
final class LibraryDialogs {

    /** Supplies the window the dialogs belong to. */
    interface Host {
        Window ownerWindow();
    }

    private static final int KNOWLEDGE_PAGE_SIZE = 4000;

    private final AppState state;
    private final LibraryBackground background;
    private final LibraryBackground.ErrorSink errors;
    private final Host host;

    LibraryDialogs(AppState state, LibraryBackground background,
                   LibraryBackground.ErrorSink errors, Host host) {
        this.state = state;
        this.background = background;
        this.errors = errors;
        this.host = host;
    }

    void showKnowledge(KnowledgeItem item) {
        Dialog<ButtonType> dialog = new Dialog<ButtonType>();
        dialog.setTitle(item.getTitle().length() == 0 ? "Knowledge entry" : item.getTitle());
        dialog.setHeaderText(item.getTitle());
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        Label metadata = Ui.muted(item.getSourceType() + " · " + item.getSourceId()
            + " · Updated " + LibraryText.formatDate(item.getUpdatedAt()) + " · "
            + LibraryText.joinTags(item.getTags()));
        metadata.setWrapText(true);
        TextArea body = new TextArea();
        body.setEditable(false);
        body.setWrapText(true);
        body.setPrefRowCount(16);
        Label pageLabel = Ui.muted("");
        Button previousPage = new Button("Previous");
        Button nextPage = new Button("Next");
        HBox paging = new HBox(8, pageLabel, Ui.spacer(), previousPage, nextPage);
        paging.setAlignment(Pos.CENTER_LEFT);
        VBox related = new VBox(6);
        related.getChildren().add(Ui.muted("Related conversation messages"));
        VBox content = new VBox(10, metadata, body, paging, related);
        content.setPrefWidth(680);
        dialog.getDialogPane().setContent(content);
        dialog.initOwner(host.ownerWindow());
        ThemeManager.install(dialog, state);
        PreviewPager pager = new PreviewPager(item.getId(), body, pageLabel,
            previousPage, nextPage);
        previousPage.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                loadPreviewPage(pager, Math.max(0, pager.offset - pager.pageSize));
            }
        });
        nextPage.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                loadPreviewPage(pager, pager.offset + pager.pageSize);
            }
        });
        loadPreviewPage(pager, 0);
        loadRelatedHits(item, related);
        dialog.showAndWait();
    }

    private void loadPreviewPage(final PreviewPager pager, final int offset) {
        background.submit("Loading preview...", new LibraryBackground.Work() {
            public void run() {
                final KnowledgePage page = state.getKnowledge().page(pager.itemId, offset,
                    KNOWLEDGE_PAGE_SIZE);
                Platform.runLater(new Runnable() {
                    public void run() {
                        pager.area.setText(page.getText());
                        pager.label.setText("Page " + page.getPageNumber() + " of "
                            + page.getPageCount() + " · " + page.getTotalLength() + " chars");
                        pager.offset = page.getOffset();
                        pager.pageSize = page.getPageSize();
                        pager.previous.setDisable(!page.hasPrevious());
                        pager.next.setDisable(!page.hasNext());
                    }
                });
            }
        }, errors);
    }

    private void loadRelatedHits(final KnowledgeItem item, final VBox box) {
        final String query = item.getTitle().trim();
        if (query.length() == 0) {
            box.getChildren().add(Ui.muted("No related messages found."));
            return;
        }
        background.submit("Finding related messages...", new RelatedHitsWork(query, box), errors);
    }

    private void showRelatedHits(VBox box, List<SearchHit> hits) {
        if (hits.isEmpty()) {
            box.getChildren().add(Ui.muted("No related messages found."));
            return;
        }
        for (int index = 0; index < hits.size(); index++) {
            SearchHit hit = hits.get(index);
            Label row = new Label("· " + hit.getSnippet());
            row.setWrapText(true);
            row.getStyleClass().add("library-tag");
            box.getChildren().add(row);
        }
    }

    private final class RelatedHitsWork implements LibraryBackground.Work {
        private final String query;
        private final VBox box;

        private RelatedHitsWork(String query, VBox box) {
            this.query = query;
            this.box = box;
        }

        public void run() {
            SearchQuery search = new SearchQuery();
            search.setText(query);
            search.setLimit(5);
            final List<SearchHit> hits = state.getSearch().search(search);
            Platform.runLater(new Runnable() {
                public void run() {
                    showRelatedHits(box, hits);
                }
            });
        }
    }

    private final class PreviewPager {
        private final UUID itemId;
        private final TextArea area;
        private final Label label;
        private final Button previous;
        private final Button next;
        private int offset;
        private int pageSize;

        private PreviewPager(UUID itemId, TextArea area, Label label, Button previous,
                             Button next) {
            this.itemId = itemId;
            this.area = area;
            this.label = label;
            this.previous = previous;
            this.next = next;
            this.offset = 0;
            this.pageSize = KNOWLEDGE_PAGE_SIZE;
        }
    }

    void showConversation(final SearchHit hit) {
        // The search hit carries only a snippet, so the full message is loaded by id.
        background.submit("Loading conversation message...", new LibraryBackground.Work() {
            public void run() {
                List<ChatMessage> messages = state.getConversations().messages(
                    hit.getConversationId(), 5000, Long.MAX_VALUE);
                ChatMessage found = null;
                for (int index = 0; index < messages.size(); index++) {
                    if (hit.getMessageId().equals(messages.get(index).getId())) {
                        found = messages.get(index);
                        break;
                    }
                }
                final String body = found == null ? hit.getSnippet() : found.getText();
                final boolean complete = found != null;
                Platform.runLater(new Runnable() {
                    public void run() {
                        showConversationDialog(hit, body, complete);
                    }
                });
            }
        }, errors);
    }

    private void showConversationDialog(SearchHit hit, String body, boolean complete) {
        Alert dialog = new Alert(Alert.AlertType.INFORMATION);
        dialog.setTitle("Conversation message");
        dialog.setHeaderText("Conversation · " + hit.getRole()
            + (complete ? "" : " · snippet only"));
        TextArea area = new TextArea(body);
        area.setEditable(false);
        area.setWrapText(true);
        area.setPrefRowCount(12);
        if (!complete) {
            area.setText(body + "\n\nThe full message is no longer available; "
                + "this is the search snippet.");
        }
        dialog.getDialogPane().setContent(area);
        dialog.initOwner(host.ownerWindow());
        ThemeManager.install(dialog, state);
        dialog.showAndWait();
    }
}
