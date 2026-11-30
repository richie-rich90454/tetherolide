package com.tetherolide.provider.compatibility;

import java.util.ArrayList;

/** Collects fixture results and emits stable per-profile output. */
final class CompatibilityRecorder {

    private final ArrayList<CompatibilityResult> results = new ArrayList<CompatibilityResult>();

    void add(CompatibilityResult result) {
        results.add(result);
    }

    int size() {
        return results.size();
    }

    void print() {
        System.out.println("| Profile | Protocol | Discovery | Models | Streaming chat | Error path |");
        System.out.println("|---|---|---|---|---|---|");
        for (int index = 0; index < results.size(); index++) {
            CompatibilityResult result = results.get(index);
            System.out.println("| " + result.getId() + " | " + result.getProtocol() + " | "
                    + flag(result.isDiscoveryPass()) + " | " + result.getModelCount() + " | "
                    + flag(result.isChatPass()) + " | " + flag(result.isErrorPass()) + " |");
        }
        for (int index = 0; index < results.size(); index++) {
            CompatibilityResult result = results.get(index);
            System.out.println("[compat] " + result.getId() + " | " + result.getProtocol()
                    + " | discovery=" + flag(result.isDiscoveryPass())
                    + " | chat=" + flag(result.isChatPass()));
            System.out.println("[compat] " + result.getId() + " | error="
                    + flag(result.isErrorPass()) + " | models=" + result.getModelCount());
        }
    }

    ArrayList<CompatibilityResult> failures() {
        ArrayList<CompatibilityResult> failed = new ArrayList<CompatibilityResult>();
        for (int index = 0; index < results.size(); index++) {
            CompatibilityResult result = results.get(index);
            if (!result.allPassed()) {
                failed.add(result);
            }
        }
        return failed;
    }

    private static String flag(boolean value) {
        return value ? "PASS" : "FAIL";
    }
}
