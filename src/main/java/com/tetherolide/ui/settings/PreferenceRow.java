package com.tetherolide.ui.settings;

import javafx.scene.Node;

/** One searchable settings row: its node and the text the preference search matches. */
final class PreferenceRow {

    private final Node node;
    private final String haystack;

    PreferenceRow(Node nodeValue, String haystackValue) {
        this.node = nodeValue;
        this.haystack = haystackValue;
    }

    Node node() {
        return node;
    }

    String haystack() {
        return haystack;
    }
}
