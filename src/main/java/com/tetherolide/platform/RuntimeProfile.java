package com.tetherolide.platform;

/** Selects an executor from the JVM feature version and an explicit opt-in flag. */
public class RuntimeProfile {

    public static final String FEATURE_PROPERTY = "java.specification.version";
    public static final String VIRTUAL_FLAG_PROPERTY = "tetherolide.virtualThreads";

    private static final String EXECUTOR_NAME = "tetherolide-executor";
    private static final int POOL_SIZE = 4;
    private static final int QUEUE_CAPACITY = 32;
    private static final int VIRTUAL_LIMIT = 64;
    private static final int VIRTUAL_FEATURE = 21;

    private final int featureVersion;
    private final boolean virtualEnabled;

    public static RuntimeProfile detect() {
        String feature = System.getProperty(FEATURE_PROPERTY, "17");
        String flag = System.getProperty(VIRTUAL_FLAG_PROPERTY, "false");
        return new RuntimeProfile(feature, Boolean.parseBoolean(flag));
    }

    public RuntimeProfile(String featureVersionValue, boolean virtualEnabledValue) {
        this.featureVersion = parseFeature(featureVersionValue);
        this.virtualEnabled = virtualEnabledValue;
    }

    /** Both returned executors share the same rejection, counting and shutdown contract. */
    public TaskExecutor createExecutor() {
        if (virtualThreadsEnabled()) {
            return new VirtualThreadExecutor(EXECUTOR_NAME, VIRTUAL_LIMIT);
        }
        return new BoundedPlatformExecutor(EXECUTOR_NAME, POOL_SIZE, QUEUE_CAPACITY);
    }

    public boolean virtualThreadsEnabled() {
        return virtualEnabled && featureVersion >= VIRTUAL_FEATURE
            && VirtualThreadExecutor.isAvailable();
    }

    public int featureVersion() {
        return featureVersion;
    }

    public static int currentFeatureVersion() {
        return parseFeature(System.getProperty(FEATURE_PROPERTY, "17"));
    }

    private static int parseFeature(String value) {
        if (value == null) {
            return 0;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException error) {
            return 0;
        }
    }
}
