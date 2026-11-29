package com.tetherolide.platform;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class RuntimeProfileTest {

    @Test
    public void java17UsesPlatformExecutorWithoutTheFlag() {
        RuntimeProfile profile = new RuntimeProfile("17", false);
        Assertions.assertFalse(profile.virtualThreadsEnabled());
        TaskExecutor executor = profile.createExecutor();
        Assertions.assertTrue(executor instanceof BoundedPlatformExecutor);
        Assertions.assertEquals("tetherolide-executor", executor.name());
        executor.shutdown();
    }

    @Test
    public void flagDoesNotEnableVirtualThreadsOnJava17() {
        RuntimeProfile profile = new RuntimeProfile("17", true);
        Assertions.assertFalse(profile.virtualThreadsEnabled());
        TaskExecutor executor = profile.createExecutor();
        Assertions.assertTrue(executor instanceof BoundedPlatformExecutor);
        executor.shutdown();
    }

    @Test
    public void flagAndFeatureAreBothRequired() {
        RuntimeProfile withoutFlag = new RuntimeProfile("25", false);
        Assertions.assertFalse(withoutFlag.virtualThreadsEnabled());
        TaskExecutor platform = withoutFlag.createExecutor();
        Assertions.assertTrue(platform instanceof BoundedPlatformExecutor);
        platform.shutdown();
        if (VirtualThreadExecutor.isAvailable()) {
            RuntimeProfile withFlag = new RuntimeProfile("25", true);
            Assertions.assertTrue(withFlag.virtualThreadsEnabled());
            TaskExecutor virtual = withFlag.createExecutor();
            Assertions.assertTrue(virtual instanceof VirtualThreadExecutor);
            virtual.shutdown();
        }
    }

    @Test
    public void malformedFeatureVersionFallsBackToPlatform() {
        RuntimeProfile profile = new RuntimeProfile("not-a-number", true);
        Assertions.assertEquals(0, profile.featureVersion());
        Assertions.assertFalse(profile.virtualThreadsEnabled());
        TaskExecutor executor = profile.createExecutor();
        Assertions.assertTrue(executor instanceof BoundedPlatformExecutor);
        executor.shutdown();
    }

    @Test
    public void missingFeatureVersionFallsBackToPlatform() {
        RuntimeProfile profile = new RuntimeProfile(null, true);
        Assertions.assertEquals(0, profile.featureVersion());
        TaskExecutor executor = profile.createExecutor();
        Assertions.assertTrue(executor instanceof BoundedPlatformExecutor);
        executor.shutdown();
    }
}
