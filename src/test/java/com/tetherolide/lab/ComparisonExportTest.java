package com.tetherolide.lab;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.tetherolide.domain.TokenUsage;
import java.io.IOException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies the Markdown and JSON export shapes for a comparison result. */
public final class ComparisonExportTest {

    @Test
    public void markdownIncludesEveryColumnAndTheDiff() {
        ComparisonResult result = sampleResult();
        String markdown = ComparisonExport.toMarkdown(result);

        Assertions.assertTrue(markdown.startsWith("# Model comparison"));
        Assertions.assertTrue(markdown.contains("| Model | model-a | model-b |"));
        Assertions.assertTrue(markdown.contains("| Latency (ms) | 10 | 20 |"));
        Assertions.assertTrue(markdown.contains("| Prompt tokens | 100 | 200 |"));
        Assertions.assertTrue(markdown.contains("| Completion tokens | 50 | 60 |"));
        Assertions.assertTrue(markdown.contains("| Finish reason | stop | length |"));
        Assertions.assertTrue(markdown.contains("## Output diff"));
        Assertions.assertTrue(markdown.contains("  First: shared"));
        Assertions.assertTrue(markdown.contains("~ First: left only"));
        Assertions.assertTrue(markdown.contains("~ Second: different"));
    }

    @Test
    public void markdownEscapesTableSeparators() throws IOException {
        ComparisonResult result = new ComparisonResult();
        SideResult side = new SideResult();
        side.setOutput("a | b");
        result.setFirst(side);
        String markdown = ComparisonExport.toMarkdown(result);
        Assertions.assertTrue(markdown.contains("| Model |  |  |"));
        Assertions.assertTrue(markdown.contains("~ First: a | b"));
    }

    @Test
    public void jsonIsValidAndEscapesStrings() throws IOException {
        ComparisonResult result = sampleResult();
        result.setPrompt("line one\nline \"two\"");
        String json = ComparisonExport.toJson(result);

        JsonParser parser = new JsonFactory().createParser(json);
        int objects = 0;
        try {
            JsonToken token = parser.nextToken();
            Assertions.assertEquals(JsonToken.START_OBJECT, token);
            token = parser.nextToken();
            while (token != null) {
                if (token == JsonToken.START_OBJECT) {
                    objects++;
                }
                token = parser.nextToken();
            }
        } finally {
            parser.close();
        }
        Assertions.assertEquals(2, objects);
        Assertions.assertTrue(json.contains("\"prompt\": \"line one\\nline \\\"two\\\"\""));
        Assertions.assertTrue(json.contains("\"modelId\": \"model-a\""));
        Assertions.assertTrue(json.contains("\"finishReason\": \"stop\""));
        Assertions.assertTrue(json.contains("\"totalTokens\": 150"));
    }

    @Test
    public void nullResultExportsEmptySides() throws IOException {
        String markdown = ComparisonExport.toMarkdown(null);
        String json = ComparisonExport.toJson(null);
        Assertions.assertTrue(markdown.contains("| Model |  |  |"));
        JsonParser parser = new JsonFactory().createParser(json);
        try {
            Assertions.assertEquals(JsonToken.START_OBJECT, parser.nextToken());
            while (parser.nextToken() != null) {
                // Walk the document so malformed JSON would throw here.
            }
        } finally {
            parser.close();
        }
    }

    private static ComparisonResult sampleResult() {
        ComparisonResult result = new ComparisonResult();
        result.setPrompt("Compare this");
        result.setCreatedAt(42L);
        SideResult first = new SideResult();
        first.setModelId("model-a");
        first.setProviderId("provider-a");
        first.setLatencyMillis(10L);
        first.setFinishReason("stop");
        first.setOutput("shared\nleft only");
        TokenUsage firstUsage = new TokenUsage();
        firstUsage.setPromptTokens(100L);
        firstUsage.setCompletionTokens(50L);
        first.setUsage(firstUsage);
        SideResult second = new SideResult();
        second.setModelId("model-b");
        second.setProviderId("provider-b");
        second.setLatencyMillis(20L);
        second.setFinishReason("length");
        second.setOutput("shared\ndifferent");
        TokenUsage secondUsage = new TokenUsage();
        secondUsage.setPromptTokens(200L);
        secondUsage.setCompletionTokens(60L);
        second.setUsage(secondUsage);
        result.setFirst(first);
        result.setSecond(second);
        return result;
    }
}
