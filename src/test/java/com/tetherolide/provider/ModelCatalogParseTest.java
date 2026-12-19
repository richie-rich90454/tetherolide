package com.tetherolide.provider;

import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies the user-supplied catalog parser and the community overlay merge. */
public final class ModelCatalogParseTest {

    private static final String RICH = "{\"id\":\"rich-model\",\"display_name\":\"Rich Model\","
        + "\"context_length\":128000,\"input_modalities\":[\"text\",\"image\",\"audio\"],"
        + "\"output_modalities\":[\"text\"],\"cache_behavior\":\"automatic\","
        + "\"pricing\":{\"input_per_million\":\"3.5\",\"output_per_million\":\"7\","
        + "\"currency\":\"USD\"},\"capabilities\":{\"tools\":true,\"vision\":true,"
        + "\"audio\":true,\"document\":true}}";

    private static ProviderDescriptor descriptor() {
        ProviderDescriptor descriptor = new ProviderDescriptor();
        descriptor.setId("example");
        return descriptor;
    }

    private static ProviderAccount account() {
        ProviderAccount account = new ProviderAccount();
        account.setProviderId("example");
        return account;
    }

    @Test
    public void bareArrayIsParsedWithAllReportedFields() throws Exception {
        ProviderAccount account = account();
        ModelFactory.CatalogParse parsed = ModelFactory.parseCatalog(
            "[" + RICH + "]", descriptor(), account);
        Assertions.assertEquals(1, parsed.getEntryCount());
        Assertions.assertEquals(1, parsed.getModels().size());
        Assertions.assertEquals(0, parsed.getSkipped());
        Assertions.assertEquals(0, parsed.getErrors().size());
        ModelDescriptor model = parsed.getModels().get(0);
        Assertions.assertEquals("rich-model", model.getId());
        Assertions.assertEquals("Rich Model", model.getDisplayName());
        Assertions.assertEquals("example", model.getProviderId());
        Assertions.assertEquals(account.getId().toString(), model.getAccountId());
        Assertions.assertEquals(128000L, model.getContextWindow());
        Assertions.assertEquals("text,image,audio", model.getInputModalities());
        Assertions.assertEquals("text", model.getOutputModalities());
        Assertions.assertEquals("automatic", model.getCacheBehavior());
        Assertions.assertEquals("3.5", model.getInputPricePerMillion());
        Assertions.assertEquals("7", model.getOutputPricePerMillion());
        Assertions.assertEquals("USD", model.getPricingCurrency());
        Assertions.assertTrue(model.getCapabilities().isTools());
        Assertions.assertTrue(model.getCapabilities().isVision());
        Assertions.assertTrue(model.getCapabilities().isDocument());
        Assertions.assertEquals(RICH, model.getMetadataJson());
    }

    @Test
    public void wrappedShapesAreParsed() throws Exception {
        ModelFactory.CatalogParse data = ModelFactory.parseCatalog(
            "{\"data\":[" + RICH + "]}", descriptor(), account());
        ModelFactory.CatalogParse models = ModelFactory.parseCatalog(
            "{\"models\":[" + RICH + "]}", descriptor(), account());
        Assertions.assertEquals(1, data.getModels().size());
        Assertions.assertEquals(1, models.getModels().size());
        Assertions.assertEquals("rich-model", models.getModels().get(0).getId());
    }

    @Test
    public void invalidAndDuplicateEntriesAreReported() throws Exception {
        String json = "[" + RICH + "," + RICH + ",{\"name\":\"\"},{\"id\":\"bad\\u0000id\"}]";
        ModelFactory.CatalogParse parsed = ModelFactory.parseCatalog(
            json, descriptor(), account());
        Assertions.assertEquals(1, parsed.getModels().size());
        Assertions.assertEquals(3, parsed.getSkipped());
        Assertions.assertEquals(2, parsed.getErrors().size());
    }

    @Test
    public void emptyFileIsRejected() {
        Assertions.assertThrows(java.io.IOException.class, new EmptyCatalogCall());
    }

    private static final class EmptyCatalogCall implements org.junit.jupiter.api.function.Executable {
        public void execute() throws Throwable {
            ModelFactory.parseCatalog("   ", descriptor(), account());
        }
    }

    @Test
    public void overlayKeepsProviderReportedValuesAndFillsUnknownOnes() throws Exception {
        ModelDescriptor target = ModelFactory.parseCatalog(
            "[" + RICH + "]", descriptor(), account()).getModels().get(0);
        String overlay = "{\"display_name\":\"Community Name\",\"context_window\":999,"
            + "\"pricing\":{\"input\":\"0.1\"},"
            + "\"capabilities\":{\"reasoning\":true,\"tools\":false}}";
        Assertions.assertTrue(ModelFactory.applyOverlay(target, overlay));
        Assertions.assertEquals("Rich Model", target.getDisplayName());
        Assertions.assertEquals(128000L, target.getContextWindow());
        Assertions.assertEquals("3.5", target.getInputPricePerMillion());
        Assertions.assertTrue(target.getCapabilities().isTools());
        Assertions.assertTrue(target.getCapabilities().isReasoning());
    }

    @Test
    public void overlayFillsABareDescriptor() throws Exception {
        ModelDescriptor target = new ModelDescriptor();
        target.setId("bare-model");
        target.setDisplayName("bare-model");
        String overlay = "{\"display_name\":\"Nice Name\",\"context_window\":4096,"
            + "\"input_modalities\":[\"text\"],\"pricing\":{\"input_per_million\":\"1\"},"
            + "\"capabilities\":{\"tools\":true}}";
        Assertions.assertTrue(ModelFactory.applyOverlay(target, overlay));
        Assertions.assertEquals("Nice Name", target.getDisplayName());
        Assertions.assertEquals(4096L, target.getContextWindow());
        Assertions.assertEquals("text", target.getInputModalities());
        Assertions.assertEquals("1", target.getInputPricePerMillion());
        Assertions.assertTrue(target.getCapabilities().isTools());
    }

    @Test
    public void overlayWithNothingNewReportsNoChange() throws Exception {
        ModelDescriptor target = new ModelDescriptor();
        target.setId("bare-model");
        Assertions.assertFalse(ModelFactory.applyOverlay(target, "{\"context_window\":0}"));
    }
}
