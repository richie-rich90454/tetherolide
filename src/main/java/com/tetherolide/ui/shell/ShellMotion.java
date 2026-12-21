package com.tetherolide.ui.shell;

import com.tetherolide.app.AppState;
import javafx.animation.FadeTransition;
import javafx.animation.ParallelTransition;
import javafx.animation.TranslateTransition;
import javafx.scene.Node;
import javafx.util.Duration;

/** Reduced-motion preference and the shell's short entrance animation. */
final class ShellMotion {

    private static final int ANIMATION_MILLIS = 180;

    private final AppState state;
    private volatile boolean reducedMotion;

    ShellMotion(AppState stateValue) {
        this.state = stateValue;
    }

    void loadPreference() {
        try {
            state.getExecutor().submit(new MotionPreferenceTask());
        } catch (RuntimeException error) {
            // Keep full motion when the preference cannot be read.
            this.reducedMotion = false;
        }
    }

    void animate(Node node) {
        if (node == null || this.reducedMotion) {
            return;
        }
        FadeTransition fade = new FadeTransition(Duration.millis(ANIMATION_MILLIS), node);
        fade.setFromValue(0.4);
        fade.setToValue(1.0);
        TranslateTransition slide =
            new TranslateTransition(Duration.millis(ANIMATION_MILLIS), node);
        slide.setFromY(6);
        slide.setToY(0);
        ParallelTransition transition = new ParallelTransition(fade, slide);
        transition.play();
    }

    private class MotionPreferenceTask implements Runnable {
        public void run() {
            boolean value;
            try {
                value = "true".equalsIgnoreCase(
                    state.getSettings().get("ui.reducedMotion", "false"));
            } catch (RuntimeException error) {
                value = false;
            }
            reducedMotion = value;
        }
    }
}
