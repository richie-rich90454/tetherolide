package com.tetherolide.bootstrap;

import com.tetherolide.TetherolideApp;
import com.tetherolide.plugin.PluginKeyTool;
import javafx.application.Application;

/** Plain main class so packaged and classpath launches share one entry point. */
public final class Launcher {

    private Launcher() {
    }

    public static void main(String[] args) {
        // why: key management must work headless, before any JavaFX toolkit starts
        if (PluginKeyTool.handles(args)) {
            System.exit(PluginKeyTool.run(args));
        }
        Application.launch(TetherolideApp.class, args);
    }
}
