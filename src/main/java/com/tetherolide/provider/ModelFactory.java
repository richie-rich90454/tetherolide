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
final class ModelFactory {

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
            models.add(model);
        }
        return models;
    }

    static ModelCapabilities conservative() {
        ModelCapabilities capabilities = new ModelCapabilities();
        // Streaming is part of the protocol; other capabilities stay unknown until reported.
        capabilities.setStreaming(true);
        return capabilities;
    }

    private static ModelCapabilities capabilities(Map<String, String> fields) throws IOException {
        ModelCapabilities capabilities = conservative();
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
