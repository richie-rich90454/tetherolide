package com.tetherolide.plugin;

import java.io.IOException;

/**
 * One manifest dependency: a plugin id and an optional minimum version.
 * The manifest entry is either {@code "id"} or {@code "id@1.2.0"}.
 */
public final class PluginDependency {

    private final String id;
    private final String minimumVersion;

    private PluginDependency(String idValue, String minimumVersionValue) {
        this.id = idValue;
        this.minimumVersion = minimumVersionValue;
    }

    public static PluginDependency parse(String spec) throws IOException {
        if (spec == null || spec.trim().length() == 0) {
            throw new IOException("Plugin dependency is empty");
        }
        String text = spec.trim();
        int at = text.indexOf('@');
        String idValue;
        String versionValue;
        if (at < 0) {
            idValue = text;
            versionValue = "";
        } else {
            idValue = text.substring(0, at).trim();
            versionValue = text.substring(at + 1).trim();
            if (versionValue.length() == 0) {
                throw new IOException("Plugin dependency '" + text + "' has no version after '@'");
            }
        }
        if (idValue.length() == 0) {
            throw new IOException("Plugin dependency '" + text + "' has no id");
        }
        return new PluginDependency(idValue, versionValue);
    }

    public String getId() {
        return id;
    }

    public String getMinimumVersion() {
        return minimumVersion;
    }

    /** True when the installed version is at least the declared minimum. */
    public boolean isSatisfiedBy(String installedVersion) {
        if (minimumVersion.length() == 0) {
            return true;
        }
        return compareVersions(installedVersion, minimumVersion) >= 0;
    }

    /** Numeric dot comparison; a missing segment counts as zero. */
    public static int compareVersions(String left, String right) {
        String[] leftParts = normalizeVersion(left).split("\\.");
        String[] rightParts = normalizeVersion(right).split("\\.");
        int count = Math.max(leftParts.length, rightParts.length);
        for (int index = 0; index < count; index++) {
            String leftPart = index < leftParts.length ? leftParts[index] : "0";
            String rightPart = index < rightParts.length ? rightParts[index] : "0";
            int result = comparePart(leftPart, rightPart);
            if (result != 0) {
                return result;
            }
        }
        return 0;
    }

    private static String normalizeVersion(String value) {
        if (value == null) {
            return "0";
        }
        String text = value.trim();
        if (text.length() > 0 && (text.charAt(0) == 'v' || text.charAt(0) == 'V')) {
            text = text.substring(1);
        }
        int dash = text.indexOf('-');
        if (dash >= 0) {
            text = text.substring(0, dash);
        }
        return text.length() == 0 ? "0" : text;
    }

    private static int comparePart(String left, String right) {
        int leftNumber = numericPrefix(left);
        int rightNumber = numericPrefix(right);
        if (leftNumber >= 0 && rightNumber >= 0) {
            return Integer.compare(leftNumber, rightNumber);
        }
        return left.compareTo(right);
    }

    private static int numericPrefix(String part) {
        int end = 0;
        while (end < part.length() && Character.isDigit(part.charAt(end))) {
            end++;
        }
        if (end == 0) {
            return -1;
        }
        try {
            return Integer.parseInt(part.substring(0, end));
        } catch (NumberFormatException error) {
            return -1;
        }
    }
}
