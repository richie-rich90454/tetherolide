package com.tetherolide.tool;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Extracts compiler errors and test failures from a bounded log. */
public final class InspectFailuresTool extends ToolBase {

    private static final int MAX_LOG_CHARS = 512 * 1024;
    private static final int MAX_FINDINGS = 100;
    private static final int MAX_MESSAGE = 200;
    private static final int MAX_LINE_CHARS = 4000;

    private static final Pattern COMPILER = Pattern.compile(
            "^\\s*(?:\\[ERROR\\]\\s*)?(.+?\\.(?:java|kt|kts|scala|groovy|py|js|ts|tsx|jsx|c|h|cpp|hpp|cs|go|rs))"
                    + ":(\\d+)(?::(\\d+))?:\\s*(?:error|ERROR|fatal error)\\b[: ]*(.*)$");
    private static final Pattern MAVEN = Pattern.compile(
            "^\\s*\\[ERROR\\]\\s+(.+?\\.\\w+):\\[(\\d+)(?:,(\\d+))?\\]\\s*(.*)$");
    private static final Pattern TYPESCRIPT = Pattern.compile(
            "^\\s*(.+?\\.\\w+)\\((\\d+),(\\d+)\\):\\s*(?:error|ERROR)\\s+(?:TS\\d+:\\s*)?(.*)$");
    private static final Pattern SUREFIRE = Pattern.compile(
            "^\\s*\\[ERROR\\]\\s+([\\w.$]+)\\.([\\w$]+):(\\d+)\\s+(.*)$");
    private static final Pattern JUNIT_FAILED = Pattern.compile(
            "^\\s*(?:\\[ERROR\\]\\s+)?(\\S+)\\s+>\\s+(\\S+)\\s+FAILED\\s*$");
    private static final Pattern PYTEST = Pattern.compile(
            "^\\s*FAILED\\s+(\\S+?)(?:::\\S+)?\\s+-\\s+(.*)$");

    public InspectFailuresTool(Path workspace) {
        super(workspace);
    }

    public String name() {
        return "inspect_failures";
    }

    public String description() {
        return "Extract compiler errors and test failures (file:line) from a log or the last command output.";
    }

    public String inputSchemaJson() {
        return "{\"type\":\"object\",\"properties\":{\"log\":{\"type\":\"string\"},"
                + "\"path\":{\"type\":\"string\"},\"max\":{\"type\":\"string\"}},\"required\":[]}";
    }

    public ToolResult execute(String argumentsJson) {
        Arguments arguments;
        try {
            arguments = Arguments.parse(argumentsJson);
        } catch (IOException error) {
            return badArguments(error.getMessage());
        }
        String log = arguments.get("log");
        String requested = arguments.get("path");
        boolean hasPath = requested != null && requested.length() > 0;
        if ((log == null || log.length() == 0) && !hasPath) {
            return badArguments("log or path is required");
        }
        boolean truncated = false;
        if (hasPath) {
            Path target = resolve(requested);
            if (target == null) {
                return ToolResult.failure("path escapes the workspace or contains traversal");
            }
            LogRead read = readLog(target);
            if (read.failure != null) {
                return ToolResult.failure(read.failure);
            }
            log = read.content;
        }
        if (log.length() > MAX_LOG_CHARS) {
            log = log.substring(0, MAX_LOG_CHARS);
            truncated = true;
        }
        int max = arguments.integer("max", MAX_FINDINGS, MAX_FINDINGS);
        Inspection inspection = inspect(log, max);

        StringBuilder output = new StringBuilder();
        appendFindings(output, inspection);
        if (truncated || inspection.truncated) {
            output.append("\n[log truncated]");
        }
        ToolResult result = ToolResult.success(output.toString());
        result.setDataJson("{\"findings\":" + inspection.findings.size()
                + ",\"errors\":" + inspection.errors + ",\"testFailures\":"
                + inspection.testFailures + ",\"truncated\":"
                + (truncated || inspection.truncated) + "}");
        return result;
    }

    private static void appendFindings(StringBuilder output, Inspection inspection) {
        if (inspection.findings.size() == 0) {
            output.append("no compiler errors or test failures found");
            return;
        }
        for (int index = 0; index < inspection.findings.size(); index++) {
            if (index > 0) {
                output.append('\n');
            }
            output.append(inspection.findings.get(index).render());
        }
    }

