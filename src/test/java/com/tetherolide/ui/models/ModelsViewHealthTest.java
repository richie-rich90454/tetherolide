package com.tetherolide.ui.models;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.provider.ProviderHealth;
import org.junit.jupiter.api.Test;

/** Pure health and capability labels shown by the models view. */
public final class ModelsViewHealthTest {

    @Test
    public void healthLabelNeverInventsAState() {
        assertEquals("healthy", ModelsView.healthLabel(ProviderHealth.healthy(10)));
        assertEquals("unhealthy: HTTP 401 (authentication)",
            ModelsView.healthLabel(ProviderHealth.unhealthy("HTTP 401 (authentication)", 10)));
        assertEquals("unknown: Not checked yet",
            ModelsView.healthLabel(ProviderHealth.unknown("Not checked yet", 0)));
        assertEquals("unknown", ModelsView.healthLabel(null));
    }

    @Test
    public void capabilitySummaryListsOnlyKnownSupportedCapabilities() {
        ModelCapabilities capabilities = new ModelCapabilities();
        capabilities.setStreaming(true);
        capabilities.setTools(false);
        capabilities.setVision(true);
        assertEquals("streaming, vision", ModelsView.capabilitySummary(capabilities));
    }

    @Test
    public void capabilitySummaryIsExplicitWhenNothingIsKnown() {
        assertEquals("no capabilities reported",
            ModelsView.capabilitySummary(new ModelCapabilities()));
        assertEquals("no capabilities reported", ModelsView.capabilitySummary(null));
    }
}
