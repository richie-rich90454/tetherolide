package com.tetherolide.ui.markdown;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import javafx.collections.ObservableList;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;

/** Behavior tests for the TextFlow Markdown renderer. */
class MarkdownRendererTest {

    @Test
    void headingsProduceLevelStyleClasses() {
        Parent root = MarkdownRenderer.render("# Title\n\n## Subtitle\n###### Six");
        VBox box = (VBox) root;
        assertEquals(3, box.getChildren().size());
        TextFlow first = (TextFlow) box.getChildren().get(0);
        TextFlow second = (TextFlow) box.getChildren().get(1);
        TextFlow sixth = (TextFlow) box.getChildren().get(2);
        assertTrue(first.getStyleClass().contains("md-heading-1"));
        assertTrue(second.getStyleClass().contains("md-heading-2"));
        assertTrue(sixth.getStyleClass().contains("md-heading-6"));
        assertEquals("Title", flowText(first));
        assertEquals("Subtitle", flowText(second));
        assertEquals("Six", flowText(sixth));
    }

    @Test
    void inlineFormattingIsCoalescedAndStyled() {
        Parent root = MarkdownRenderer.render(
            "plain **bold** and *italic* and `code` and ***both***");
        TextFlow flow = (TextFlow) ((VBox) root).getChildren().get(0);
        assertEquals("plain bold and italic and code and both", flowText(flow));
        assertEquals(8, flow.getChildren().size());
        ArrayList<Text> bold = textsWithStyle(root, "md-bold");
        ArrayList<Text> italic = textsWithStyle(root, "md-italic");
        ArrayList<Text> code = textsWithStyle(root, "md-inline-code");
        assertEquals(2, bold.size());
        assertEquals(2, italic.size());
        assertEquals(1, code.size());
        assertEquals("code", code.get(0).getText());
    }

    @Test
    void codeFenceCarriesOptionalLanguageAndBody() {
        Parent root = MarkdownRenderer.render("```java\nint x = 1;\n```");
        TextFlow block = (TextFlow) ((VBox) root).getChildren().get(0);
        assertTrue(block.getStyleClass().contains("md-code-block"));
        ArrayList<Text> language = textsWithStyle(root, "md-code-lang");
        assertEquals(1, language.size());
        assertEquals("java", language.get(0).getText());
        assertTrue(hasText(root, "int x = 1;"));

        Parent plain = MarkdownRenderer.render("```\nbody\n```");
        assertEquals(0, textsWithStyle(plain, "md-code-lang").size());
        assertTrue(hasText(plain, "body"));
    }

    @Test
    void linksKeepUrlOnStyledText() {
        Parent root = MarkdownRenderer.render("See [docs](https://example.com/a) now");
        ArrayList<Text> links = textsWithStyle(root, "md-link");
        assertEquals(1, links.size());
        assertEquals("docs", links.get(0).getText());
        assertEquals("https://example.com/a", links.get(0).getUserData());
        assertEquals("See docs now", flowText((TextFlow) ((VBox) root).getChildren().get(0)));
    }

    @Test
    void listsQuotesAndRulesUseDistinctBlocks() {
        Parent root = MarkdownRenderer.render(
            "- one\n- two\n1. first\n2. second\n> quoted\n\n---");
        VBox box = (VBox) root;
        assertEquals(4, box.getChildren().size());
        VBox bullets = (VBox) box.getChildren().get(0);
        VBox numbered = (VBox) box.getChildren().get(1);
        TextFlow quote = (TextFlow) box.getChildren().get(2);
        assertTrue(bullets.getStyleClass().contains("md-list"));
        assertTrue(numbered.getStyleClass().contains("md-list"));
        assertEquals(2, bullets.getChildren().size());
        assertEquals(2, numbered.getChildren().size());
        assertEquals("\u2022 one", flowText((TextFlow) bullets.getChildren().get(0)));
        assertEquals("1. first", flowText((TextFlow) numbered.getChildren().get(0)));
        assertTrue(quote.getStyleClass().contains("md-quote"));
        assertEquals("quoted", flowText(quote));
        assertTrue(box.getChildren().get(3) instanceof Region);
        assertTrue(box.getChildren().get(3).getStyleClass().contains("md-rule"));
    }

