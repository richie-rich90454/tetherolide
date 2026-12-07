package com.tetherolide.provider;

import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies that discovery payloads are parsed without inventing missing values. */
public final class ModelFactoryTest {

    @Test
    public void richPayloadIsParsed() throws Exception {
        String json = "{\"data\":[{\"id\":\"rich-model\",\"display_name\":\"Rich Model\","
            + "\"context_length\":128000,\"input_modalities\":[\"text\",\"image\",\"audio\"],"
            + "\"output_modalities\":[\"text\"],\"tokenizer_id\":\"tok-1\","
            + "\"cache_behavior\":\"automatic\",\"pricing\":{\"input_per_million\":\"3.5\","
            + "\"output_per_million\":\"7\",\"currency\":\"USD\"},"
            + "\"availability_status\":\"available\",\"metadata_schema_version\":2,"
            + "\"capabilities\":{\"tools\":true,\"vision\":true,\"audio\":true,"
            + "\"video\":false,\"document\":true},\"streaming\":true}]}";
        ProviderDescriptor descriptor = new ProviderDescriptor();
        descriptor.setId("example");
        ProviderAccount account = new ProviderAccount();
        account.setProviderId("example");

        List<ModelDescriptor> models = ModelFactory.fromArray(json, descriptor, account);
        Assertions.assertEquals(1, models.size());
        ModelDescriptor model = models.get(0);
        Assertions.assertEquals("rich-model", model.getId());
        Assertions.assertEquals("Rich Model", model.getDisplayName());
        Assertions.assertEquals("example", model.getProviderId());
        Assertions.assertEquals(account.getId().toString(), model.getAccountId());
        Assertions.assertEquals(128000L, model.getContextWindow());
        Assertions.assertEquals("text,image,audio", model.getInputModalities());
        Assertions.assertEquals("text", model.getOutputModalities());
        Assertions.assertEquals("tok-1", model.getTokenizerId());
        Assertions.assertEquals("automatic", model.getCacheBehavior());
        Assertions.assertEquals("3.5", model.getInputPricePerMillion());
        Assertions.assertEquals("7", model.getOutputPricePerMillion());
        Assertions.assertEquals("USD", model.getPricingCurrency());
        Assertions.assertEquals("available", model.getAvailabilityStatus());
        Assertions.assertEquals(2, model.getMetadataSchemaVersion());
        Assertions.assertTrue(model.getCapabilities().isTools());
        Assertions.assertTrue(model.getCapabilities().isVision());
        Assertions.assertTrue(model.getCapabilities().isAudio());
        Assertions.assertTrue(model.getCapabilities().isVideoKnown());
        Assertions.assertFalse(model.getCapabilities().isVideo());
        Assertions.assertTrue(model.getCapabilities().isDocument());
    }

    @Test
    public void absentFieldsRemainUnknown() throws Exception {
        String json = "{\"data\":[{\"id\":\"bare-model\"}]}";
        ProviderDescriptor descriptor = new ProviderDescriptor();
        descriptor.setId("example");

        List<ModelDescriptor> models = ModelFactory.fromArray(json, descriptor, null);
        Assertions.assertEquals(1, models.size());
        ModelDescriptor model = models.get(0);
        Assertions.assertEquals("bare-model", model.getId());
        Assertions.assertEquals("", model.getAccountId());
        Assertions.assertEquals(0L, model.getContextWindow());
        Assertions.assertEquals("", model.getInputModalities());
        Assertions.assertEquals("", model.getOutputModalities());
        Assertions.assertEquals("", model.getTokenizerId());
        Assertions.assertEquals("", model.getCacheBehavior());
        Assertions.assertEquals("", model.getInputPricePerMillion());
        Assertions.assertEquals("", model.getOutputPricePerMillion());
        Assertions.assertEquals("", model.getPricingCurrency());
        Assertions.assertEquals("", model.getAvailabilityStatus());
        Assertions.assertEquals(0, model.getMetadataSchemaVersion());
        Assertions.assertFalse(model.getCapabilities().isToolsKnown());
        Assertions.assertFalse(model.getCapabilities().isVisionKnown());
        Assertions.assertFalse(model.getCapabilities().isAudioKnown());
        Assertions.assertFalse(model.getCapabilities().isVideoKnown());
        Assertions.assertFalse(model.getCapabilities().isDocumentKnown());
        Assertions.assertTrue(model.getCapabilities().isStreaming());
    }
}
