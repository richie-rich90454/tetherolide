package com.tetherolide.ui.models;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Pure filter matching used by the catalog list, tested without JavaFX. */
public final class ModelsViewFilterTest {

    @Test
    public void emptyQueryMatchesEveryModel() {
        Assertions.assertTrue(ModelsView.matchesFilter("", "gpt-4o"));
        Assertions.assertTrue(ModelsView.matchesFilter("", "anything"));
    }

    @Test
    public void nullQueryMatchesEveryModel() {
        Assertions.assertTrue(ModelsView.matchesFilter(null, "gpt-4o"));
    }

    @Test
    public void matchingIsCaseInsensitiveSubstring() {
        Assertions.assertTrue(ModelsView.matchesFilter("GPT", "openai/gpt-4o"));
        Assertions.assertTrue(ModelsView.matchesFilter("4o", "gpt-4o-mini"));
    }

    @Test
    public void nonMatchingQueryIsRejected() {
        Assertions.assertFalse(ModelsView.matchesFilter("claude", "gpt-4o"));
    }

    @Test
    public void nullModelIdOnlyMatchesAnEmptyQuery() {
        Assertions.assertTrue(ModelsView.matchesFilter("", null));
        Assertions.assertFalse(ModelsView.matchesFilter("gpt", null));
    }
}
