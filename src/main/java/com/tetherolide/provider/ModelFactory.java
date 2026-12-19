package com.tetherolide.provider;

import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Builds conservative model descriptors from provider discovery payloads. */
public final class ModelFactory {

    private ModelFactory() {
    }

    static List<ModelDescriptor> fromArray(String json, ProviderDescriptor descriptor,
                                           ProviderAccount account) throws IOException {
        ArrayList<ModelDescriptor> models = new ArrayList<ModelDescriptor>();
        Map<String, String> root = Json.object(json);
        String arrayText = first(root.get("data"), root.get("models"));
        if (arrayText.length() == 0) {
            return models;
        }
        List<String> entries = Json.elements(arrayText);
        for (int index = 0; index < entries.size(); index++) {
            String raw = entries.get(index);
            Map<String, String> fields = Json.object(raw);
            String id = first(fields.get("id"), fields.get("model"), fields.get("name"));
            if (id.length() == 0) {
                continue;
            }
            models.add(build(raw, fields, id, descriptor, account));
        }
        return models;
    }

    private static ModelDescriptor build(String raw, Map<String, String> fields, String id,
                                         ProviderDescriptor descriptor, ProviderAccount account)
            throws IOException {
        ModelDescriptor model = new ModelDescriptor();
        model.setId(id);
        model.setDisplayName(first(fields.get("display_name"), fields.get("name"), id));
        model.setProviderId(descriptor.getId());
        if (account != null && account.getId() != null) {
            model.setAccountId(account.getId().toString());
        }
        model.setMetadataJson(raw);
        model.setCapabilities(capabilities(fields));
        model.setContextWindow(contextWindow(fields));
        model.setInputModalities(inputModalities(fields));
        model.setOutputModalities(outputModalities(fields));
        applyModalityCapabilities(model);
        model.setTokenizerId(first(fields.get("tokenizer_id"), fields.get("tokenizer")));
        model.setCacheBehavior(cacheBehavior(fields));
        pricing(model, fields);
        model.setAvailabilityStatus(first(fields.get("availability_status"), fields.get("availability"),
                fields.get("status")));
        model.setMetadataSchemaVersion((int) Json.number(
                first(fields.get("metadata_schema_version"), fields.get("schema_version")), 0));
        return model;
    }

    /**
     * Parses a user-supplied catalog file. Accepts a bare array or an object
     * wrapping one under "data" or "models"; invalid and duplicate entries are
     * reported instead of aborting the whole file.
     */
    public static CatalogParse parseCatalog(String json, ProviderDescriptor descriptor,
                                            ProviderAccount account) throws IOException {
        ArrayList<ModelDescriptor> models = new ArrayList<ModelDescriptor>();
        ArrayList<String> errors = new ArrayList<String>();
        List<String> entries = catalogEntries(json);
        Map<String, String> seen = new HashMap<String, String>();
        int skipped = 0;
        for (int index = 0; index < entries.size(); index++) {
            String raw = entries.get(index);
            Map<String, String> fields;
            try {
                fields = Json.object(raw);
            } catch (IOException notAnObject) {
                skipped++;
                errors.add("Entry " + (index + 1) + " is not a JSON object.");
                continue;
            }
            String id = first(fields.get("id"), fields.get("model"), fields.get("name"));
            if (!validModelId(id)) {
                skipped++;
                errors.add("Entry " + (index + 1) + " has an invalid model id.");
                continue;
            }
            if (seen.containsKey(id)) {
                skipped++;
                continue;
            }
            seen.put(id, id);
            models.add(build(raw, fields, id, descriptor, account));
        }
        return new CatalogParse(models, skipped, errors, entries.size());
    }

    private static List<String> catalogEntries(String json) throws IOException {
        String trimmed = json == null ? "" : json.trim();
        if (trimmed.length() == 0) {
            throw new IOException("The catalog file is empty.");
        }
        if (trimmed.charAt(0) == '[') {
            return Json.elements(trimmed);
        }
        Map<String, String> root = Json.object(trimmed);
        String arrayText = first(root.get("data"), root.get("models"));
        if (arrayText.length() == 0) {
            return new ArrayList<String>();
        }
        return Json.elements(arrayText);
    }

    /** A model id is bounded and free of control characters. */
    public static boolean validModelId(String id) {
        if (id == null || id.length() == 0 || id.length() > 512 || !id.equals(id.trim())) {
            return false;
        }
        for (int index = 0; index < id.length(); index++) {
            char current = id.charAt(index);
            if (current < 0x20 || current == 0x7f) {
                return false;
            }
        }
        return true;
    }

