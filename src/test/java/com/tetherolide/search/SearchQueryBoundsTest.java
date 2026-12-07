package com.tetherolide.search;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Query length bounds and validity checks that guard indexed search. */
public final class SearchQueryBoundsTest {

    @Test
    public void nullTextIsEmpty() {
        Assertions.assertEquals("", SearchService.boundedQueryText(null));
    }

    @Test
    public void textIsTrimmedAndTruncated() {
        Assertions.assertEquals("hello", SearchService.boundedQueryText("  hello  "));
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < SearchService.MAX_QUERY_TEXT_LENGTH + 25; index++) {
            builder.append('q');
        }
        String bounded = SearchService.boundedQueryText(builder.toString());
        Assertions.assertEquals(SearchService.MAX_QUERY_TEXT_LENGTH, bounded.length());
    }

    @Test
    public void emptyQueryIsInvalid() {
        SearchQuery query = new SearchQuery();
        Assertions.assertFalse(SearchService.isQueryValid(null));
        Assertions.assertFalse(SearchService.isQueryValid(query));
        query.setText("   ");
        Assertions.assertFalse(SearchService.isQueryValid(query));
    }

    @Test
    public void zeroLimitIsInvalid() {
        SearchQuery query = new SearchQuery();
        query.setText("index");
        query.setLimit(0);
        Assertions.assertFalse(SearchService.isQueryValid(query));
    }

    @Test
    public void textWithPositiveLimitIsValid() {
        SearchQuery query = new SearchQuery();
        query.setText("index");
        Assertions.assertTrue(SearchService.isQueryValid(query));
    }
}
