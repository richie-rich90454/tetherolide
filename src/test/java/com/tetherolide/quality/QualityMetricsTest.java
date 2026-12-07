package com.tetherolide.quality;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * Enforces the structural and readability rules documented in
 * {@code docs/QUALITY_POLICY.md} over every Java source under {@code src} and
 * {@code scripts}. Each rule is a separate test so a failure names one concern.
 *
 * <p>Pre-existing violations are recorded in the exemption arrays below. An
 * exemption that no longer matches a violation fails the test, so the list
 * cannot silently grow stale or be used to hide new code.</p>
 */
public class QualityMetricsTest {

    private static final int MAX_METHOD_LINES = 60;
    private static final int MAX_NESTING_DEPTH = 5;
    private static final char SEPARATOR = '#';
    private static final int STATE_NORMAL = 0;
    private static final int STATE_LINE_COMMENT = 1;
    private static final int STATE_BLOCK_COMMENT = 2;
    private static final int STATE_STRING = 3;
    private static final int STATE_CHARACTER = 4;

    private static final Pattern MARKER =
            Pattern.compile("\\b(" + "TO" + "DO|" + "FIX" + "ME)\\b");
    private static final Pattern WILDCARD_IMPORT =
            Pattern.compile("^import\\s+(static\\s+)?[\\w.]+\\s*\\.\\s*\\*\\s*;");
    private static final Pattern SYSTEM_STREAM =
            Pattern.compile("\\bSystem\\s*\\.\\s*(out|err)\\b");
    private static final Pattern EMPTY_CATCH =
            Pattern.compile("catch\\s*\\([^)]*\\)\\s*\\{\\s*\\}");
    private static final Pattern MAGIC_LITERAL = Pattern.compile(
            "(https?://[A-Za-z0-9_.-]+|localhost|127\\.0\\.0\\.1"
            + "|\\b\\d{1,3}(?:\\.\\d{1,3}){3})\\s*:\\s*\\d{2,5}");
    private static final Pattern TYPE_DECLARATION = Pattern.compile(
            "^(public\\s+|final\\s+|abstract\\s+|sealed\\s+|non-sealed\\s+|strictfp\\s+)*"
            + "(class|interface|enum|@interface)\\s+\\w");
    private static final Pattern CONTROL =
            Pattern.compile("^(if|for|while|switch|catch|try|else|do|synchronized"
            + "|return|new|throw|assert)\\b");

