package com.tetherolide.ui.integrations;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** One inline diagnostic per entry, replaced instead of duplicated. */
public final class EntryErrorsTest {

    @Test
    public void keepsOneMessagePerKey() {
        EntryErrors errors = new EntryErrors();
        errors.put("mcp:a", "first");
        errors.put("mcp:b", "second");
        errors.put("mcp:a", "replaced");
        Assertions.assertEquals("replaced", errors.get("mcp:a"));
        Assertions.assertEquals("second", errors.get("mcp:b"));
        errors.clear("mcp:a");
        Assertions.assertEquals("", errors.get("mcp:a"));
        Assertions.assertEquals("", errors.get("missing"));
    }

    @Test
    public void ignoresBlankKeysAndNullMessages() {
        EntryErrors errors = new EntryErrors();
        errors.put("", "ignored");
        errors.put("plugin:x", null);
        Assertions.assertEquals("", errors.get(""));
        Assertions.assertEquals("", errors.get("plugin:x"));
    }
}
