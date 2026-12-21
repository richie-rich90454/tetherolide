package com.tetherolide.ui.providers;

import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.provider.ProviderHealth;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Pure text helpers for the Providers view: account rows, model columns,
 * health lines and form validation. They never touch JavaFX or a database, so
 * they can be tested without starting the toolkit.
 */
final class ProviderRows {

    /** No field blocks submission. */
    static final int FIELD_NONE = -1;
    static final int FIELD_PROVIDER = 0;
    static final int FIELD_ENDPOINT = 1;
    static final int FIELD_AUTHORIZE_URL = 2;
    static final int FIELD_TOKEN_URL = 3;
    static final int FIELD_CLIENT_ID = 4;
    static final int FIELD_REDIRECT_URI = 5;

    private ProviderRows() {
    }

    /** Screen-reader summary of an account row: provider, endpoint, state and model count. */
    static String accountAccessibleText(ProviderAccount account, int modelCount) {
        if (account == null) {
            return "";
        }
        String endpoint = account.getEndpoint();
        String target = endpoint == null || endpoint.length() == 0
            ? "default endpoint" : endpoint;
        return account.getDisplayName() + ", provider " + account.getProviderId()
            + ", endpoint " + target + ", " + stateLine(account, modelCount);
    }

    /** One line naming the provider and endpoint of an account. */
    static String providerLine(ProviderAccount account) {
        if (account == null) {
            return "";
        }
        String endpoint = account.getEndpoint();
        if (endpoint == null || endpoint.length() == 0) {
            return account.getProviderId();
        }
        return account.getProviderId() + " - " + endpoint;
    }

    /** Human label for one stored authentication type. */
    static String authLabel(String authType) {
        if ("api-key".equals(authType)) {
            return "API key";
        }
        if ("oauth-authorization-code-pkce".equals(authType)) {
            return "OAuth (PKCE)";
        }
        if ("device-code".equals(authType)) {
            return "Device code";
        }
        if ("none".equals(authType) || authType == null || authType.length() == 0) {
            return "No authentication";
        }
        return authType;
    }

    /** True when the account has a recorded authentication or request failure. */
    static boolean hasProblem(ProviderAccount account) {
        return account != null && (account.getAuthErrorKind().length() > 0
            || account.getLastErrorKind().length() > 0);
    }

    /** Compact state used in an account row: auth mode, model count and last outcome. */
    static String stateLine(ProviderAccount account, int modelCount) {
        if (account == null) {
            return "";
        }
        String line = authLabel(account.getAuthType()) + " - " + modelCountText(modelCount);
        if (account.getAuthErrorKind().length() > 0) {
            line = line + " - auth " + errorLabel(account.getAuthErrorKind());
        } else if (account.getLastErrorKind().length() > 0) {
            line = line + " - " + errorLabel(account.getLastErrorKind());
        } else if (account.getLastSuccessAt() > 0) {
            line = line + " - ok";
        }
        return line;
    }

    /** Full health sentence for the detail pane. */
    static String healthLine(ProviderAccount account, ProviderHealth health) {
        String line;
        if (health == null || ProviderHealth.UNKNOWN.equals(health.getState())) {
            line = "Health not checked";
        } else if (health.isHealthy()) {
            line = "Healthy";
        } else {
            line = "Unhealthy";
            String message = health.getMessage();
            if (message != null && message.length() > 0) {
                line = line + ": " + message;
            }
        }
        if (health != null && health.getCheckedAt() > 0) {
            line = line + " - " + timestamp(health.getCheckedAt());
        }
        if (account != null && account.getQuotaNote().length() > 0) {
            line = line + " - " + account.getQuotaNote();
        }
        return line;
    }

    static String modelCountText(int count) {
        if (count < 0) {
            return "models unknown";
        }
        if (count == 0) {
            return "no models";
        }
        if (count == 1) {
            return "1 model";
        }
        return count + " models";
    }

    /** Comma-separated capability names, or "text" when nothing extra is known. */
    static String capabilityText(ModelDescriptor model) {
        ModelCapabilities capabilities = model == null ? null : model.getCapabilities();
        if (capabilities == null) {
            return "text";
        }
        StringBuilder text = new StringBuilder();
        appendCapability(text, "stream", capabilities.isStreamingKnown()
            && capabilities.isStreaming());
        appendCapability(text, "tools", capabilities.isToolsKnown()
            && capabilities.isTools());
        appendCapability(text, "json", capabilities.isStructuredOutputKnown()
            && capabilities.isStructuredOutput());
        appendCapability(text, "reasoning", capabilities.isReasoningKnown()
            && capabilities.isReasoning());
        appendCapability(text, "vision", capabilities.isVisionKnown()
            && capabilities.isVision());
        appendCapability(text, "cache", capabilities.isPromptCachingKnown()
            && capabilities.isPromptCaching());
        appendCapability(text, "audio", capabilities.isAudioKnown()
            && capabilities.isAudio());
        appendCapability(text, "video", capabilities.isVideoKnown()
            && capabilities.isVideo());
        appendCapability(text, "docs", capabilities.isDocumentKnown()
            && capabilities.isDocument());
        if (text.length() == 0) {
            return "text";
        }
        return text.toString();
    }

