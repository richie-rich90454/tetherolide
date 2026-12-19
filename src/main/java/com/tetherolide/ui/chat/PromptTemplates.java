package com.tetherolide.ui.chat;

import com.tetherolide.provider.Json;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Named prompt templates: a system instruction plus composer text. Stored as a small
 * bounded JSON array in the settings store, so no schema or lab package changes.
 */
public final class PromptTemplates {

    public static final int MAX_TEMPLATES = 50;
    public static final int MAX_NAME_CHARS = 80;
    public static final int MAX_INSTRUCTION_CHARS = 4000;
    public static final int MAX_PROMPT_CHARS = 20000;

    private PromptTemplates() {
    }

    /** One saved template. Plain fields keep it readable for an AP CSA audience. */
    public static final class PromptTemplate {

        private final String name;
        private final String instruction;
        private final String prompt;

        public PromptTemplate(String nameValue, String instructionValue, String promptValue) {
            this.name = nameValue == null ? "" : nameValue.trim();
            this.instruction = instructionValue == null ? "" : instructionValue;
            this.prompt = promptValue == null ? "" : promptValue;
        }

        public String getName() {
            return this.name;
        }

        public String getInstruction() {
            return this.instruction;
        }

        public String getPrompt() {
            return this.prompt;
        }
    }

    /** Null when the template can be stored; otherwise a user-facing reason. */
    public static String problem(String name, String instruction, String prompt) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.length() == 0) {
            return "A template needs a name.";
        }
        if (trimmed.length() > MAX_NAME_CHARS) {
            return "Template names must be " + MAX_NAME_CHARS + " characters or fewer.";
        }
        int instructionLength = instruction == null ? 0 : instruction.length();
        if (instructionLength > MAX_INSTRUCTION_CHARS) {
            return "The instruction must be " + MAX_INSTRUCTION_CHARS + " characters or fewer.";
        }
        int promptLength = prompt == null ? 0 : prompt.length();
        if (promptLength > MAX_PROMPT_CHARS) {
            return "The prompt must be " + MAX_PROMPT_CHARS + " characters or fewer.";
        }
        if (instructionLength == 0 && promptLength == 0) {
            return "Add an instruction or a prompt before saving a template.";
        }
        // why: every template field is valid.
        return null;
    }

    public static String encode(List<PromptTemplate> templates) {
        StringBuilder json = new StringBuilder();
        json.append('[');
        int written = 0;
        if (templates != null) {
            for (int index = 0; index < templates.size() && written < MAX_TEMPLATES; index++) {
                PromptTemplate template = templates.get(index);
                if (template == null || template.getName().length() == 0) {
                    continue;
                }
                if (written > 0) {
                    json.append(',');
                }
                json.append('{');
                json.append("\"name\":").append(Json.quote(bounded(template.getName(),
                    MAX_NAME_CHARS)));
                json.append(",\"instruction\":").append(Json.quote(bounded(
                    template.getInstruction(), MAX_INSTRUCTION_CHARS)));
                json.append(",\"prompt\":").append(Json.quote(bounded(template.getPrompt(),
                    MAX_PROMPT_CHARS)));
                json.append('}');
                written++;
            }
        }
        json.append(']');
        return json.toString();
    }

    /** Tolerant read: malformed JSON or entries are skipped instead of failing the chat view. */
    public static ArrayList<PromptTemplate> decode(String json) {
        ArrayList<PromptTemplate> templates = new ArrayList<PromptTemplate>();
        if (json == null || json.trim().length() == 0) {
            return templates;
        }
        try {
            List<String> entries = Json.elements(json);
            for (int index = 0; index < entries.size() && templates.size() < MAX_TEMPLATES;
                    index++) {
                Map<String, String> fields = Json.object(entries.get(index));
                String name = value(fields.get("name")).trim();
                if (name.length() == 0) {
                    continue;
                }
                PromptTemplate template = new PromptTemplate(name,
                    value(fields.get("instruction")), value(fields.get("prompt")));
                templates = upsert(templates, template);
            }
        } catch (IOException error) {
            // A corrupt settings value behaves like an empty library.
            templates.clear();
        }
        return templates;
    }

    /** Replaces a template with the same name in place, or appends it; oldest is dropped. */
    public static ArrayList<PromptTemplate> upsert(List<PromptTemplate> templates,
                                                   PromptTemplate value) {
        ArrayList<PromptTemplate> result = new ArrayList<PromptTemplate>();
        if (templates != null) {
            result.addAll(templates);
        }
        if (value == null || value.getName().length() == 0) {
            return result;
        }
        for (int index = 0; index < result.size(); index++) {
            if (result.get(index).getName().equalsIgnoreCase(value.getName())) {
                result.set(index, value);
                return result;
            }
        }
        if (result.size() >= MAX_TEMPLATES) {
            result.remove(0);
        }
        result.add(value);
        return result;
    }

    public static ArrayList<PromptTemplate> remove(List<PromptTemplate> templates,
                                                   String name) {
        ArrayList<PromptTemplate> result = new ArrayList<PromptTemplate>();
        if (templates == null) {
            return result;
        }
        for (int index = 0; index < templates.size(); index++) {
            if (!templates.get(index).getName().equalsIgnoreCase(name == null ? "" : name)) {
                result.add(templates.get(index));
            }
        }
        return result;
    }

    public static PromptTemplate find(List<PromptTemplate> templates, String name) {
        if (templates == null || name == null) {
            // why: there is nothing to search without a list or a name.
            return null;
        }
        for (int index = 0; index < templates.size(); index++) {
            if (templates.get(index).getName().equalsIgnoreCase(name)) {
                return templates.get(index);
            }
        }
        // why: no template has that name.
        return null;
    }

    public static ArrayList<String> names(List<PromptTemplate> templates) {
        ArrayList<String> names = new ArrayList<String>();
        if (templates == null) {
            return names;
        }
        for (int index = 0; index < templates.size(); index++) {
            names.add(templates.get(index).getName());
        }
        return names;
    }

    private static String bounded(String value, int max) {
        if (value == null) {
            return "";
        }
        if (value.length() <= max) {
            return value;
        }
        return value.substring(0, max);
    }

    private static String value(String text) {
        return text == null ? "" : text;
    }
}
