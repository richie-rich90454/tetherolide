package com.tetherolide.provider;

import com.tetherolide.tool.SimpleToolRegistry;
import com.tetherolide.tool.Tool;
import com.tetherolide.tool.ToolResult;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Ensures native tools use the function schema shape required by each adapter family. */
public final class ToolSchemaBuilderTest {

    @Test
    public void openAiAndOllamaUseFunctionDefinitions() throws Exception {
        SimpleToolRegistry registry = registry(new TestTool());
        assertOpenAiShape(ToolSchemaBuilder.build(registry, "openai-compatible"));
        assertOpenAiShape(ToolSchemaBuilder.build(registry, "ollama"));
    }

    @Test
    public void anthropicUsesInputSchemaDefinitions() throws Exception {
        SimpleToolRegistry registry = registry(new TestTool());
        List<String> definitions = Json.elements(ToolSchemaBuilder.build(registry, "anthropic"));
        Map<String, String> definition = Json.object(definitions.get(0));
        Assertions.assertEquals("read_file", definition.get("name"));
        Assertions.assertTrue(definition.containsKey("input_schema"));
        Assertions.assertFalse(definition.containsKey("type"));
        Assertions.assertEquals("object", Json.field(definition.get("input_schema"), "type"));
    }

    @Test
    public void invalidToolSchemasAreRejected() {
        Assertions.assertThrows(java.io.IOException.class,
            new InvalidSchemaAction());
    }

    private void assertOpenAiShape(String json) throws Exception {
        List<String> definitions = Json.elements(json);
        Map<String, String> definition = Json.object(definitions.get(0));
        Assertions.assertEquals("function", definition.get("type"));
        Map<String, String> function = Json.object(definition.get("function"));
        Assertions.assertEquals("read_file", function.get("name"));
        Assertions.assertEquals("object", Json.field(function.get("parameters"), "type"));
    }

    private SimpleToolRegistry registry(Tool tool) {
        SimpleToolRegistry registry = new SimpleToolRegistry();
        registry.register(tool);
        return registry;
    }

    private static final class TestTool implements Tool {
        public String name() {
            return "read_file";
        }

        public String description() {
            return "Read one workspace file.";
        }

        public String inputSchemaJson() {
            return "{\"type\":\"object\",\"properties\":{"
                + "\"path\":{\"type\":\"string\"}},\"required\":[\"path\"]}";
        }

        public ToolResult execute(String argumentsJson) {
            return ToolResult.success(argumentsJson);
        }
    }

    private static final class InvalidSchemaAction
            implements org.junit.jupiter.api.function.Executable {
        public void execute() throws Throwable {
            ToolSchemaBuilder.definition("openai-compatible", "invalid", "invalid", "[]");
        }
    }
}
