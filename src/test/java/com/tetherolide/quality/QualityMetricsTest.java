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
    private static final int MAX_COMPLEXITY = 15;
    private static final int MAX_PARAMETERS = 6;
    private static final int MAX_BOOLEAN_PARAMETERS = 1;
    private static final int MAX_CLASS_LINES = 900;
    private static final int MAX_FILE_LINES = 1200;
    private static final int WHY_COMMENT_DISTANCE = 3;
    // Ratchet baselines measured when each metric was introduced. A count may only
    // shrink: lower the number after refactoring, never raise it.
    // shortcut: legacy debt is capped by count instead of enforced per site,
    // upgrade to per-site exemptions once the backlog is small enough to list.
    private static final int COMPLEXITY_BASELINE = 0;
    private static final int PARAMETER_BASELINE = 0;
    private static final int BOOLEAN_PARAMETER_BASELINE = 0;
    private static final int CLASS_LENGTH_BASELINE = 0;
    private static final int FILE_LENGTH_BASELINE = 0;
    private static final int PUBLIC_FIELD_BASELINE = 0;
    private static final int NULL_RETURN_BASELINE = 0;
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
    private static final Pattern NULL_RETURN = Pattern.compile("\\breturn\\s+null\\s*;");
    private static final String[] DECISION_WORDS = {
        "if", "for", "while", "do", "case", "catch"
    };

    // Methods recorded when the metric was introduced. Split them to remove an entry.
    private static final String[] METHOD_LENGTH_EXEMPTIONS = {
    };
    private static final String[] NESTING_EXEMPTIONS = {
    };
    // Classes allowed to write to standard output.
    private static final String[] SYSTEM_STREAM_ALLOWED = {
        // why: the plugin key tool is a headless CLI whose only interface is stdout/stderr
        "src/main/java/com/tetherolide/plugin/PluginKeyTool.java"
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

    @Test
    public void methodsStayWithinComplexityLimit() throws IOException {
        assertWithinBaseline(scan().complexity, COMPLEXITY_BASELINE,
                "Methods must have cyclomatic complexity at most " + MAX_COMPLEXITY);
    }

    @Test
    public void methodsStayWithinParameterLimit() throws IOException {
        assertWithinBaseline(scan().parameters, PARAMETER_BASELINE,
                "Methods must take at most " + MAX_PARAMETERS + " parameters");
    }

    @Test
    public void methodsTakeAtMostOneBooleanParameter() throws IOException {
        assertWithinBaseline(scan().booleanParameters, BOOLEAN_PARAMETER_BASELINE,
                "Methods must take at most " + MAX_BOOLEAN_PARAMETERS + " boolean parameter");
    }

    @Test
    public void classesStayWithinLengthLimit() throws IOException {
        assertWithinBaseline(scan().classLength, CLASS_LENGTH_BASELINE,
                "Classes must stay at or below " + MAX_CLASS_LINES + " lines");
    }

    @Test
    public void filesStayWithinLengthLimit() throws IOException {
        assertWithinBaseline(scan().fileLength, FILE_LENGTH_BASELINE,
                "Files must stay at or below " + MAX_FILE_LINES + " lines");
    }

    @Test
    public void sourcesExposeNoMutablePublicFields() throws IOException {
        assertWithinBaseline(scan().publicField, PUBLIC_FIELD_BASELINE,
                "A public field must be static final");
    }

    @Test
    public void sourcesExplainEveryNullReturn() throws IOException {
        assertWithinBaseline(scan().nullReturn, NULL_RETURN_BASELINE,
                "A method returning null needs a nearby why-comment");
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
        scanFileLength(lines, path, findings);
        scanTypes(code, path, findings);
        scanMethods(code, path, findings);
        scanImports(lines, path, findings);
        scanSystemStreams(code, path, findings);
        scanEmptyCatches(lines, code, path, findings);
        scanMarkers(lines, path, findings);
        scanMagicLiterals(withStrings, path, findings);
        scanPublicFields(code, path, findings);
        scanNullReturns(lines, code, path, findings);
    }

    private static void scanFileLength(List<String> lines, String path, Findings findings) {
        if (lines.size() > MAX_FILE_LINES) {
            findings.fileLength.add(path + " lines=" + lines.size());
        }
    }

    private static void scanTypes(List<String> code, String path, Findings findings) {
        int depth = 0;
        int count = 0;
        int firstLine = 0;
        int secondLine = 0;
        int typeStart = -1;
        boolean opened = false;
        for (int index = 0; index < code.size(); index++) {
            String line = code.get(index);
            if (depth == 0 && TYPE_DECLARATION.matcher(line.trim()).find()) {
                count++;
                if (count == 1) {
                    firstLine = index + 1;
                } else if (count == 2) {
                    secondLine = index + 1;
                }
                if (typeStart < 0) {
                    typeStart = index;
                    opened = false;
                }
            }
            depth += countChar(line, '{') - countChar(line, '}');
            opened = opened || (typeStart >= 0 && depth > 0);
            if (typeStart >= 0 && opened && depth == 0) {
                recordTypeLength(path, typeStart, index, findings);
                typeStart = -1;
            }
        }
        if (count > 1) {
            findings.principalType.add(path + ":" + secondLine
                    + " second top-level type (first at line " + firstLine + ")");
        }
    }

    private static void recordTypeLength(String path, int start, int end, Findings findings) {
        int length = end - start + 1;
        if (length > MAX_CLASS_LINES) {
            findings.classLength.add(path + ":" + (start + 1) + " lines=" + length);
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
                        recordMethod(new MethodSpan(path, name, start, index,
                                maxNesting, code), findings);
                        start = -1;
                        opened = false;
                    }
                }
            }
        }
    }

    private static void recordMethod(MethodSpan span, Findings findings) {
        String key = span.path + SEPARATOR + span.name;
        int at = span.start + 1;
        int length = span.end - span.start + 1;
        if (length > MAX_METHOD_LINES) {
            findings.methodLength.add(key + " length=" + length + " at line " + at);
        }
        if (span.maxNesting > MAX_NESTING_DEPTH) {
            findings.nesting.add(key + " depth=" + span.maxNesting + " at line " + at);
        }
        int complexity = 1 + countDecisions(span.code, span.start, span.end);
        if (complexity > MAX_COMPLEXITY) {
            findings.complexity.add(key + " complexity=" + complexity + " at line " + at);
        }
        ArrayList<String> params = parameters(span.code, span.start);
        if (params.size() > MAX_PARAMETERS) {
            findings.parameters.add(key + " params=" + params.size() + " at line " + at);
        }
        int booleans = countBooleanParameters(params);
        if (booleans > MAX_BOOLEAN_PARAMETERS) {
            findings.booleanParameters.add(key + " booleanParams=" + booleans
                    + " at line " + at);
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

    private static int countDecisions(List<String> code, int start, int end) {
        int count = 0;
        for (int index = start; index <= end; index++) {
            String line = code.get(index);
            count += countDecisionWords(line);
            count += countOccurrences(line, "&&");
            count += countOccurrences(line, "||");
            count += countTernaries(line);
        }
        return count;
    }

    private static int countDecisionWords(String line) {
        int count = 0;
        int index = 0;
        while (index < line.length()) {
            if (!Character.isJavaIdentifierStart(line.charAt(index))) {
                index++;
                continue;
            }
            int begin = index;
            while (index < line.length() && Character.isJavaIdentifierPart(line.charAt(index))) {
                index++;
            }
            if (contains(DECISION_WORDS, line.substring(begin, index))) {
                count++;
            }
        }
        return count;
    }

    private static int countOccurrences(String line, String token) {
        int count = 0;
        int index = line.indexOf(token);
        while (index >= 0) {
            count++;
            index = line.indexOf(token, index + token.length());
        }
        return count;
    }

    private static int countTernaries(String line) {
        int count = 0;
        for (int index = 0; index < line.length(); index++) {
            if (line.charAt(index) != '?') {
                continue;
            }
            if (previousNonSpace(line, index) != '<' && nextNonSpace(line, index) != '>') {
                count++;
            }
        }
        return count;
    }

    private static char previousNonSpace(String line, int index) {
        for (int position = index - 1; position >= 0; position--) {
            if (!Character.isWhitespace(line.charAt(position))) {
                return line.charAt(position);
            }
        }
        return '\0';
    }

    private static char nextNonSpace(String line, int index) {
        for (int position = index + 1; position < line.length(); position++) {
            if (!Character.isWhitespace(line.charAt(position))) {
                return line.charAt(position);
            }
        }
        return '\0';
    }

    private static ArrayList<String> parameters(List<String> code, int start) {
        ArrayList<String> params = new ArrayList<String>();
        int open = code.get(start).indexOf('(');
        if (open < 0) {
            return params;
        }
        String signature = signatureText(code, start, open);
        splitParameters(signature, params);
        return params;
    }

    private static String signatureText(List<String> code, int start, int open) {
        StringBuilder signature = new StringBuilder();
        int depth = 0;
        boolean done = false;
        for (int index = start; index < code.size() && !done; index++) {
            String line = code.get(index);
            int from = index == start ? open : 0;
            for (int position = from; position < line.length(); position++) {
                char current = line.charAt(position);
                if (current == '(') {
                    depth++;
                } else if (current == ')') {
                    depth--;
                    if (depth == 0) {
                        done = true;
                        break;
                    }
                } else if (depth == 1) {
                    signature.append(current);
                }
            }
            if (!done && depth == 1) {
                signature.append(' ');
            }
        }
        return signature.toString();
    }

    private static void splitParameters(String text, ArrayList<String> params) {
        int angle = 0;
        int square = 0;
        int round = 0;
        int begin = 0;
        for (int index = 0; index < text.length(); index++) {
            char current = text.charAt(index);
            if (current == '<') {
                angle++;
            } else if (current == '>') {
                angle--;
            } else if (current == '[') {
                square++;
            } else if (current == ']') {
                square--;
            } else if (current == '(') {
                round++;
            } else if (current == ')') {
                round--;
            } else if (current == ',' && angle == 0 && square == 0 && round == 0) {
                addParameter(text.substring(begin, index), params);
                begin = index + 1;
            }
        }
        addParameter(text.substring(begin), params);
    }

    private static void addParameter(String text, ArrayList<String> params) {
        String trimmed = text.trim();
        if (trimmed.length() > 0) {
            params.add(trimmed);
        }
    }

    private static int countBooleanParameters(ArrayList<String> params) {
        int count = 0;
        for (int index = 0; index < params.size(); index++) {
            if (isBooleanType(params.get(index))) {
                count++;
            }
        }
        return count;
    }

    private static boolean isBooleanType(String parameter) {
        String[] tokens = parameter.split("\\s+");
        for (int index = 0; index < tokens.length; index++) {
            // Arrays and varargs carry collections, not on/off flags.
            if (tokens[index].equals("boolean")) {
                return true;
            }
        }
        return false;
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

    private static void scanPublicFields(List<String> code, String path, Findings findings) {
        if (!path.startsWith("src/main/java/")) {
            return;
        }
        if (isJnaStructure(code)) {
            // why: JNA maps native struct memory through public instance fields by contract.
            return;
        }
        for (int index = 0; index < code.size(); index++) {
            String trimmed = code.get(index).trim();
            if (isMutablePublicField(trimmed)) {
                findings.publicField.add(path + ":" + (index + 1) + " " + trimmed);
            }
        }
    }

    private static boolean isJnaStructure(List<String> code) {
        for (int index = 0; index < code.size(); index++) {
            if (code.get(index).indexOf("extends Structure") >= 0) {
                return true;
            }
        }
        return false;
    }

    private static boolean isMutablePublicField(String trimmed) {
        if (!trimmed.startsWith("public ")) {
            return false;
        }
        if (TYPE_DECLARATION.matcher(trimmed).find() || trimmed.indexOf('(') >= 0
                || trimmed.indexOf(';') < 0) {
            return false;
        }
        return !(trimmed.startsWith("public static final ")
                || trimmed.startsWith("public final static "));
    }

    private static void scanNullReturns(List<String> lines, List<String> code,
            String path, Findings findings) {
        if (!path.startsWith("src/main/java/")) {
            return;
        }
        for (int index = 0; index < code.size(); index++) {
            if (NULL_RETURN.matcher(code.get(index)).find() && !hasWhyComment(lines, index)) {
                findings.nullReturn.add(path + ":" + (index + 1) + " "
                        + lines.get(index).trim());
            }
        }
    }

    private static boolean hasWhyComment(List<String> lines, int index) {
        int first = Math.max(0, index - WHY_COMMENT_DISTANCE);
        for (int line = first; line <= index; line++) {
            String text = lines.get(line);
            if (text.indexOf("//") >= 0 || text.indexOf("/*") >= 0
                    || text.trim().startsWith("*")) {
                return true;
            }
        }
        return false;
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

    private static void assertWithinBaseline(ArrayList<String> found, int baseline,
            String rule) {
        if (found.size() > baseline) {
            Assertions.fail(rule + ": " + found.size() + " violation(s), baseline "
                    + baseline + "\n" + join(found));
        }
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
        final ArrayList<String> complexity = new ArrayList<String>();
        final ArrayList<String> parameters = new ArrayList<String>();
        final ArrayList<String> booleanParameters = new ArrayList<String>();
        final ArrayList<String> classLength = new ArrayList<String>();
        final ArrayList<String> fileLength = new ArrayList<String>();
        final ArrayList<String> publicField = new ArrayList<String>();
        final ArrayList<String> nullReturn = new ArrayList<String>();
    }

    private static class MethodSpan {

        private final String path;
        private final String name;
        private final int start;
        private final int end;
        private final int maxNesting;
        private final List<String> code;

        MethodSpan(String path, String name, int start, int end, int maxNesting,
                List<String> code) {
            this.path = path;
            this.name = name;
            this.start = start;
            this.end = end;
            this.maxNesting = maxNesting;
            this.code = code;
        }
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


