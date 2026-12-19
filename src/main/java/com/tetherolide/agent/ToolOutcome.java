package com.tetherolide.agent;

/** The bounded text and success verdict of one executed tool call. */
final class ToolOutcome {

    final String text;
    final boolean ok;

    ToolOutcome(String textValue, boolean okValue) {
        this.text = textValue;
        this.ok = okValue;
    }
}
