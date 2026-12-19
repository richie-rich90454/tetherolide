package com.tetherolide.policy;

import java.util.UUID;

/** One declarative rule. More specific rules win; deny always beats allow. */
public class PermissionRule {

    /** No resource bound is declared for this dimension. */
    public static final long NO_LIMIT = -1L;

    /** No process-count bound is declared. */
    public static final int NO_PROCESS_LIMIT = -1;

    /** Number of fields written by {@link #encode()}. */
    private static final int ENCODED_FIELDS = 15;

    private static final char FIELD_SEPARATOR = '\t';

    private UUID id;
    private PermissionOutcome effect;
    private String workspace;
    private String project;
    private String tool;
    private String operation;
    private String pathPattern;
    private String fileType;
    private String commandPattern;
    private String mcpServer;
    private String mcpTool;
    private long maxEstimatedTokens;
    private long maxEstimatedBytes;
    private int maxProcessCount;
    private int priority;
    private boolean enabled;

    public PermissionRule() {
        this.id = com.tetherolide.domain.Ids.newId();
        this.effect = PermissionOutcome.ASK;
        this.workspace = "*";
        this.project = "*";
        this.tool = "*";
        this.operation = "*";
        this.pathPattern = "*";
        this.fileType = "*";
        this.commandPattern = "*";
        this.mcpServer = "*";
        this.mcpTool = "*";
        this.maxEstimatedTokens = NO_LIMIT;
        this.maxEstimatedBytes = NO_LIMIT;
        this.maxProcessCount = NO_PROCESS_LIMIT;
        this.enabled = true;
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID value) {
        this.id = value;
    }

    public PermissionOutcome getEffect() {
        return effect;
    }

    public void setEffect(PermissionOutcome value) {
        this.effect = value;
    }

    public String getWorkspace() {
        return workspace;
    }

    public void setWorkspace(String value) {
        this.workspace = value;
    }

    public String getProject() {
        return project;
    }

    public void setProject(String value) {
        this.project = value;
    }

    public String getTool() {
        return tool;
    }

    public void setTool(String value) {
        this.tool = value;
    }

    public String getOperation() {
        return operation;
    }

    public void setOperation(String value) {
        this.operation = value;
    }

    public String getPathPattern() {
        return pathPattern;
    }

    public void setPathPattern(String value) {
        this.pathPattern = value;
    }

    public String getFileType() {
        return fileType;
    }

    public void setFileType(String value) {
        this.fileType = value;
    }

    public String getCommandPattern() {
        return commandPattern;
    }

    public void setCommandPattern(String value) {
        this.commandPattern = value;
    }

    public String getMcpServer() {
        return mcpServer;
    }

    public void setMcpServer(String value) {
        this.mcpServer = value;
    }

    public String getMcpTool() {
        return mcpTool;
    }

    public void setMcpTool(String value) {
        this.mcpTool = value;
    }

    public long getMaxEstimatedTokens() {
        return maxEstimatedTokens;
    }

    public void setMaxEstimatedTokens(long value) {
        this.maxEstimatedTokens = value;
    }

    public long getMaxEstimatedBytes() {
        return maxEstimatedBytes;
    }

    public void setMaxEstimatedBytes(long value) {
        this.maxEstimatedBytes = value;
    }

    public int getMaxProcessCount() {
        return maxProcessCount;
    }

    public void setMaxProcessCount(int value) {
        this.maxProcessCount = value;
    }

    public int getPriority() {
        return priority;
    }

    public void setPriority(int value) {
        this.priority = value;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean value) {
        this.enabled = value;
    }

    /** An independent copy, so callers cannot mutate the engine's live rule. */
    public PermissionRule copy() {
        PermissionRule copy = new PermissionRule();
        copy.id = this.id;
        copy.effect = this.effect;
        copy.workspace = this.workspace;
        copy.project = this.project;
        copy.tool = this.tool;
        copy.operation = this.operation;
        copy.pathPattern = this.pathPattern;
        copy.fileType = this.fileType;
        copy.commandPattern = this.commandPattern;
        copy.mcpServer = this.mcpServer;
        copy.mcpTool = this.mcpTool;
        copy.maxEstimatedTokens = this.maxEstimatedTokens;
        copy.maxEstimatedBytes = this.maxEstimatedBytes;
        copy.maxProcessCount = this.maxProcessCount;
        copy.priority = this.priority;
        copy.enabled = this.enabled;
        return copy;
    }

