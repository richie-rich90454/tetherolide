package com.tetherolide.ui.markdown;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import javafx.collections.ObservableList;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.text.Text;
import org.junit.jupiter.api.Test;

/** Guards the bounded, dependency-free code tokenizer. */
class CodeHighlightingTest {

    @Test
    void tokenTextAlwaysReconstructsTheSource() {
        String[] languages = new String[] {"java", "json", "sql", "bash"};
        String[] samples = new String[] {
            "public class A {\n  // note\n  int x = 42;\n  String s = \"hi\";\n}",
            "{\"a\": 1, \"b\": true, \"c\": null}",
            "SELECT id FROM t -- comment\nWHERE id = 7 AND name = 'x';",
            "echo \"hello\" # note\nif [ -f x ]; then\n  count=5\nfi"
        };
        for (int index = 0; index < samples.length; index++) {
            assertEquals(samples[index], joinText(MarkdownRenderer.highlight(
                languages[index], samples[index])));
        }
    }

    @Test
    void javaTokensGetDistinctStyles() {
        List<MarkdownRenderer.CodeToken> tokens = MarkdownRenderer.highlight("java",
            "int x = 1;\n// note\nString s = \"hi\";");
        assertTrue(hasStyle(tokens, "md-code-keyword"));
        assertTrue(hasStyle(tokens, "md-code-number"));
        assertTrue(hasStyle(tokens, "md-code-comment"));
        assertTrue(hasStyle(tokens, "md-code-string"));
    }

    @Test
    void sqlKeywordsAreCaseInsensitive() {
        List<MarkdownRenderer.CodeToken> tokens = MarkdownRenderer.highlight("sql",
            "select * from t");
        int keywords = 0;
        for (int index = 0; index < tokens.size(); index++) {
            if ("md-code-keyword".equals(tokens.get(index).getStyle())) {
                keywords++;
            }
        }
        assertEquals(2, keywords);
    }

    @Test
    void unknownLanguageStaysOnePlainToken() {
        List<MarkdownRenderer.CodeToken> tokens = MarkdownRenderer.highlight("haskell",
            "main = putStrLn \"hi\"");
        assertEquals(1, tokens.size());
        assertNull(tokens.get(0).getStyle());
        assertEquals("main = putStrLn \"hi\"", tokens.get(0).getText());
    }

    @Test
    void tokenCountIsBoundedAndLossless() {
        StringBuilder source = new StringBuilder();
        for (int index = 0; index < 300; index++) {
            source.append("int value").append(index).append(" = ").append(index).append(";\n");
        }
        String input = source.toString();
        List<MarkdownRenderer.CodeToken> tokens = MarkdownRenderer.highlight("java", input);
        assertTrue(tokens.size() <= MarkdownRenderer.MAX_HIGHLIGHT_TOKENS);
        assertEquals(input, joinText(tokens));
    }

    @Test
    void multiLineFenceRendersStyledSpans() {
        Parent root = MarkdownRenderer.render("```java\nint a = 1;\nint b = 2;\n```");
        ArrayList<Text> texts = new ArrayList<Text>();
        collect(root, texts);
        boolean keyword = false;
        StringBuilder body = new StringBuilder();
        for (int index = 0; index < texts.size(); index++) {
            Text text = texts.get(index);
            body.append(text.getText());
            if (text.getStyleClass().contains("md-code-keyword")) {
                keyword = true;
            }
        }
        assertTrue(keyword);
        assertTrue(body.toString().contains("int a = 1;"));
        assertTrue(body.toString().contains("int b = 2;"));
    }

    @Test
    void singleLineFenceKeepsOnePlainTextNode() {
        Parent root = MarkdownRenderer.render("```java\nint x = 1;\n```");
        ArrayList<Text> texts = new ArrayList<Text>();
        collect(root, texts);
        boolean found = false;
        for (int index = 0; index < texts.size(); index++) {
            if ("int x = 1;".equals(texts.get(index).getText())) {
                found = true;
            }
        }
        assertTrue(found);
    }

    private static String joinText(List<MarkdownRenderer.CodeToken> tokens) {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < tokens.size(); index++) {
            builder.append(tokens.get(index).getText());
        }
        return builder.toString();
    }

    private static boolean hasStyle(List<MarkdownRenderer.CodeToken> tokens, String style) {
        for (int index = 0; index < tokens.size(); index++) {
            if (style.equals(tokens.get(index).getStyle())) {
                return true;
            }
        }
        return false;
    }

    private static void collect(Node node, ArrayList<Text> result) {
        if (node instanceof Text) {
            result.add((Text) node);
            return;
        }
        if (node instanceof Parent) {
            ObservableList<Node> children = ((Parent) node).getChildrenUnmodifiable();
            for (int index = 0; index < children.size(); index++) {
                collect(children.get(index), result);
            }
        }
    }
}