    private static LogRead readLog(Path target) {
        try {
            if (!Files.isRegularFile(target)) {
                return new LogRead(null, "target is not a regular file");
            }
            if (Files.size(target) > MAX_LOG_CHARS) {
                return new LogRead(null, "log exceeds the " + MAX_LOG_CHARS + " byte limit");
            }
            return new LogRead(new String(Files.readAllBytes(target), StandardCharsets.UTF_8), null);
        } catch (IOException error) {
            return new LogRead(null, "cannot read log: " + error.getMessage());
        }
    }

    private static final class LogRead {

        private final String content;
        private final String failure;

        LogRead(String contentValue, String failureValue) {
            this.content = contentValue;
            this.failure = failureValue;
        }
    }

    private Inspection inspect(String log, int max) {
        Inspection inspection = new Inspection();
        String[] lines = log.split("\n", -1);
        for (int index = 0; index < lines.length; index++) {
            String line = lines[index];
            if (line.length() > MAX_LINE_CHARS) {
                line = line.substring(0, MAX_LINE_CHARS);
            }
            Finding finding = match(line);
            if (finding != null) {
                inspection.add(finding, max);
            }
        }
        return inspection;
    }

    private Finding match(String line) {
        Matcher matcher = COMPILER.matcher(line);
        if (matcher.matches()) {
            return new Finding("error", matcher.group(1), matcher.group(2),
                    orEmpty(matcher.group(3)), bounded(matcher.group(4)));
        }
        matcher = MAVEN.matcher(line);
        if (matcher.matches()) {
            return new Finding("error", matcher.group(1), matcher.group(2),
                    orEmpty(matcher.group(3)), bounded(matcher.group(4)));
        }
        matcher = TYPESCRIPT.matcher(line);
        if (matcher.matches()) {
            return new Finding("error", matcher.group(1), matcher.group(2),
                    matcher.group(3), bounded(matcher.group(4)));
        }
        matcher = SUREFIRE.matcher(line);
        if (matcher.matches()) {
            return new Finding("test", matcher.group(1) + "#" + matcher.group(2),
                    matcher.group(3), "", bounded(matcher.group(4)));
        }
        matcher = JUNIT_FAILED.matcher(line);
        if (matcher.matches()) {
            return new Finding("test", matcher.group(1) + "#" + matcher.group(2),
                    "", "", "test failed");
        }
        matcher = PYTEST.matcher(line);
        if (matcher.matches()) {
            return new Finding("test", matcher.group(1), "", "", bounded(matcher.group(2)));
        }
        return null; // why: the line matches no known failure shape
    }

    private String orEmpty(String value) {
        return value == null ? "" : value;
    }

    private String bounded(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        if (trimmed.length() > MAX_MESSAGE) {
            return trimmed.substring(0, MAX_MESSAGE) + "...";
        }
        return trimmed;
    }

    /** One extracted problem: a compiler error or a test failure. */
    private static final class Finding {

        private final String kind;
        private final String path;
        private final String line;
        private final String column;
        private final String message;

        private Finding(String kindValue, String pathValue, String lineValue,
                String columnValue, String messageValue) {
            this.kind = kindValue;
            this.path = pathValue;
            this.line = lineValue;
            this.column = columnValue;
            this.message = messageValue;
        }

        private boolean isTest() {
            return this.kind.equals("test");
        }

        private String render() {
            StringBuilder text = new StringBuilder();
            text.append(this.path);
            if (this.line.length() > 0) {
                text.append(':').append(this.line);
                if (this.column.length() > 0) {
                    text.append(':').append(this.column);
                }
            }
            text.append(": ").append(this.kind).append(": ").append(this.message);
            return text.toString();
        }
    }

    /** Collected findings with deterministic order, deduplication and a cap. */
    private static final class Inspection {

        private final List<Finding> findings;
        private final List<String> rendered;
        private int errors;
        private int testFailures;
        private boolean truncated;

        private Inspection() {
            this.findings = new ArrayList<Finding>();
            this.rendered = new ArrayList<String>();
        }

        private void add(Finding finding, int max) {
            if (this.findings.size() >= max) {
                this.truncated = true;
                return;
            }
            String text = finding.render();
            if (this.rendered.contains(text)) {
                return;
            }
            this.rendered.add(text);
            this.findings.add(finding);
            if (finding.isTest()) {
                this.testFailures++;
            } else {
                this.errors++;
            }
        }
    }
}
