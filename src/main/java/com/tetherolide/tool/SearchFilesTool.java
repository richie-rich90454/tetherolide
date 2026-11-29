package com.tetherolide.tool;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Bounded file-name and text-content search inside the workspace. */
public final class SearchFilesTool extends ToolBase {

    private static final int MAX_FILE_BYTES = 1024 * 1024;
    private static final int MAX_VISITS = 20000;
    private static final int MAX_SNIPPET = 200;

    public SearchFilesTool(Path workspace) {
        super(workspace);
    }

    public String name() {
        return "search_files";
    }

    public String description() {
        return "Find a literal query in file names and text files inside the workspace.";
    }

    public String inputSchemaJson() {
        return "{\"type\":\"object\",\"properties\":{\"query\":{\"type\":\"string\"},"
                + "\"path\":{\"type\":\"string\"},\"maxResults\":{\"type\":\"string\"}},"
                + "\"required\":[\"query\"]}";
    }

    public ToolResult execute(String argumentsJson) {
        Arguments arguments;
        try {
            arguments = Arguments.parse(argumentsJson);
        } catch (IOException error) {
            return badArguments(error.getMessage());
        }
        String query = arguments.require("query");
        if (query == null) {
            return badArguments("query is required");
        }
        String requested = arguments.get("path");
        if (requested == null || requested.length() == 0) {
            requested = ".";
        }
        Path start = resolve(requested);
        if (start == null) {
            return ToolResult.failure("path escapes the workspace or contains traversal");
        }
        if (!Files.isDirectory(start)) {
            return ToolResult.failure("search path is not a directory");
        }
        int maxResults = arguments.integer("maxResults", 50, 200);
        SearchVisitor visitor = new SearchVisitor(this.workspace, query.toLowerCase(Locale.ROOT), maxResults);
        try {
            Files.walkFileTree(start, visitor);
        } catch (IOException error) {
            return ToolResult.failure("search failed: " + error.getMessage());
        }
        List<String> matches = visitor.matches();
        StringBuilder output = new StringBuilder();
        for (int index = 0; index < matches.size(); index++) {
            if (index > 0) {
                output.append('\n');
            }
            output.append(matches.get(index));
        }
        ToolResult result = ToolResult.success(output.toString());
        result.setDataJson("{\"matches\":" + matches.size() + "}");
        return result;
    }

    private static final class SearchVisitor extends SimpleFileVisitor<Path> {

        private final Path workspace;
        private final String needle;
        private final int maxResults;
        private final List<String> matches;
        private int visits;

        private SearchVisitor(Path workspaceValue, String needleValue, int maxResultsValue) {
            this.workspace = workspaceValue;
            this.needle = needleValue;
            this.maxResults = maxResultsValue;
            this.matches = new ArrayList<String>();
        }

        private List<String> matches() {
            return this.matches;
        }

        public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
            this.visits++;
            return this.visits > MAX_VISITS || this.matches.size() >= this.maxResults
                    ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
        }

        public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
            this.visits++;
            if (this.visits > MAX_VISITS || this.matches.size() >= this.maxResults) {
                return FileVisitResult.TERMINATE;
            }
            String name = file.getFileName().toString();
            if (name.toLowerCase(Locale.ROOT).contains(this.needle)) {
                add(file + ": [file name]");
            }
            if (attributes.isRegularFile() && attributes.size() <= MAX_FILE_BYTES) {
                scanContent(file);
            }
            return FileVisitResult.CONTINUE;
        }

        public FileVisitResult visitFileFailed(Path file, IOException error) {
            return FileVisitResult.CONTINUE;
        }

        private void scanContent(Path file) {
            try {
                String content = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
                String[] lines = content.split("\n", -1);
                for (int index = 0; index < lines.length; index++) {
                    String line = lines[index];
                    if (line.toLowerCase(Locale.ROOT).contains(this.needle)) {
                        String snippet = line.length() > MAX_SNIPPET ? line.substring(0, MAX_SNIPPET) : line;
                        add(relative(file) + ":" + (index + 1) + ":" + snippet);
                        if (this.matches.size() >= this.maxResults) {
                            return;
                        }
                    }
                }
            } catch (IOException error) {
                // why: an unreadable file must not abort the whole search
            }
        }

        private void add(String text) {
            if (this.matches.size() < this.maxResults) {
                this.matches.add(text);
            }
        }

        private String relative(Path file) {
            try {
                return this.workspace.relativize(file).toString().replace('\\', '/');
            } catch (IllegalArgumentException error) {
                return file.toString().replace('\\', '/');
            }
        }
    }
}