    /**
     * Enriches a descriptor from a community entry without overwriting values
     * the provider already reported. Returns true when anything changed.
     */
    public static boolean applyOverlay(ModelDescriptor target, String rawEntry) throws IOException {
        if (target == null || rawEntry == null || rawEntry.length() == 0) {
            return false;
        }
        ModelDescriptor overlay = buildOverlay(target, rawEntry);
        boolean changed = applyDisplayName(target, overlay);
        if (ensureCapabilities(target, overlay)) {
            changed = true;
        }
        if (fillMissingFields(target, overlay)) {
            changed = true;
        }
        return changed;
    }

    private static ModelDescriptor buildOverlay(ModelDescriptor target, String rawEntry)
            throws IOException {
        Map<String, String> fields = Json.object(rawEntry);
        ModelDescriptor overlay = new ModelDescriptor();
        overlay.setId(target.getId());
        overlay.setDisplayName(first(fields.get("display_name"), fields.get("name")));
        overlay.setCapabilities(capabilities(fields, new ModelCapabilities()));
        overlay.setContextWindow(contextWindow(fields));
        overlay.setInputModalities(inputModalities(fields));
        overlay.setOutputModalities(outputModalities(fields));
        applyModalityCapabilities(overlay);
        pricing(overlay, fields);
        return overlay;
    }

    private static boolean applyDisplayName(ModelDescriptor target, ModelDescriptor overlay) {
        if (!reportedDisplayName(target) && overlay.getDisplayName().length() > 0
                && !overlay.getDisplayName().equals(target.getDisplayName())) {
            target.setDisplayName(overlay.getDisplayName());
            return true;
        }
        return false;
    }

    private static boolean ensureCapabilities(ModelDescriptor target, ModelDescriptor overlay) {
        ModelCapabilities targetCapabilities = target.getCapabilities();
        if (targetCapabilities == null) {
            targetCapabilities = new ModelCapabilities();
            target.setCapabilities(targetCapabilities);
        }
        return mergeCapabilities(targetCapabilities, overlay.getCapabilities());
    }

    private static boolean fillMissingFields(ModelDescriptor target, ModelDescriptor overlay) {
        boolean changed = false;
        if (target.getContextWindow() <= 0 && overlay.getContextWindow() > 0) {
            target.setContextWindow(overlay.getContextWindow());
            changed = true;
        }
        if (target.getInputModalities().length() == 0 && overlay.getInputModalities().length() > 0) {
            target.setInputModalities(overlay.getInputModalities());
            changed = true;
        }
        if (target.getOutputModalities().length() == 0 && overlay.getOutputModalities().length() > 0) {
            target.setOutputModalities(overlay.getOutputModalities());
            changed = true;
        }
        if (target.getInputPricePerMillion().length() == 0
                && overlay.getInputPricePerMillion().length() > 0) {
            target.setInputPricePerMillion(overlay.getInputPricePerMillion());
            changed = true;
        }
        if (target.getOutputPricePerMillion().length() == 0
                && overlay.getOutputPricePerMillion().length() > 0) {
            target.setOutputPricePerMillion(overlay.getOutputPricePerMillion());
            changed = true;
        }
        if (target.getPricingCurrency().length() == 0 && overlay.getPricingCurrency().length() > 0) {
            target.setPricingCurrency(overlay.getPricingCurrency());
            changed = true;
        }
        return changed;
    }

    private static boolean reportedDisplayName(ModelDescriptor model) {
        String name = model.getDisplayName();
        if (name == null || name.length() == 0) {
            return false;
        }
        Map<String, String> fields;
        try {
            fields = Json.object(model.getMetadataJson());
        } catch (IOException invalid) {
            return !name.equals(model.getId());
        }
        return first(fields.get("display_name"), fields.get("name")).length() > 0;
    }

    private static boolean mergeCapabilities(ModelCapabilities target, ModelCapabilities source) {
        boolean changed = mergeCoreCapabilities(target, source);
        if (mergeModelCapabilities(target, source)) {
            changed = true;
        }
        if (mergeMediaCapabilities(target, source)) {
            changed = true;
        }
        return changed;
    }

    private static boolean mergeCoreCapabilities(ModelCapabilities target,
                                                 ModelCapabilities source) {
        boolean changed = false;
        if (!target.isStreamingKnown() && source.isStreamingKnown()) {
            target.setStreaming(source.isStreaming());
            changed = true;
        }
        if (!target.isToolsKnown() && source.isToolsKnown()) {
            target.setTools(source.isTools());
            changed = true;
        }
        if (!target.isStructuredOutputKnown() && source.isStructuredOutputKnown()) {
            target.setStructuredOutput(source.isStructuredOutput());
            changed = true;
        }
        return changed;
    }

