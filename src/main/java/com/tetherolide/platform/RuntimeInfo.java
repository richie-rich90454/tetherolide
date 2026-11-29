package com.tetherolide.platform;

/** Plain runtime facts for diagnostics; no credentials or environment secrets. */
public class RuntimeInfo {

    private final String jvmVersion;
    private final String jvmVendor;
    private final String javafxPlatform;
    private final long maxHeapBytes;
    private final int processorCount;
    private final String osName;

    public static RuntimeInfo capture() {
        return new RuntimeInfo(
            System.getProperty("java.version", "unknown"),
            System.getProperty("java.vendor", "unknown"),
            System.getProperty("javafx.platform", "unknown"),
            Runtime.getRuntime().maxMemory(),
            Runtime.getRuntime().availableProcessors(),
            System.getProperty("os.name", "unknown"));
    }

    public RuntimeInfo(String jvmVersionValue, String jvmVendorValue,
                       String javafxPlatformValue, long maxHeapBytesValue,
                       int processorCountValue, String osNameValue) {
        this.jvmVersion = jvmVersionValue;
        this.jvmVendor = jvmVendorValue;
        this.javafxPlatform = javafxPlatformValue;
        this.maxHeapBytes = maxHeapBytesValue;
        this.processorCount = processorCountValue;
        this.osName = osNameValue;
    }

    public String getJvmVersion() {
        return jvmVersion;
    }

    public String getJvmVendor() {
        return jvmVendor;
    }

    public String getJavafxPlatform() {
        return javafxPlatform;
    }

    public long getMaxHeapBytes() {
        return maxHeapBytes;
    }

    public int getProcessorCount() {
        return processorCount;
    }

    public String getOsName() {
        return osName;
    }
}