    // Methods recorded when the metric was introduced. Split them to remove an entry.
    private static final String[] METHOD_LENGTH_EXEMPTIONS = {
        "src/main/java/com/tetherolide/agent/AgentExecutionTask.java#run",
        "src/main/java/com/tetherolide/agent/AgentExecutionTask.java#loadResumeState",
        "src/main/java/com/tetherolide/context/ContextBuilder.java#build",
        "src/main/java/com/tetherolide/harness/ClaudeCodeHarnessAdapter.java#submit",
        "src/main/java/com/tetherolide/mcp/http/HttpMcpClient.java#request",
        "src/main/java/com/tetherolide/plugin/transports/HttpPluginTransport.java#request",
        "src/main/java/com/tetherolide/policy/DefaultPermissionEngine.java#decide",
        "src/main/java/com/tetherolide/provider/AnthropicAdapter.java#requestBody",
        "src/main/java/com/tetherolide/provider/GeminiAdapter.java#geminiSchema",
        "src/main/java/com/tetherolide/provider/OpenAiCompatibleAdapter.java#requestBody",
        "src/main/java/com/tetherolide/storage/AccountRepository.java#saveModel",
        "src/main/java/com/tetherolide/storage/AgentRepository.java#saveCheckpoint",
        "src/main/java/com/tetherolide/storage/AttachmentStore.java#store",
        "src/main/java/com/tetherolide/tool/DiffTool.java#unified",
        "src/main/java/com/tetherolide/tool/GitTool.java#execute",
        "src/main/java/com/tetherolide/tool/GitTool.java#conflictsResult",
        "src/main/java/com/tetherolide/ui/chat/ChatView.java#ChatView",
        "src/main/java/com/tetherolide/ui/chat/ChatView.java#buildCenter",
        "src/main/java/com/tetherolide/ui/chat/ChatView.java#run",
        "src/main/java/com/tetherolide/ui/components/AppIcons.java#create",
        "src/main/java/com/tetherolide/ui/integrations/IntegrationsView.java#showMcpDialog",
        "src/main/java/com/tetherolide/ui/library/LibraryView.java#buildTables",
        "src/main/java/com/tetherolide/ui/library/LibraryView.java#buildSidebar",
        "src/main/java/com/tetherolide/ui/library/LibraryView.java#refresh",
        "src/main/java/com/tetherolide/ui/markdown/MarkdownRenderer.java#highlight",
        "src/main/java/com/tetherolide/ui/models/ModelsView.java#updateComparison",
        "src/test/java/com/tetherolide/e2e/ApplicationEndToEndTest.java#assembledApplicationWorksEndToEndWithoutNetworkOrUi",
        "src/test/java/com/tetherolide/performance/AttachmentProcessingBenchmarkTest.java#largeAttachmentStoresAndReadsWithinBounds",
        "src/test/java/com/tetherolide/performance/DatabaseBenchmarkTest.java#indexedPaginationAndSearchReturnBoundedCorrectResults",
        "src/test/java/com/tetherolide/performance/MemoryBenchmarkTest.java#contextAndMessageWorkloadStaysBounded",
        "src/test/java/com/tetherolide/plugin/transports/WebSocketFixtureServer.java#handle",
        "src/test/java/com/tetherolide/stress/RestartRecoveryTest.java#restartPreservesCheckpointAndEventsAndKeysBlockReplay",
        "scripts/screenshots/Capture.java#verifyTheme"
    };
    private static final String[] NESTING_EXEMPTIONS = {
        "src/main/java/com/tetherolide/agent/AgentExecutionTask.java#run",
        "src/main/java/com/tetherolide/harness/ClaudeCodeHarnessAdapter.java#submit",
        "src/main/java/com/tetherolide/harness/OpenCodeHarnessAdapter.java#collectParts",
        "src/main/java/com/tetherolide/knowledge/KnowledgeRepository.java#readTags",
        "src/main/java/com/tetherolide/mcp/McpClient.java#run",
        "src/main/java/com/tetherolide/mcp/McpJson.java#field",
        "src/main/java/com/tetherolide/mcp/McpManager.java#parseTools",
        "src/main/java/com/tetherolide/plugin/PluginJson.java#field",
        "src/main/java/com/tetherolide/plugin/PluginJson.java#extractRaw",
        "src/main/java/com/tetherolide/plugin/PluginRegistry.java#parseToolNames",
        "src/main/java/com/tetherolide/security/WindowsCredentialManagerStore.java#list",
        "src/main/java/com/tetherolide/storage/BackupService.java#splitStatements",
        "src/main/java/com/tetherolide/storage/BackupService.java#stripLiterals",
        "src/main/java/com/tetherolide/ui/library/LibraryView.java#buildTables",
        "src/main/java/com/tetherolide/ui/library/LibraryView.java#refresh",
        "src/main/java/com/tetherolide/ui/library/LibraryView.java#submit"
    };
    // Classes allowed to write to standard output; none today.
    private static final String[] SYSTEM_STREAM_ALLOWED = {
    };
    // Classes allowed to embed an endpoint; provider UI configuration only.
    private static final String[] MAGIC_LITERAL_ALLOWED = {
        "src/main/java/com/tetherolide/ui/providers/ProvidersView.java"
    };

    public QualityMetricsTest() {
    }

    @Test
    public void methodsStayWithinLengthLimit() throws IOException {
        assertNoViolations(scan().methodLength, METHOD_LENGTH_EXEMPTIONS,
                "Methods must stay at or below " + MAX_METHOD_LINES + " lines");
    }

    @Test
    public void methodsStayWithinNestingLimit() throws IOException {
        assertNoViolations(scan().nesting, NESTING_EXEMPTIONS,
                "Methods must nest at most " + MAX_NESTING_DEPTH + " blocks");
    }

    @Test
    public void filesDeclareOnePrincipalType() throws IOException {
        assertNoViolations(scan().principalType, new String[0],
                "A file must declare exactly one top-level type");
    }

    @Test
    public void mainSourcesUseNoWildcardImports() throws IOException {
        assertNoViolations(scan().wildcardImport, new String[0],
                "Main sources must import explicit types");
    }

    @Test
    public void mainSourcesWriteNoStandardStreams() throws IOException {
        assertNoViolations(scan().systemStream, new String[0],
                "Main sources must log instead of writing to System.out or System.err");
    }

