package com.tetherolide.lab;

import com.tetherolide.domain.TokenUsage;
import java.util.ArrayList;

/** Renders a comparison as Markdown or JSON for copying or saving. */
public final class ComparisonExport {

    private ComparisonExport() {
    }

    public static String toMarkdown(ComparisonResult result) {
        ComparisonResult source = result == null ? new ComparisonResult() : result;
        SideResult first = source.getFirst();
        SideResult second = source.getSecond();
        StringBuilder markdown = new StringBuilder();
        markdown.append("# Model comparison\n\n");
        markdown.append("Prompt: ").append(source.getPrompt()).append("\n\n");
        markdown.append("Created: ").append(source.getCreatedAt()).append("\n\n");
        markdown.append("| Field | First | Second |\n");
        markdown.append("| --- | --- | --- |\n");
        appendRow(markdown, "Model", first.getModelId(), second.getModelId());
        appendRow(markdown, "Provider", first.getProviderId(), second.getProviderId());
        appendRow(markdown, "Latency (ms)", Long.toString(first.getLatencyMillis()),
            Long.toString(second.getLatencyMillis()));
        appendRow(markdown, "Prompt tokens", Long.toString(tokens(first, true)),
            Long.toString(tokens(second, true)));
        appendRow(markdown, "Completion tokens", Long.toString(tokens(first, false)),
            Long.toString(tokens(second, false)));
        appendRow(markdown, "Total tokens", Long.toString(total(first)),
            Long.toString(total(second)));
        appendRow(markdown, "Finish reason", first.getFinishReason(), second.getFinishReason());
        appendRow(markdown, "Error", first.getError(), second.getError());
        markdown.append('\n');
        markdown.append("## Output diff\n\n");
        ArrayList<ComparisonDiff.DiffLine> lines =
            ComparisonDiff.diff(first.getOutput(), second.getOutput());
        for (int index = 0; index < lines.size(); index++) {
            ComparisonDiff.DiffLine line = lines.get(index);
            String marker = line.isChanged() ? "~" : " ";
            markdown.append(marker).append(" First: ")
                .append(line.getLeftText()).append('\n');
            markdown.append(marker).append(" Second: ")
                .append(line.getRightText()).append('\n');
        }
        return markdown.toString();
    }

    public static String toJson(ComparisonResult result) {
        ComparisonResult source = result == null ? new ComparisonResult() : result;
        StringBuilder json = new StringBuilder();
        json.append("{\n");
        json.append("  \"prompt\": ").append(quote(source.getPrompt())).append(",\n");
        json.append("  \"createdAt\": ").append(source.getCreatedAt()).append(",\n");
        json.append("  \"first\": ");
        appendSide(json, source.getFirst());
        json.append(",\n");
        json.append("  \"second\": ");
        appendSide(json, source.getSecond());
        json.append('\n');
        json.append("}\n");
        return json.toString();
    }

    private static void appendSide(StringBuilder json, SideResult side) {
        json.append("{\n");
        json.append("    \"modelId\": ").append(quote(side.getModelId())).append(",\n");
        json.append("    \"providerId\": ").append(quote(side.getProviderId())).append(",\n");
        json.append("    \"latencyMillis\": ").append(side.getLatencyMillis()).append(",\n");
        json.append("    \"promptTokens\": ").append(tokens(side, true)).append(",\n");
        json.append("    \"completionTokens\": ").append(tokens(side, false)).append(",\n");
        json.append("    \"totalTokens\": ").append(total(side)).append(",\n");
        json.append("    \"finishReason\": ").append(quote(side.getFinishReason()))
            .append(",\n");
        json.append("    \"error\": ").append(quote(side.getError())).append(",\n");
        json.append("    \"output\": ").append(quote(side.getOutput())).append('\n');
        json.append("  }");
    }

    private static void appendRow(StringBuilder markdown, String name, String first,
                                  String second) {
        markdown.append("| ").append(name).append(" | ")
            .append(cell(first)).append(" | ")
            .append(cell(second)).append(" |\n");
    }

    private static String cell(String text) {
        String value = text == null ? "" : text;
        return value.replace('|', '/').replace('\n', ' ');
    }

    private static long tokens(SideResult side, boolean prompt) {
        TokenUsage usage = side.getUsage();
        if (usage == null) {
            return 0L;
        }
        return prompt ? usage.getPromptTokens() : usage.getCompletionTokens();
    }

    private static long total(SideResult side) {
        TokenUsage usage = side.getUsage();
        return usage == null ? 0L : usage.getTotalTokens();
    }

    static String quote(String text) {
        String value = text == null ? "" : text;
        StringBuilder quoted = new StringBuilder();
        quoted.append('"');
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (character == '"' || character == '\\') {
                quoted.append('\\').append(character);
            } else if (character == '\n') {
                quoted.append("\\n");
            } else if (character == '\r') {
                quoted.append("\\r");
            } else if (character == '\t') {
                quoted.append("\\t");
            } else if (character < 0x20) {
                quoted.append(String.format("\\u%04x", Integer.valueOf(character)));
            } else {
                quoted.append(character);
            }
        }
        quoted.append('"');
        return quoted.toString();
    }
}
