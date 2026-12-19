package com.tetherolide.plugin;

import com.tetherolide.platform.AppDataLocation;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * Command-line management of trusted plugin publisher keys. Dispatched by the
 * launcher before JavaFX starts, so it works headless and in packaged builds.
 */
public final class PluginKeyTool {

    public static final String USAGE =
        "Usage: tetherolide key <command>\n"
        + "  import <file>          trust a PEM or base64 Ed25519 public key\n"
        + "  list                   show trusted key fingerprints\n"
        + "  remove <keyId>         stop trusting one key\n"
        + "  fingerprint <file>     print the fingerprint of a public key file\n";

    private PluginKeyTool() {
    }

    public static boolean handles(String[] args) {
        if (args == null || args.length == 0) {
            return false;
        }
        return isCommand(args[0]);
    }

    private static boolean isCommand(String value) {
        return "import".equals(value) || "list".equals(value)
            || "remove".equals(value) || "fingerprint".equals(value);
    }

    /** Runs one command and returns the process exit code. */
    public static int run(String[] args) {
        if (args == null || args.length == 0 || !isCommand(args[0])) {
            System.out.print(USAGE);
            return 1;
        }
        String command = args[0];
        Path dataDirectory = dataDirectory();
        PluginTrustStore store = new PluginTrustStore(
            dataDirectory.resolve("plugin-trust.json"));
        try {
            if ("import".equals(command)) {
                return importKey(store, args);
            }
            if ("list".equals(command)) {
                return listKeys(store);
            }
            if ("remove".equals(command)) {
                return removeKey(store, args);
            }
            return fingerprint(args);
        } catch (IOException error) {
            System.err.println("Plugin key tool failed: " + error.getMessage());
            return 1;
        }
    }

    private static int importKey(PluginTrustStore store, String[] args) throws IOException {
        if (args.length < 2) {
            System.out.print(USAGE);
            return 1;
        }
        String text = new String(Files.readAllBytes(Paths.get(args[1])),
            StandardCharsets.UTF_8);
        PluginTrustStore.TrustedKey key = store.importKey(text);
        System.out.println("Trusted key " + key.getKeyId());
        return 0;
    }

    private static int listKeys(PluginTrustStore store) throws IOException {
        store.load();
        List<PluginTrustStore.TrustedKey> keys = store.keys();
        if (keys.isEmpty()) {
            System.out.println("No trusted plugin keys.");
            return 0;
        }
        for (int index = 0; index < keys.size(); index++) {
            PluginTrustStore.TrustedKey key = keys.get(index);
            System.out.println(key.getKeyId() + "  " + key.getAlgorithm());
        }
        return 0;
    }

    private static int removeKey(PluginTrustStore store, String[] args) throws IOException {
        if (args.length < 2) {
            System.out.print(USAGE);
            return 1;
        }
        store.load();
        if (!store.remove(args[1])) {
            System.err.println("No trusted key with fingerprint " + args[1]);
            return 1;
        }
        System.out.println("Removed key " + args[1].trim().toLowerCase(java.util.Locale.ROOT));
        return 0;
    }

    private static int fingerprint(String[] args) throws IOException {
        if (args.length < 2) {
            System.out.print(USAGE);
            return 1;
        }
        String text = new String(Files.readAllBytes(Paths.get(args[1])),
            StandardCharsets.UTF_8);
        System.out.println(PluginSignature.keyId(PluginTrustStore.decodePublicKey(text)));
        return 0;
    }

    /**
     * Mirrors the application's data directory choice without loading AppState,
     * so the key tool never initializes JavaFX or the database.
     */
    static Path dataDirectory() {
        Path preferred = AppDataLocation.detect().resolve();
        String override = System.getProperty(AppDataLocation.OVERRIDE_PROPERTY);
        if (override != null && override.length() > 0) {
            return preferred;
        }
        Path legacy = Paths.get(System.getProperty("user.home", ""), ".tetherolide");
        if (!Files.exists(preferred) && Files.exists(legacy)) {
            return legacy;
        }
        return preferred;
    }
}
