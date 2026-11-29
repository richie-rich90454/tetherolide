package com.tetherolide.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JsonTest {

    @Test
    void escapesControlCharactersAndQuotes() {
        String escaped = Json.escape("a\"b\\c\n\t\u0001");
        assertEquals("a\\\"b\\\\c\\n\\t\\u0001", escaped);
        assertEquals("\"line\"", Json.quote("line"));
    }

    @Test
    void parsesNestedValuesAndArrays() throws IOException {
        String text = "{\"id\":\"m1\",\"nested\":{\"flag\":true},"
                + "\"items\":[1,{\"name\":\"two\"},null]}";
        Map<String, String> fields = Json.object(text);
        assertEquals("m1", fields.get("id"));
        assertEquals("{\"flag\":true}", fields.get("nested"));
        assertEquals("", Json.field(text, "missing"));
        List<String> items = Json.elements(fields.get("items"));
        assertEquals(3, items.size());
        assertEquals("1", items.get(0));
        assertEquals("two", Json.object(items.get(1)).get("name"));
        assertEquals("", items.get(2));
    }

    @Test
    void buildsValidJsonFromStringMap() throws IOException {
        HashMap<String, String> values = new HashMap<String, String>();
        values.put("content", "say \"hello\"\n");
        values.put("name", "weather");
        String result = Json.stringify(values);
        Map<String, String> parsed = Json.object(result);
        assertEquals("say \"hello\"\n", parsed.get("content"));
        assertTrue(parsed.containsKey("name"));
    }
}
