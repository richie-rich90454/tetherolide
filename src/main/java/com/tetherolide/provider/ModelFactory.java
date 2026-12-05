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
        return capabilities;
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
