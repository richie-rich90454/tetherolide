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
import java.util.regex.Pattern;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Enforces the AP CSA syntax policy over production, test, and example sources. */
public class ApCsaSyntaxTest {

    private static final Pattern[] FORBIDDEN = {
        Pattern.compile("->"),
        Pattern.compile("::"),
        Pattern.compile("\\bvar\\s+[A-Za-z_]\\w*\\s*="),
        Pattern.compile("\\.stream\\s*\\("),
        Pattern.compile("\\brecord\\s+[A-Za-z_]\\w*"),
        Pattern.compile("\\bsealed\\b"),
        Pattern.compile("\\bnon-sealed\\b"),
        Pattern.compile("\\binstanceof\\s+[A-Za-z_]\\w*\\s+[A-Za-z_]\\w*"),
        Pattern.compile("\\\"\\\"\\\""),
        Pattern.compile("\\b(class|interface|enum)\\s+[A-Za-z_]\\w*\\s*<")
    };

    @Test
    public void allJavaSourcesUseApprovedSyntax() throws IOException {
        ArrayList<String> violations = new ArrayList<String>();
        // why: examples and tooling outside src must follow the same policy.
        Path[] roots = {Paths.get("src"), Paths.get("scripts")};
        for (int index = 0; index < roots.length; index++) {
            Path root = roots[index];
            if (Files.isDirectory(root)) {
                Files.walkFileTree(root, new ScanVisitor(violations));
            }
        }
        Assertions.assertTrue(violations.isEmpty(),
            "Prohibited Java syntax found:\n" + join(violations));
    }

    private static String join(List<String> values) {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < values.size(); index++) {
            builder.append(values.get(index)).append('\n');
        }
        return builder.toString();
    }

    private static String strip(String line) {
        StringBuilder cleaned = new StringBuilder();
        boolean inString = false;
        boolean escaped = false;
        for (int index = 0; index < line.length(); index++) {
            char current = line.charAt(index);
            if (escaped) {
                escaped = false;
                continue;
            }
            if (current == '\\' && inString) {
                escaped = true;
                continue;
            }
            if (current == '"') {
                inString = !inString;
                continue;
            }
            if (!inString && current == '/' && index + 1 < line.length()
                    && line.charAt(index + 1) == '/') {
                break;
            }
            if (!inString) {
                cleaned.append(current);
            }
        }
        return cleaned.toString();
    }

    private static class ScanVisitor extends SimpleFileVisitor<Path> {

        private final List<String> violations;

        ScanVisitor(List<String> violationList) {
            this.violations = violationList;
        }

        @Override
        public FileVisitResult visitFile(Path file, BasicFileAttributes attributes)
                throws IOException {
            String name = file.getFileName().toString();
            if (!name.endsWith(".java")) {
                return FileVisitResult.CONTINUE;
            }
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            for (int index = 0; index < lines.size(); index++) {
                String cleaned = strip(lines.get(index));
                for (int pattern = 0; pattern < FORBIDDEN.length; pattern++) {
                    if (FORBIDDEN[pattern].matcher(cleaned).find()) {
                        violations.add(file + ":" + (index + 1) + " " + cleaned.trim());
                    }
                }
            }
            return FileVisitResult.CONTINUE;
        }
    }
}