    private static boolean mergeModelCapabilities(ModelCapabilities target,
                                                  ModelCapabilities source) {
        boolean changed = false;
        if (!target.isReasoningKnown() && source.isReasoningKnown()) {
            target.setReasoning(source.isReasoning());
            changed = true;
        }
        if (!target.isVisionKnown() && source.isVisionKnown()) {
            target.setVision(source.isVision());
            changed = true;
        }
        if (!target.isPromptCachingKnown() && source.isPromptCachingKnown()) {
            target.setPromptCaching(source.isPromptCaching());
            changed = true;
        }
        return changed;
    }

    private static boolean mergeMediaCapabilities(ModelCapabilities target,
                                                  ModelCapabilities source) {
        boolean changed = false;
        if (!target.isAudioKnown() && source.isAudioKnown()) {
            target.setAudio(source.isAudio());
            changed = true;
        }
        if (!target.isVideoKnown() && source.isVideoKnown()) {
            target.setVideo(source.isVideo());
            changed = true;
        }
        if (!target.isDocumentKnown() && source.isDocumentKnown()) {
            target.setDocument(source.isDocument());
            changed = true;
        }
        return changed;
    }

    /** Parsed catalog contents plus counts for what was rejected. */
    public static final class CatalogParse {

        private final List<ModelDescriptor> models;
        private final int skipped;
        private final List<String> errors;
        private final int entryCount;

        CatalogParse(List<ModelDescriptor> models, int skipped, List<String> errors,
                      int entryCount) {
            this.models = models;
            this.skipped = skipped;
            this.errors = errors;
            this.entryCount = entryCount;
        }

        public List<ModelDescriptor> getModels() {
            return models;
        }

        public int getSkipped() {
            return skipped;
        }

        public List<String> getErrors() {
            return errors;
        }

        public int getEntryCount() {
            return entryCount;
        }
    }

    static ModelCapabilities conservative() {
        ModelCapabilities capabilities = new ModelCapabilities();
        // Streaming is part of the protocol; other capabilities stay unknown until reported.
        capabilities.setStreaming(true);
        return capabilities;
    }

    private static ModelCapabilities capabilities(Map<String, String> fields) throws IOException {
        return capabilities(fields, conservative());
    }

    private static ModelCapabilities capabilities(Map<String, String> fields,
                                                 ModelCapabilities capabilities)
            throws IOException {
        Map<String, String> reported = fields;
        String nested = fields.get("capabilities");
        if (nested != null && nested.startsWith("{")) {
            reported = new HashMap<String, String>(fields);
            reported.putAll(Json.object(nested));
        }
        String streaming = first(reported.get("streaming"));
        if (streaming.length() > 0) {
            capabilities.setStreaming(Json.bool(streaming));
        }
        String tools = first(reported.get("tools"), reported.get("tool_support"));
        if (tools.length() > 0) {
            capabilities.setTools(Json.bool(tools));
        }
        String structured = first(reported.get("structured_output"));
        if (structured.length() > 0) {
            capabilities.setStructuredOutput(Json.bool(structured));
        }
        String reasoning = first(reported.get("reasoning"));
        if (reasoning.length() > 0) {
            capabilities.setReasoning(Json.bool(reasoning));
        }
        String vision = first(reported.get("vision"));
        if (vision.length() > 0) {
            capabilities.setVision(Json.bool(vision));
        }
        String caching = first(reported.get("prompt_caching"));
        if (caching.length() > 0) {
            capabilities.setPromptCaching(Json.bool(caching));
        }
        String audio = first(reported.get("audio"), reported.get("audio_input"));
        if (audio.length() > 0) {
            capabilities.setAudio(Json.bool(audio));
        }
        String video = first(reported.get("video"), reported.get("video_input"));
        if (video.length() > 0) {
            capabilities.setVideo(Json.bool(video));
        }
        String document = first(reported.get("document"), reported.get("document_input"));
        if (document.length() > 0) {
            capabilities.setDocument(Json.bool(document));
        }
        return capabilities;
    }

    private static String inputModalities(Map<String, String> fields) throws IOException {
        return modalities(fields, "input");
    }

    private static String outputModalities(Map<String, String> fields) throws IOException {
        return modalities(fields, "output");
    }