    private static void appendCapability(StringBuilder text, String name, boolean present) {
        if (!present) {
            return;
        }
        if (text.length() > 0) {
            text.append(", ");
        }
        text.append(name);
    }

    /** Short context-window label: 128k, 2M, or unknown. */
    static String contextText(long contextWindow) {
        if (contextWindow <= 0) {
            return "unknown";
        }
        if (contextWindow >= 1000000L) {
            return (contextWindow / 1000000L) + "M";
        }
        if (contextWindow >= 1000L) {
            return (contextWindow / 1000L) + "k";
        }
        return String.valueOf(contextWindow);
    }

    static String availabilityText(ModelDescriptor model) {
        String status = model == null ? "" : model.getAvailabilityStatus();
        if (status == null || status.length() == 0 || "available".equals(status)) {
            return "Available";
        }
        if ("unavailable".equals(status)) {
            return "Unavailable";
        }
        return status.substring(0, 1).toUpperCase() + status.substring(1);
    }

    /** Case-insensitive match across the model id, provider, capabilities and availability. */
    static boolean matches(ModelDescriptor model, String query) {
        if (model == null) {
            return false;
        }
        if (query == null || query.trim().length() == 0) {
            return true;
        }
        String needle = query.trim().toLowerCase();
        return contains(model.getId(), needle)
            || contains(model.getDisplayName(), needle)
            || contains(model.getProviderId(), needle)
            || contains(capabilityText(model), needle)
            || contains(availabilityText(model), needle);
    }

    private static boolean contains(String text, String needle) {
        return text != null && text.toLowerCase().contains(needle);
    }

    /** Inline form validation; an empty string means the form may be submitted. */
    static String validationMessage(String provider, String endpoint, String mode,
            String authorizeUrl, String tokenUrl, String clientId, String redirectUri) {
        return messageFor(firstInvalidField(provider, endpoint, mode, authorizeUrl,
            tokenUrl, clientId, redirectUri));
    }

    /**
     * Index of the first field that blocks submission, or {@link #FIELD_NONE}. The
     * form uses it to attach the message to the control that needs fixing.
     */
    static int firstInvalidField(String provider, String endpoint, String mode,
            String authorizeUrl, String tokenUrl, String clientId, String redirectUri) {
        if (provider == null || provider.length() == 0) {
            return FIELD_PROVIDER;
        }
        if (endpoint != null && endpoint.trim().length() > 0 && !isHttpUrl(endpoint.trim())) {
            return FIELD_ENDPOINT;
        }
        if (!isOAuthMode(mode)) {
            return FIELD_NONE;
        }
        if (!"device-code".equals(mode) && isEmpty(authorizeUrl)) {
            return FIELD_AUTHORIZE_URL;
        }
        if (isEmpty(tokenUrl)) {
            return FIELD_TOKEN_URL;
        }
        if (isEmpty(clientId)) {
            return FIELD_CLIENT_ID;
        }
        if ("oauth-authorization-code-pkce".equals(mode) && isEmpty(redirectUri)) {
            return FIELD_REDIRECT_URI;
        }
        return FIELD_NONE;
    }

    /** The inline message for one invalid field index; empty when nothing is wrong. */
    static String messageFor(int field) {
        switch (field) {
            case FIELD_PROVIDER:
                return "Choose a provider first.";
            case FIELD_ENDPOINT:
                return "The endpoint must start with http:// or https://.";
            case FIELD_AUTHORIZE_URL:
                return "Enter the authorization URL from the provider documentation.";
            case FIELD_TOKEN_URL:
                return "Enter the token URL from the provider documentation.";
            case FIELD_CLIENT_ID:
                return "Enter the client ID.";
            case FIELD_REDIRECT_URI:
                return "Enter the redirect URI.";
            default:
                return "";
        }
    }

    static boolean isOAuthMode(String mode) {
        return mode != null && !"api-key".equals(mode);
    }

    private static boolean isHttpUrl(String value) {
        return value.startsWith("http://") || value.startsWith("https://");
    }

    private static boolean isEmpty(String value) {
        return value == null || value.trim().length() == 0;
    }

    /** Turns a normalized error kind into a short, credential-free label. */
    static String errorLabel(String kind) {
        if (kind == null || kind.length() == 0) {
            return "";
        }
        String value = kind.trim().toLowerCase();
        if (value.contains("auth") || "rejected".equals(value)) {
            return "authentication";
        }
        if (value.contains("rate") || value.contains("quota")) {
            return "rate limit";
        }
        if (value.contains("missing")) {
            return "missing credentials";
        }
        if (value.contains("unavailable") || value.contains("network")
                || value.contains("timeout")) {
            return "unavailable";
        }
        return kind;
    }

    /** Local date and time for a stored millisecond timestamp; empty when unset. */
    static String timestamp(long millis) {
        if (millis <= 0) {
            return "";
        }
        DateTimeFormatter format = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
        return format.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()));
    }
}
