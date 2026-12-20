package com.tetherolide.bootstrap;

import com.tetherolide.app.AppState;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Headless startup check for platforms that cannot open a JavaFX window.
 *
 * <p>It opens and migrates the real application state, so native libraries, the
 * database and the runtime image are exercised without a display server.</p>
 */
public final class SmokeMain {

    private static final String DATA_DIR = "--data-dir=";

    private SmokeMain() {
    }

    public static void main(String[] args) throws Exception {
        Path data = AppState.defaultDataDirectory();
        for (int index = 0; index < args.length; index++) {
            if (args[index].startsWith(DATA_DIR)) {
                data = Paths.get(args[index].substring(DATA_DIR.length()));
            }
        }
        AppState state = AppState.create(data);
        try {
            System.out.println("SMOKE OK " + data.toAbsolutePath().normalize());
        } finally {
            state.close();
        }
    }
}
