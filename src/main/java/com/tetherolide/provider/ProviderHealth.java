package com.tetherolide.provider;

/**
 * Last known health of one provider account.
 *
 * Health is a point-in-time observation: adapters produce it, and
 * ProviderService records the most recent value per account together with the
 * time it was observed. Messages are credential-free.
 */
public class ProviderHealth {

    public static final String HEALTHY = "healthy";
    public static final String UNHEALTHY = "unhealthy";
    public static final String UNKNOWN = "unknown";

    private final String state;
    private final String message;
    private final long checkedAt;

    public ProviderHealth(String stateValue, String messageValue, long checkedAtValue) {
        this.state = stateValue == null ? UNKNOWN : stateValue;
        this.message = messageValue == null ? "" : messageValue;
        this.checkedAt = checkedAtValue;
    }

    public static ProviderHealth healthy(long checkedAt) {
        return new ProviderHealth(HEALTHY, "", checkedAt);
    }

    public static ProviderHealth unhealthy(String message, long checkedAt) {
        return new ProviderHealth(UNHEALTHY, message, checkedAt);
    }

    public static ProviderHealth unknown(String message, long checkedAt) {
        return new ProviderHealth(UNKNOWN, message, checkedAt);
    }

    public String getState() {
        return state;
    }

    public String getMessage() {
        return message;
    }

    public long getCheckedAt() {
        return checkedAt;
    }

    public boolean isHealthy() {
        return HEALTHY.equals(state);
    }
}