    @Test
    void characterLimitTruncatesWithMarker() {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < 5000; index++) {
            builder.append('a');
        }
        Parent root = MarkdownRenderer.render(builder.toString());
        VBox box = (VBox) root;
        assertEquals(2, box.getChildren().size());
        assertEquals(MarkdownRenderer.MAX_CHARACTERS,
            flowText((TextFlow) box.getChildren().get(0)).length());
        assertTrue(hasText(root, MarkdownRenderer.TRUNCATION_MARKER));
    }

    @Test
    void nodeLimitBoundsTokenHeavyInput() {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < 1000; index++) {
            builder.append("*x* ");
        }
        Parent root = MarkdownRenderer.render(builder.toString());
        assertTrue(countNodes(root) <= MarkdownRenderer.MAX_NODES);
        assertTrue(hasText(root, MarkdownRenderer.TRUNCATION_MARKER));
    }

    @Test
    void plainTextIsLiteralAndMarkdownEscapesWork() {
        Parent root = MarkdownRenderer.render("<script>alert(1)</script> & \\*not italic\\*");
        ArrayList<Text> all = new ArrayList<Text>();
        collectAllTexts(root, all);
        assertEquals(1, all.size());
        assertEquals("<script>alert(1)</script> & *not italic*", all.get(0).getText());
        assertTrue(all.get(0).getStyleClass().contains("md-text"));
    }

    @Test
    void paragraphsKeepLineBreaks() {
        Parent root = MarkdownRenderer.render("first\nsecond\nthird");
        VBox box = (VBox) root;
        assertEquals(1, box.getChildren().size());
        TextFlow flow = (TextFlow) box.getChildren().get(0);
        assertTrue(flow.getStyleClass().contains("md-paragraph"));
        assertEquals("first\nsecond\nthird", flowText(flow));
    }

    @Test
    void intoReplacesExistingChildren() {
        VBox container = new VBox();
        container.getChildren().add(new Text("stale"));
        MarkdownRenderer.into(container, "# New");
        assertEquals(1, container.getChildren().size());
        assertEquals("New", flowText((TextFlow) container.getChildren().get(0)));
    }

    @Test
    void nullInputRendersEmptyRoot() {
        Parent root = MarkdownRenderer.render(null);
        assertEquals(0, ((VBox) root).getChildren().size());
        assertFalse(hasText(root, MarkdownRenderer.TRUNCATION_MARKER));
    }

    private static String flowText(TextFlow flow) {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < flow.getChildren().size(); index++) {
            Node child = flow.getChildren().get(index);
            if (child instanceof Text) {
                builder.append(((Text) child).getText());
            }
        }
        return builder.toString();
    }

    private static void collectTexts(Node node, String style, ArrayList<Text> result) {
        if (node instanceof Text) {
            Text text = (Text) node;
            if (text.getStyleClass().contains(style)) {
                result.add(text);
            }
            return;
        }
        if (node instanceof Parent) {
            ObservableList<Node> children = ((Parent) node).getChildrenUnmodifiable();
            for (int index = 0; index < children.size(); index++) {
                collectTexts(children.get(index), style, result);
            }
        }
    }

    private static ArrayList<Text> textsWithStyle(Node root, String style) {
        ArrayList<Text> result = new ArrayList<Text>();
        collectTexts(root, style, result);
        return result;
    }

    private static void collectAllTexts(Node node, ArrayList<Text> result) {
        if (node instanceof Text) {
            result.add((Text) node);
            return;
        }
        if (node instanceof Parent) {
            ObservableList<Node> children = ((Parent) node).getChildrenUnmodifiable();
            for (int index = 0; index < children.size(); index++) {
                collectAllTexts(children.get(index), result);
            }
        }
    }

    private static boolean hasText(Node root, String content) {
        ArrayList<Text> all = new ArrayList<Text>();
        collectAllTexts(root, all);
        for (int index = 0; index < all.size(); index++) {
            if (content.equals(all.get(index).getText())) {
                return true;
            }
        }
        return false;
    }

    private static int countNodes(Node node) {
        int count = 1;
        if (node instanceof Parent) {
            ObservableList<Node> children = ((Parent) node).getChildrenUnmodifiable();
            for (int index = 0; index < children.size(); index++) {
                count += countNodes(children.get(index));
            }
        }
        return count;
    }
}