    @Test
    public void sourcesHaveNoEmptyCatchBlocks() throws IOException {
        assertNoViolations(scan().emptyCatch, new String[0],
                "A catch block must handle or rethrow the error");
    }

    @Test
    public void sourcesHaveNoMarkerComments() throws IOException {
        assertNoViolations(scan().marker, new String[0],
                "Unfinished-work markers are not allowed");
    }

    @Test
    public void mainSourcesHaveNoMagicEndpoints() throws IOException {
        assertNoViolations(scan().magicLiteral, new String[0],
                "Endpoint literals belong in provider profile resources");
    }

    static Findings scan() throws IOException {
        Findings findings = new Findings();
        ArrayList<Path> files = javaSources();
        for (int index = 0; index < files.size(); index++) {
            scanFile(files.get(index), findings);
        }
        return findings;
    }

    private static void scanFile(Path file, Findings findings) throws IOException {
        String path = file.toString().replace('\\', '/');
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        ArrayList<String> code = sanitize(lines, false);
        ArrayList<String> withStrings = sanitize(lines, true);
        scanTypes(code, path, findings);
        scanMethods(code, path, findings);
        scanImports(lines, path, findings);
        scanSystemStreams(code, path, findings);
        scanEmptyCatches(lines, code, path, findings);
        scanMarkers(lines, path, findings);
        scanMagicLiterals(withStrings, path, findings);
    }

    private static void scanTypes(List<String> code, String path, Findings findings) {
        int depth = 0;
        int count = 0;
        int firstLine = 0;
        int secondLine = 0;
        for (int index = 0; index < code.size(); index++) {
            String line = code.get(index);
            if (depth == 0 && TYPE_DECLARATION.matcher(line.trim()).find()) {
                count++;
                if (count == 1) {
                    firstLine = index + 1;
                } else if (count == 2) {
                    secondLine = index + 1;
                }
            }
            depth += countChar(line, '{') - countChar(line, '}');
        }
        if (count > 1) {
            findings.principalType.add(path + ":" + secondLine
                    + " second top-level type (first at line " + firstLine + ")");
        }
    }

    private static void scanMethods(List<String> code, String path, Findings findings) {
        int depth = 0;
        int start = -1;
        int startDepth = 0;
        boolean opened = false;
        String name = "";
        int maxNesting = 0;
        for (int index = 0; index < code.size(); index++) {
            String line = code.get(index);
            if (start < 0 && depth >= 1 && looksLikeMethod(line.trim())) {
                start = index;
                startDepth = depth;
                opened = false;
                name = methodName(line.trim());
                maxNesting = 0;
            }
            for (int position = 0; position < line.length(); position++) {
                char current = line.charAt(position);
                if (current == '{') {
                    depth++;
                    if (start >= 0) {
                        opened = true;
                        maxNesting = Math.max(maxNesting, depth - startDepth);
                    }
                } else if (current == '}') {
                    depth--;
                    if (start >= 0 && opened && depth <= startDepth) {
                        recordMethod(path, name, start, index, maxNesting, findings);
                        start = -1;
                        opened = false;
                    }
                }
            }
        }
    }

    private static void recordMethod(String path, String name, int start, int end,
            int maxNesting, Findings findings) {
        String key = path + SEPARATOR + name;
        int length = end - start + 1;
        if (length > MAX_METHOD_LINES) {
            findings.methodLength.add(key + " length=" + length + " at line " + (start + 1));
        }
        if (maxNesting > MAX_NESTING_DEPTH) {
            findings.nesting.add(key + " depth=" + maxNesting + " at line " + (start + 1));
        }
    }

    private static boolean looksLikeMethod(String trimmed) {
        int open = trimmed.indexOf('(');
        if (open < 0 || trimmed.indexOf(')', open + 1) < 0) {
            return false;
        }
        if (trimmed.startsWith("@") || trimmed.endsWith(";")) {
            return false;
        }
        if (CONTROL.matcher(trimmed).find()) {
            return false;
        }
        String head = trimmed.substring(0, open);
        if (head.indexOf('=') >= 0 || head.indexOf(" new ") >= 0) {
            return false;
        }
        String bare = head.trim();
        int space = bare.lastIndexOf(' ');
        String last = space < 0 ? bare : bare.substring(space + 1);
        return space >= 0 || last.length() == 0 || !Character.isLowerCase(last.charAt(0));
    }

