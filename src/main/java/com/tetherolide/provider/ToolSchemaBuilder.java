package com.tetherolide.provider;

import com.fasterxml.jackson.core.JsonGenerator;
import com.tetherolide.tool.Tool;
import com.tetherolide.tool.ToolRegistry;
import java.io.IOException;
import java.io.StringWriter;
import java.util.List;

/** Builds tool declarations in the schema shape required by the selected protocol. */
public final class ToolSchemaBuilder {

    private ToolSchemaBuilder() {
    }

    public static String build(ToolRegistry registry, String protocol) throws IOException {
        if (registry == null) {
            return "";
        }
        List<Tool> tools = registry.all();
        StringWriter output = new StringWriter();
        JsonGenerator generator = Json.factory().createGenerator(output);
        try {
            generator.writeStartArray();
            for (int index = 0; index < tools.size(); index++) {
                Tool tool = tools.get(index);
                writeDefinition(generator, protocol, tool.name(), tool.description(),
                    tool.inputSchemaJson());
            }
            generator.writeEndArray();
        } finally {
            generator.close();
        }
        return output.toString();
    }

    public static void writeDefinition(JsonGenerator generator, String protocol,
            String name, String description, String inputSchemaJson) throws IOException {
        if (name == null || name.length() == 0 || inputSchemaJson == null
                || !inputSchemaJson.trim().startsWith("{")) {
            throw new IOException("Tool definition is incomplete");
        }
        Json.object(inputSchemaJson);
        if ("anthropic".equalsIgnoreCase(protocol)) {
            generator.writeStartObject();
            generator.writeStringField("name", name);
            generator.writeStringField("description", description == null ? "" : description);
            generator.writeFieldName("input_schema");
            generator.writeRawValue(inputSchemaJson);
            generator.writeEndObject();
            return;
        }
        generator.writeStartObject();
        generator.writeStringField("type", "function");
        generator.writeObjectFieldStart("function");
        generator.writeStringField("name", name);
        generator.writeStringField("description", description == null ? "" : description);
        generator.writeFieldName("parameters");
        generator.writeRawValue(inputSchemaJson);
        generator.writeEndObject();
        generator.writeEndObject();
    }

    public static String definition(String protocol, String name, String description,
            String inputSchemaJson) throws IOException {
        StringWriter output = new StringWriter();
        JsonGenerator generator = Json.factory().createGenerator(output);
        try {
            writeDefinition(generator, protocol, name, description, inputSchemaJson);
        } finally {
            generator.close();
        }
        return output.toString();
    }
}