    private static String modalities(Map<String, String> fields, String direction) throws IOException {
        String direct = first(fields.get(direction + "_modalities"));
        if (direct.length() > 0) {
            return modalityList(direct);
        }
        String nested = first(fields.get("modalities"), fields.get("architecture"));
        if (nested.length() > 0 && nested.startsWith("{")) {
            Map<String, String> nestedFields = Json.object(nested);
            return modalityList(first(nestedFields.get(direction),
                    nestedFields.get(direction + "_modalities")));
        }
        return "";
    }

    private static String modalityList(String raw) throws IOException {
        if (raw == null || raw.length() == 0) {
            return "";
        }
        ArrayList<String> values = new ArrayList<String>();
        String trimmed = raw.trim();
        if (trimmed.startsWith("[")) {
            List<String> elements = Json.elements(trimmed);
            for (int index = 0; index < elements.size(); index++) {
                addModality(values, elements.get(index));
            }
        } else {
            String[] parts = trimmed.split(",");
            for (int index = 0; index < parts.length; index++) {
                addModality(values, parts[index]);
            }
        }
        StringBuilder joined = new StringBuilder();
        for (int index = 0; index < values.size(); index++) {
            if (index > 0) {
                joined.append(',');
            }
            joined.append(values.get(index));
        }
        return joined.toString();
    }

    private static void addModality(ArrayList<String> values, String raw) {
        if (raw == null) {
            return;
        }
        String value = raw.trim();
        if (value.startsWith("\"") && value.endsWith("\"") && value.length() > 1) {
            value = value.substring(1, value.length() - 1).trim();
        }
        if (value.length() == 0 || values.contains(value) || values.size() >= 16) {
            return;
        }
        values.add(value);
    }

    private static String cacheBehavior(Map<String, String> fields) throws IOException {
        String direct = first(fields.get("cache_behavior"));
        if (direct.length() > 0) {
            return direct;
        }
        String cache = fields.get("cache");
        if (cache != null && cache.startsWith("{")) {
            Map<String, String> cacheFields = Json.object(cache);
            return first(cacheFields.get("behavior"), cacheFields.get("type"),
                    cacheFields.get("description"));
        }
        return "";
    }

    private static void pricing(ModelDescriptor model, Map<String, String> fields) throws IOException {
        String input = first(fields.get("input_price_per_million"));
        String output = first(fields.get("output_price_per_million"));
        String currency = first(fields.get("pricing_currency"));
        String nested = fields.get("pricing");
        if (nested != null && nested.startsWith("{")) {
            Map<String, String> pricingFields = Json.object(nested);
            if (input.length() == 0) {
                input = first(pricingFields.get("input_per_million"), pricingFields.get("input"));
            }
            if (output.length() == 0) {
                output = first(pricingFields.get("output_per_million"), pricingFields.get("output"));
            }
            if (currency.length() == 0) {
                currency = first(pricingFields.get("currency"));
            }
        }
        if (input.length() > 0) {
            model.setInputPricePerMillion(input);
        }
        if (output.length() > 0) {
            model.setOutputPricePerMillion(output);
        }
        if (currency.length() > 0) {
            model.setPricingCurrency(currency);
        }
    }

    private static void applyModalityCapabilities(ModelDescriptor model) {
        ModelCapabilities capabilities = model.getCapabilities();
        String input = model.getInputModalities();
        String output = model.getOutputModalities();
        if (!capabilities.isAudioKnown()
                && (containsModality(input, "audio") || containsModality(output, "audio"))) {
            capabilities.setAudio(true);
        }
        if (!capabilities.isVideoKnown()
                && (containsModality(input, "video") || containsModality(output, "video"))) {
            capabilities.setVideo(true);
        }
        if (!capabilities.isDocumentKnown()
                && (containsModality(input, "document") || containsModality(output, "document"))) {
            capabilities.setDocument(true);
        }
    }

    private static boolean containsModality(String list, String modality) {
        String[] parts = list.split(",");
        for (int index = 0; index < parts.length; index++) {
            if (modality.equalsIgnoreCase(parts[index].trim())) {
                return true;
            }
        }
        return false;
    }

    private static long contextWindow(Map<String, String> fields) throws IOException {
        String value = first(fields.get("context_window"), fields.get("context_length"),
                fields.get("context"));
        String limit = fields.get("limit");
        if (value.length() == 0 && limit != null && limit.startsWith("{")) {
            Map<String, String> limitFields = Json.object(limit);
            value = first(limitFields.get("context"), limitFields.get("context_window"));
        }
        return Json.number(value, 0);
    }

    private static String first(String... values) {
        for (int index = 0; index < values.length; index++) {
            String value = values[index];
            if (value != null && value.length() > 0) {
                return value;
            }
        }
        return "";
    }
}
