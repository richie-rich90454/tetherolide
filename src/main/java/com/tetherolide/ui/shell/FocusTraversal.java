package com.tetherolide.ui.shell;

import java.util.List;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TabPane;

/** Finds the first control a keyboard user can act on inside a workspace. */
final class FocusTraversal {

    private FocusTraversal() {
    }

    static Node firstFocusable(Node node) {
        if (node == null || !node.isVisible()) {
            // why: nothing on this branch can take focus, and the caller stops.
            return null;
        }
        if (node.isFocusTraversable() && isMeaningful(node)) {
            return node;
        }
        if (node instanceof Parent) {
            List<Node> children = ((Parent) node).getChildrenUnmodifiable();
            for (int index = 0; index < children.size(); index++) {
                Node found = firstFocusable(children.get(index));
                if (found != null) {
                    return found;
                }
            }
        }
        // why: the subtree holds no focusable control.
        return null;
    }

    /** Panes that only host content are skipped in favour of a real control. */
    private static boolean isMeaningful(Node node) {
        return !(node instanceof ScrollPane) && !(node instanceof SplitPane)
            && !(node instanceof TabPane);
    }
}