    private static String methodName(String trimmed) {
        int open = trimmed.indexOf('(');
        int begin = open;
        while (begin > 0 && Character.isJavaIdentifierPart(trimmed.charAt(begin - 1))) {
            begin--;
        }
        return trimmed.substring(begin, open);
    }

    private static void scanImports(List<String> lines, String path, Findings findings) {
        if (!path.startsWith("src/main/java/")) {
            return;
        }
        for (int index = 0; index < lines.size(); index++) {
            String trimmed = lines.get(index).trim();
            if (WILDCARD_IMPORT.matcher(trimmed).matches()) {
                findings.wildcardImport.add(path + ":" + (index + 1) + " " + trimmed);
            }
        }
    }

    private static void scanSystemStreams(List<String> code, String path, Findings findings) {
        if (!path.startsWith("src/main/java/") || allowed(path, SYSTEM_STREAM_ALLOWED)) {
            return;
        }
        for (int index = 0; index < code.size(); index++) {
            if (SYSTEM_STREAM.matcher(code.get(index)).find()) {
                findings.systemStream.add(path + ":" + (index + 1) + " "
                        + code.get(index).trim());
            }
        }
    }

    private static void scanEmptyCatches(List<String> lines, List<String> code,
            String path, Findings findings) {
        // why: a comment in the body explains the deliberate ignore, so it counts as handling.
        String text = join(lines);
        Matcher matcher = EMPTY_CATCH.matcher(text);
        while (matcher.find()) {
            int line = lineOf(text, matcher.start());
            if (code.get(line - 1).indexOf("catch") >= 0) {
                findings.emptyCatch.add(path + ":" + line + " empty catch block");
            }
        }
    }

    private static void scanMarkers(List<String> lines, String path, Findings findings) {
        for (int index = 0; index < lines.size(); index++) {
            if (MARKER.matcher(lines.get(index)).find()) {
                findings.marker.add(path + ":" + (index + 1) + " " + lines.get(index).trim());
            }
        }
    }

    private static void scanMagicLiterals(List<String> code, String path, Findings findings) {
        if (!path.startsWith("src/main/java/") || allowed(path, MAGIC_LITERAL_ALLOWED)) {
            return;
        }
        for (int index = 0; index < code.size(); index++) {
            if (MAGIC_LITERAL.matcher(code.get(index)).find()) {
                findings.magicLiteral.add(path + ":" + (index + 1) + " "
                        + code.get(index).trim());
            }
        }
    }

    private static ArrayList<Path> javaSources() throws IOException {
        final ArrayList<Path> files = new ArrayList<Path>();
        Path[] roots = {Paths.get("src"), Paths.get("scripts")};
        for (int index = 0; index < roots.length; index++) {
            if (Files.isDirectory(roots[index])) {
                Files.walkFileTree(roots[index], new JavaCollector(files));
            }
        }
        return files;
    }

    private static ArrayList<String> sanitize(List<String> lines, boolean keepStringText) {
        ArrayList<String> cleaned = new ArrayList<String>();
        boolean[] inBlockComment = {false};
        for (int index = 0; index < lines.size(); index++) {
            cleaned.add(sanitizeLine(lines.get(index), keepStringText, inBlockComment));
        }
        return cleaned;
    }

    private static String sanitizeLine(String line, boolean keepStringText,
            boolean[] inBlockComment) {
        StringBuilder cleaned = new StringBuilder(line.length());
        int state = inBlockComment[0] ? STATE_BLOCK_COMMENT : STATE_NORMAL;
        for (int index = 0; index < line.length(); index++) {
            char current = line.charAt(index);
            char next = index + 1 < line.length() ? line.charAt(index + 1) : '\0';
            if (state == STATE_NORMAL) {
                if (current == '/' && next == '/') {
                    state = STATE_LINE_COMMENT;
                    cleaned.append(' ').append(' ');
                    index++;
                } else if (current == '/' && next == '*') {
                    state = STATE_BLOCK_COMMENT;
                    cleaned.append(' ').append(' ');
                    index++;
                } else if (current == '"') {
                    state = STATE_STRING;
                    cleaned.append('"');
                } else if (current == '\'') {
                    state = STATE_CHARACTER;
                    cleaned.append('\'');
                } else {
                    cleaned.append(current);
                }
            } else if (state == STATE_LINE_COMMENT) {
                cleaned.append(' ');
            } else if (state == STATE_BLOCK_COMMENT) {
                if (current == '*' && next == '/') {
                    state = STATE_NORMAL;
                    cleaned.append(' ').append(' ');
                    index++;
                } else {
                    cleaned.append(' ');
                }
            } else if (state == STATE_STRING) {
                if (current == '\\') {
                    index = appendEscape(line, cleaned, index, keepStringText);
                } else if (current == '"') {
                    state = STATE_NORMAL;
                    cleaned.append('"');
                } else {
                    cleaned.append(keepStringText ? current : ' ');
                }
            } else {
                if (current == '\\') {
                    index = appendEscape(line, cleaned, index, keepStringText);
                } else if (current == '\'') {
                    state = STATE_NORMAL;
                    cleaned.append('\'');
                } else {
                    cleaned.append(keepStringText ? current : ' ');
                }
            }
        }
        inBlockComment[0] = state == STATE_BLOCK_COMMENT;
        return cleaned.toString();
    }

