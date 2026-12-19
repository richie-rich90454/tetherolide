package com.tetherolide.ui.integrations;

import com.tetherolide.plugin.PluginDescriptor;
import com.tetherolide.plugin.PluginTrustStatus;
import com.tetherolide.ui.components.Ui;
import javafx.scene.layout.VBox;

/** Trust explanations and per-plugin trust labels for the Integrations view. */
final class TrustContent {

    private TrustContent() {
    }

    static String status(PluginDescriptor descriptor, boolean allowUnsigned) {
        PluginTrustStatus trust = descriptor.getTrustStatus();
        if (trust == PluginTrustStatus.SIGNED_TRUSTED) {
            return "Signed: trusted key";
        }
        if (trust == PluginTrustStatus.SIGNED_UNKNOWN_KEY) {
            return "Signed: unknown key";
        }
        if (trust == PluginTrustStatus.INVALID_SIGNATURE) {
            return "Invalid signature";
        }
        if (allowUnsigned) {
            return "Unsigned (allowed by setting)";
        }
        return "Unsigned";
    }

    static VBox render() {
        VBox box = new VBox(8);
        box.getChildren().add(Ui.muted(
            "MCP servers are local child processes (stdio) or HTTP/SSE endpoints reached "
            + "over JSON-RPC; treat every configured server as trusted code."));
        box.getChildren().add(Ui.muted(
            "Plugins are trusted only when their Ed25519 manifest signature matches a key "
            + "you imported; the manifest hash is then checked as defense in depth."));
        box.getChildren().add(Ui.muted(
            "Unsigned plugins run only when plugin.allowUnsigned is enabled, and are "
            + "marked with a visible warning."));
        box.getChildren().add(Ui.muted(
            "Discovery never exposes tools from untrusted, unknown-key or invalid-signature plugins."));
        box.getChildren().add(Ui.muted(
            "Codex App Server is experimental and pinned to a specific interface version."));
        box.getChildren().add(Ui.muted(
            "A configured adapter is not a verified live integration; configuration "
            + "and availability are separate facts."));
        return box;
    }
}
