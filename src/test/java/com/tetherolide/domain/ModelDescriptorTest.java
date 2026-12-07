package com.tetherolide.domain;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies that new descriptors and capabilities start unknown. */
public final class ModelDescriptorTest {

    @Test
    public void newDescriptorKeepsMetadataUnknown() {
        ModelDescriptor descriptor = new ModelDescriptor();
        Assertions.assertEquals("", descriptor.getInputModalities());
        Assertions.assertEquals("", descriptor.getOutputModalities());
        Assertions.assertEquals("", descriptor.getTokenizerId());
        Assertions.assertEquals("", descriptor.getCacheBehavior());
        Assertions.assertEquals("", descriptor.getInputPricePerMillion());
        Assertions.assertEquals("", descriptor.getOutputPricePerMillion());
        Assertions.assertEquals("", descriptor.getPricingCurrency());
        Assertions.assertEquals("", descriptor.getAvailabilityStatus());
        Assertions.assertEquals(0, descriptor.getMetadataSchemaVersion());
    }

    @Test
    public void settingCapabilityMarksItKnownAndCanBeReset() {
        ModelCapabilities capabilities = new ModelCapabilities();
        Assertions.assertFalse(capabilities.isAudioKnown());
        Assertions.assertFalse(capabilities.isVideoKnown());
        Assertions.assertFalse(capabilities.isDocumentKnown());

        capabilities.setAudio(true);
        capabilities.setVideo(false);
        capabilities.setDocument(true);
        Assertions.assertTrue(capabilities.isAudio());
        Assertions.assertTrue(capabilities.isAudioKnown());
        Assertions.assertFalse(capabilities.isVideo());
        Assertions.assertTrue(capabilities.isVideoKnown());
        Assertions.assertTrue(capabilities.isDocument());
        Assertions.assertTrue(capabilities.isDocumentKnown());

        capabilities.setAudioKnown(false);
        Assertions.assertFalse(capabilities.isAudioKnown());
    }

    @Test
    public void nullMetadataSettersFallBackToUnknown() {
        ModelDescriptor descriptor = new ModelDescriptor();
        descriptor.setInputModalities(null);
        descriptor.setTokenizerId(null);
        descriptor.setPricingCurrency(null);
        Assertions.assertEquals("", descriptor.getInputModalities());
        Assertions.assertEquals("", descriptor.getTokenizerId());
        Assertions.assertEquals("", descriptor.getPricingCurrency());
    }
}
