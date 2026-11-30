package com.tetherolide.provider.compatibility;

/** One recorded adapter-family fixture result, without any credential text. */
final class CompatibilityResult {

    private final String id;
    private final String protocol;
    private final int modelCount;
    private final boolean discoveryPass;
    private final boolean chatPass;
    private final boolean errorPass;

    CompatibilityResult(String profileId, String profileProtocol, int models,
                        boolean discovery, boolean chat, boolean error) {
        id = profileId;
        protocol = profileProtocol;
        modelCount = models;
        discoveryPass = discovery;
        chatPass = chat;
        errorPass = error;
    }

    String getId() {
        return id;
    }

    String getProtocol() {
        return protocol;
    }

    int getModelCount() {
        return modelCount;
    }

    boolean isDiscoveryPass() {
        return discoveryPass;
    }

    boolean isChatPass() {
        return chatPass;
    }

    boolean isErrorPass() {
        return errorPass;
    }

    boolean allPassed() {
        return discoveryPass && chatPass && errorPass;
    }
}
