package com.tetherolide.ui.models;

import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.provider.ProviderHealth;
import com.tetherolide.ui.components.TextFormat;
import java.util.ArrayList;
import java.util.UUID;

/**
 * Pure text, label and validation helpers shared by the Models workspace.
 * Free of JavaFX so every rule can be tested without starting a toolkit.
 */
final class ModelsText {

    private static final double COMPACT_WIDTH = 900;

    private ModelsText() {
    }

    /**
     * Case-insensitive substring match between the filter text and a model id.
     */
    static boolean matchesFilter(String query, String modelId) {
        String text = query == null ? "" : query.toLowerCase();
        if (text.length() == 0) {
            return true;
        }
        String id = modelId == null ? "" : modelId.toLowerCase();
        return id.contains(text);
    }

    /**
     * One-line health label with the provider message when it is not healthy.
     */
    static String healthLabel(ProviderHealth health) {
        if (health == null) {
            return "unknown";
        }
        String message = health.getMessage() == null ? "" : health.getMessage();
        if (ProviderHealth.HEALTHY.equals(health.getState())) {
            return "healthy";
        }
        if (ProviderHealth.UNHEALTHY.equals(health.getState())) {
            return message.length() == 0 ? "unhealthy" : "unhealthy: " + message;
        }
        return message.length() == 0 ? "unknown" : "unknown: " + message;
    }

    /**
     * Normalized capability summary; only explicitly reported capabilities are
     * listed so an unknown value is never presented as support.
     */
    static String capabilitySummary(ModelCapabilities capabilities) {
        if (capabilities == null) {
            return "no capabilities reported";
        }
        ArrayList<String> parts = new ArrayList<String>();
        addCapability(parts, "streaming", capabilities.isStreaming(),
            capabilities.isStreamingKnown());
        addCapability(parts, "tools", capabilities.isTools(), capabilities.isToolsKnown());
        addCapability(parts, "structured output", capabilities.isStructuredOutput(),
            capabilities.isStructuredOutputKnown());
        addCapability(parts, "reasoning", capabilities.isReasoning(),
            capabilities.isReasoningKnown());
        addCapability(parts, "vision", capabilities.isVision(), capabilities.isVisionKnown());
        addCapability(parts, "prompt caching", capabilities.isPromptCaching(),
            capabilities.isPromptCachingKnown());
        addCapability(parts, "audio", capabilities.isAudio(), capabilities.isAudioKnown());
        addCapability(parts, "video", capabilities.isVideo(), capabilities.isVideoKnown());
        addCapability(parts, "document", capabilities.isDocument(),
            capabilities.isDocumentKnown());
        if (parts.size() == 0) {
            return "no capabilities reported";
        }
        StringBuilder result = new StringBuilder();
        for (int index = 0; index < parts.size(); index++) {
            if (index > 0) {
                result.append(", ");
            }
            result.append(parts.get(index));
        }
        return result.toString();
    }

    private static void addCapability(ArrayList<String> target, String name, boolean value,
                                      boolean known) {
        if (known && value) {
            target.add(name);
        }
    }

    /**
     * Honest one-line labels for the per-account runtime state. Empty state is
     * reported as not recorded instead of being guessed.
     */
    static String lastErrorLabel(ProviderAccount account) {
        if (account == null || account.getLastErrorKind().length() == 0) {
            return "none recorded";
        }
        return account.getLastErrorKind() + " at " + timeLabel(account.getLastErrorAt());
    }

    static String lastSuccessLabel(ProviderAccount account) {
        if (account == null || account.getLastSuccessAt() <= 0L) {
            return "not recorded";
        }
        return timeLabel(account.getLastSuccessAt());
    }

    static String quotaLabel(ProviderAccount account) {
        if (account == null || account.getQuotaNote().length() == 0) {
            return "no quota note";
        }
        return account.getQuotaNote();
    }

    static String authLabel(ProviderAccount account) {
        if (account == null) {
            return "no auth activity recorded";
        }
        if (account.getAuthErrorKind().length() > 0) {
            return "error " + account.getAuthErrorKind() + " at "
                + timeLabel(account.getAuthErrorAt());
        }
        if (account.getAuthRefreshAt() > 0L) {
            return "refreshed at " + timeLabel(account.getAuthRefreshAt());
        }
        return "no auth activity recorded";
    }

    static String timeLabel(long epochMillis) {
        if (epochMillis <= 0L) {
            return "never";
        }
        return TextFormat.dateTime(epochMillis);
    }

    static UUID accountId(String value) {
        if (value == null || value.length() == 0) {
            // why: a blank value has no id.
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (RuntimeException invalid) {
            // why: the value is not a UUID.
            return null;
        }
    }

    /** Returns a user-facing problem with a manual entry, or null when it is valid. */
    static String manualEntryProblem(ProviderAccount account, String modelId,
                                     String displayName) {
        if (account == null) {
            return "Choose a provider account first.";
        }
        String trimmedId = modelId == null ? "" : modelId.trim();
        if (trimmedId.length() == 0) {
            return "Enter a model identifier.";
        }
        if (trimmedId.length() > 512) {
            return "Model identifier must be 512 characters or fewer.";
        }
        String trimmedName = displayName == null ? "" : displayName.trim();
        if (trimmedName.length() == 0) {
            return "Enter a display name.";
        }
        if (trimmedName.length() > 512) {
            return "Display name must be 512 characters or fewer.";
        }
        // why: the identifier and display name are valid.
        return null;
    }

    /** True when the page is narrow enough that fixed rows must stack vertically. */
    static boolean stacked(double width) {
        return width > 0 && width < COMPACT_WIDTH;
    }
}
