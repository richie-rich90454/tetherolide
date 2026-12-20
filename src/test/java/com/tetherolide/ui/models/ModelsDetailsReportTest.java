package com.tetherolide.ui.models;

import com.tetherolide.domain.ModelCapabilities;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Capability reporting never turns an unknown value into support. */
public final class ModelsDetailsReportTest {

    @Test
    public void unknownCapabilitiesAreReportedAsUnknown() {
        Assertions.assertEquals("unknown", ModelDetailsPanel.reported(null, 0));
        ModelCapabilities capabilities = new ModelCapabilities();
        Assertions.assertEquals("unknown", ModelDetailsPanel.reported(capabilities, 0));
        Assertions.assertEquals("unknown", ModelDetailsPanel.reported(capabilities, 99));
    }

    @Test
    public void knownCapabilitiesReportYesOrNo() {
        ModelCapabilities capabilities = new ModelCapabilities();
        capabilities.setStreaming(true);
        capabilities.setStreamingKnown(true);
        capabilities.setTools(false);
        capabilities.setToolsKnown(true);
        Assertions.assertEquals("yes", ModelDetailsPanel.reported(capabilities, 0));
        Assertions.assertEquals("no", ModelDetailsPanel.reported(capabilities, 1));
        Assertions.assertEquals("unknown", ModelDetailsPanel.reported(capabilities, 4));
    }
}
