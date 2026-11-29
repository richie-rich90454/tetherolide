package com.tetherolide.bootstrap;

import com.tetherolide.TetherolideApp;
import javafx.application.Application;

/** Plain main class so packaged and classpath launches share one entry point. */
public final class Launcher {

    private Launcher() {
    }

    public static void main(String[] args) {
        Application.launch(TetherolideApp.class, args);
    }
}