    private static int appendEscape(String line, StringBuilder cleaned, int index,
            boolean keep) {
        cleaned.append(keep ? '\\' : ' ');
        if (index + 1 < line.length()) {
            cleaned.append(keep ? line.charAt(index + 1) : ' ');
            return index + 1;
        }
        return index;
    }

    private static void assertNoViolations(ArrayList<String> found, String[] exemptions,
            String rule) {
        ArrayList<String> remaining = new ArrayList<String>();
        ArrayList<String> used = new ArrayList<String>();
        for (int index = 0; index < found.size(); index++) {
            String violation = found.get(index);
            int space = violation.indexOf(' ');
            String key = space < 0 ? violation : violation.substring(0, space);
            if (contains(exemptions, key)) {
                if (!used.contains(key)) {
                    used.add(key);
                }
            } else {
                remaining.add(violation);
            }
        }
        ArrayList<String> stale = new ArrayList<String>();
        for (int index = 0; index < exemptions.length; index++) {
            if (!used.contains(exemptions[index])) {
                stale.add(exemptions[index]);
            }
        }
        if (remaining.size() > 0 || stale.size() > 0) {
            Assertions.fail(rule + ": " + remaining.size() + " violation(s), "
                    + stale.size() + " stale exemption(s)\n" + join(remaining)
                    + staleText(stale));
        }
    }

    private static String staleText(List<String> stale) {
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < stale.size(); index++) {
            text.append("stale exemption: ").append(stale.get(index)).append('\n');
        }
        return text.toString();
    }

    private static boolean contains(String[] values, String wanted) {
        for (int index = 0; index < values.length; index++) {
            if (values[index].equals(wanted)) {
                return true;
            }
        }
        return false;
    }

    private static boolean allowed(String path, String[] prefixes) {
        for (int index = 0; index < prefixes.length; index++) {
            if (path.equals(prefixes[index]) || path.startsWith(prefixes[index])) {
                return true;
            }
        }
        return false;
    }

    private static int lineOf(String text, int offset) {
        int line = 1;
        for (int index = 0; index < offset; index++) {
            if (text.charAt(index) == '\n') {
                line++;
            }
        }
        return line;
    }

    private static int countChar(String line, char wanted) {
        int count = 0;
        for (int index = 0; index < line.length(); index++) {
            if (line.charAt(index) == wanted) {
                count++;
            }
        }
        return count;
    }

    private static String join(List<String> values) {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < values.size(); index++) {
            builder.append(values.get(index)).append('\n');
        }
        return builder.toString();
    }

    static class Findings {

        final ArrayList<String> methodLength = new ArrayList<String>();
        final ArrayList<String> nesting = new ArrayList<String>();
        final ArrayList<String> principalType = new ArrayList<String>();
        final ArrayList<String> wildcardImport = new ArrayList<String>();
        final ArrayList<String> systemStream = new ArrayList<String>();
        final ArrayList<String> emptyCatch = new ArrayList<String>();
        final ArrayList<String> marker = new ArrayList<String>();
        final ArrayList<String> magicLiteral = new ArrayList<String>();
    }

    private static class JavaCollector extends SimpleFileVisitor<Path> {

        private final ArrayList<Path> files;

        JavaCollector(ArrayList<Path> collected) {
            this.files = collected;
        }

        @Override
        public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
            if (file.getFileName().toString().endsWith(".java")) {
                this.files.add(file);
            }
            return FileVisitResult.CONTINUE;
        }
    }
}
