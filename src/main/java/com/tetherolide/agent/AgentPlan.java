package com.tetherolide.agent;

import java.util.ArrayList;
import java.util.List;

/** Versioned plan snapshot stored in run metadata and replayed from events. */
public class AgentPlan {

    public static final String METADATA_KEY = "plan_v1";
    public static final int VERSION = 1;

    private int version;
    private String source;
    private ArrayList<PlanStep> steps;

    public AgentPlan() {
        this.version = VERSION;
        this.source = "";
        this.steps = new ArrayList<PlanStep>();
    }

    public int getVersion() {
        return version;
    }

    public void setVersion(int value) {
        this.version = value;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String value) {
        this.source = value == null ? "" : value;
    }

    public List<PlanStep> getSteps() {
        return steps;
    }

    public PlanStep find(String id) {
        for (int index = 0; index < steps.size(); index++) {
            if (id != null && id.equals(steps.get(index).getId())) {
                return steps.get(index);
            }
        }
        return null; // why: no step matches the id
    }

    /** Compact text for the cacheable context prefix; statuses stay out on purpose. */
    public String summary() {
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < steps.size(); index++) {
            PlanStep step = steps.get(index);
            if (index > 0) {
                text.append('\n');
            }
            text.append(step.getId()).append('[').append(step.getRisk()).append("] ");
            String description = step.getDescription();
            text.append(description.length() > 72 ? description.substring(0, 72) : description);
            List<String> dependencies = step.getDependsOn();
            if (dependencies.size() > 0) {
                text.append(" <- ");
                for (int dependency = 0; dependency < dependencies.size(); dependency++) {
                    if (dependency > 0) {
                        text.append(',');
                    }
                    text.append(dependencies.get(dependency));
                }
            }
        }
        return text.toString();
    }

    /** Serializes the whole snapshot, including per-step status, for run metadata. */
    public String toJson() {
        StringBuilder text = new StringBuilder("{\"version\":");
        text.append(version).append(",\"source\":").append(AgentJson.quote(source));
        text.append(",\"steps\":[");
        for (int index = 0; index < steps.size(); index++) {
            if (index > 0) {
                text.append(',');
            }
            PlanStep step = steps.get(index);
            text.append("{\"id\":").append(AgentJson.quote(step.getId()));
            text.append(",\"description\":").append(AgentJson.quote(step.getDescription()));
            text.append(",\"dependsOn\":[");
            List<String> dependencies = step.getDependsOn();
            for (int dependency = 0; dependency < dependencies.size(); dependency++) {
                if (dependency > 0) {
                    text.append(',');
                }
                text.append(AgentJson.quote(dependencies.get(dependency)));
            }
            text.append("],\"risk\":").append(AgentJson.quote(step.getRisk()));
            text.append(",\"status\":").append(AgentJson.quote(step.getStatus()));
            text.append('}');
        }
        return text.append("]}").toString();
    }

    /** Parses a snapshot produced by toJson; malformed snapshots yield an empty plan. */
    public static AgentPlan fromJson(String json) {
        AgentPlan plan = new AgentPlan();
        if (json == null || json.length() == 0) {
            return plan;
        }
        String source = AgentJson.field(json, "source");
        if (source.length() > 0) {
            plan.setSource(source);
        }
        int arrayStart = AgentJson.arrayStart(json, "steps");
        ArrayList<String> objects = AgentJson.objectsBetween(json, arrayStart);
        for (int index = 0; index < objects.size(); index++) {
            String object = objects.get(index);
            PlanStep step = new PlanStep();
            step.setId(AgentJson.field(object, "id"));
            step.setDescription(AgentJson.field(object, "description"));
            step.setRisk(AgentJson.field(object, "risk"));
            step.setStatus(AgentJson.field(object, "status"));
            int dependenciesStart = AgentJson.arrayStart(object, "dependsOn");
            step.setDependsOn(AgentJson.stringArrayBetween(object, dependenciesStart));
            if (step.getId().length() > 0) {
                plan.steps.add(step);
            }
        }
        return plan;
    }

    /** Writes a plan under a versioned metadata key without dropping sibling fields. */
    public static String storeInMetadata(String metadataJson, AgentPlan plan) {
        return withField(metadataJson, METADATA_KEY, AgentJson.quote(plan.toJson()));
    }

    /**
     * Replaces one flat metadata field with an already encoded JSON value.
     * Sibling fields are preserved, so independent writers can share metadata.
     */
    public static String withField(String metadataJson, String key, String rawValue) {
        String base = metadataJson == null ? "" : metadataJson.trim();
        if (base.length() < 2 || base.charAt(0) != '{' || base.charAt(base.length() - 1) != '}') {
            base = "{}";
        }
        base = removeObjectField(base, key);
        String addition = AgentJson.quote(key) + ":" + rawValue;
        int close = base.lastIndexOf('}');
        if (close <= 0) {
            return "{" + addition + "}";
        }
        String prefix = base.substring(0, close).trim();
        if (prefix.length() == 1) {
            return "{" + addition + "}";
        }
        if (!prefix.endsWith("{")) {
            prefix += ",";
        }
        return prefix + addition + "}";
    }

    /** Reads the versioned plan snapshot from run metadata, or null when absent. */
    public static AgentPlan loadFromMetadata(String metadataJson) {
        String planJson = AgentJson.field(metadataJson, METADATA_KEY);
        if (planJson.length() == 0) {
            return null; // why: no plan was stored
        }
        AgentPlan plan = fromJson(planJson);
        if (plan.steps.size() == 0) {
            return null; // why: an empty plan is treated as absent
        }
        return plan;
    }

    private static String removeObjectField(String json, String key) {
        String needle = AgentJson.quote(key);
        int position = json.indexOf(needle);
        if (position < 0) {
            return json;
        }
        int colon = json.indexOf(':', position + needle.length());
        if (colon < 0) {
            return json;
        }
        int start = fieldStart(json, position);
        int end = fieldEnd(json, colon + 1);
        return json.substring(0, start) + json.substring(end);
    }

    private static int fieldStart(String json, int position) {
        int before = position - 1;
        while (before >= 0 && Character.isWhitespace(json.charAt(before))) {
            before--;
        }
        if (before >= 0 && json.charAt(before) == ',') {
            return before;
        }
        return position;
    }

    private static int fieldEnd(String json, int from) {
        int cursor = skipWhitespace(json, from);
        cursor = skipValue(json, cursor);
        int end = skipWhitespace(json, cursor);
        if (end < json.length() && json.charAt(end) == ',') {
            end++;
        }
        return end;
    }

    private static int skipWhitespace(String text, int from) {
        int cursor = from;
        while (cursor < text.length() && Character.isWhitespace(text.charAt(cursor))) {
            cursor++;
        }
        return cursor;
    }

    private static int skipValue(String text, int cursor) {
        if (cursor >= text.length()) {
            return cursor;
        }
        char current = text.charAt(cursor);
        if (current == '"') {
            return skipQuoted(text, cursor);
        }
        if (current == '{' || current == '[') {
            return skipBalanced(text, cursor);
        }
        return skipPlain(text, cursor);
    }

    private static int skipPlain(String text, int from) {
        int cursor = from;
        while (cursor < text.length() && text.charAt(cursor) != ','
                && text.charAt(cursor) != '}') {
            cursor++;
        }
        return cursor;
    }

    private static int skipQuoted(String text, int opening) {
        int cursor = opening + 1;
        while (cursor < text.length()) {
            char current = text.charAt(cursor);
            if (current == '\\') {
                cursor += 2;
                continue;
            }
            if (current == '"') {
                return cursor + 1;
            }
            cursor++;
        }
        return text.length();
    }

    private static int skipBalanced(String text, int opening) {
        char open = text.charAt(opening);
        char close = open == '{' ? '}' : ']';
        int depth = 0;
        int cursor = opening;
        boolean quoted = false;
        while (cursor < text.length()) {
            char current = text.charAt(cursor);
            if (quoted) {
                if (current == '\\') {
                    cursor += 2;
                    continue;
                }
                if (current == '"') {
                    quoted = false;
                }
                cursor++;
                continue;
            }
            if (current == '"') {
                quoted = true;
            } else if (current == open) {
                depth++;
            } else if (current == close) {
                depth--;
                if (depth == 0) {
                    return cursor + 1;
                }
            }
            cursor++;
        }
        return text.length();
    }
}