    /** One tab-separated line; stored in settings and read back by {@link #decode(String)}. */
    public String encode() {
        StringBuilder text = new StringBuilder();
        appendField(text, effect == null ? "" : effect.name());
        appendField(text, workspace);
        appendField(text, project);
        appendField(text, tool);
        appendField(text, operation);
        appendField(text, pathPattern);
        appendField(text, fileType);
        appendField(text, commandPattern);
        appendField(text, mcpServer);
        appendField(text, mcpTool);
        appendField(text, String.valueOf(maxEstimatedTokens));
        appendField(text, String.valueOf(maxEstimatedBytes));
        appendField(text, String.valueOf(maxProcessCount));
        appendField(text, String.valueOf(priority));
        appendField(text, String.valueOf(enabled));
        return text.toString();
    }

    /** Returns the decoded rule, or null when the text is missing or malformed. */
    public static PermissionRule decode(String text) {
        if (text == null || text.length() == 0) {
            return null;
        }
        String[] fields = text.split(String.valueOf(FIELD_SEPARATOR), -1);
        if (fields.length != ENCODED_FIELDS) {
            return null; // why: the wrong field count is not a rule
        }
        try {
            PermissionRule rule = new PermissionRule();
            rule.effect = effectOf(unescape(fields[0]));
            if (rule.effect == null) {
                return null; // why: an unknown effect is not a rule
            }
            rule.workspace = unescape(fields[1]);
            rule.project = unescape(fields[2]);
            rule.tool = unescape(fields[3]);
            rule.operation = unescape(fields[4]);
            rule.pathPattern = unescape(fields[5]);
            rule.fileType = unescape(fields[6]);
            rule.commandPattern = unescape(fields[7]);
            rule.mcpServer = unescape(fields[8]);
            rule.mcpTool = unescape(fields[9]);
            rule.maxEstimatedTokens = Long.parseLong(fields[10]);
            rule.maxEstimatedBytes = Long.parseLong(fields[11]);
            rule.maxProcessCount = Integer.parseInt(fields[12]);
            rule.priority = Integer.parseInt(fields[13]);
            rule.enabled = Boolean.parseBoolean(fields[14]);
            return rule;
        } catch (NumberFormatException error) {
            return null; // why: a malformed field is not a rule
        }
    }

    private static PermissionOutcome effectOf(String name) {
        PermissionOutcome[] values = PermissionOutcome.values();
        for (int index = 0; index < values.length; index++) {
            if (values[index].name().equals(name)) {
                return values[index];
            }
        }
        return null; // why: the index is out of range
    }

    private static void appendField(StringBuilder text, String value) {
        if (text.length() > 0) {
            text.append(FIELD_SEPARATOR);
        }
        text.append(escape(value));
    }

    private static String escape(String value) {
        String source = value == null ? "" : value;
        StringBuilder text = new StringBuilder(source.length());
        for (int index = 0; index < source.length(); index++) {
            char current = source.charAt(index);
            if (current == '\\') {
                text.append("\\\\");
            } else if (current == FIELD_SEPARATOR) {
                text.append("\\t");
            } else if (current == '\n') {
                text.append("\\n");
            } else if (current == '\r') {
                text.append("\\r");
            } else {
                text.append(current);
            }
        }
        return text.toString();
    }

    private static String unescape(String value) {
        StringBuilder text = new StringBuilder(value.length());
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (current != '\\' || index + 1 >= value.length()) {
                text.append(current);
                continue;
            }
            index++;
            char escaped = value.charAt(index);
            if (escaped == 't') {
                text.append(FIELD_SEPARATOR);
            } else if (escaped == 'n') {
                text.append('\n');
            } else if (escaped == 'r') {
                text.append('\r');
            } else {
                text.append(escaped);
            }
        }
        return text.toString();
    }
}
