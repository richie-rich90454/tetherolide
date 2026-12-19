package com.tetherolide.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** HTTP status and provider codes collapse into the normalized error kinds. */
class ProviderErrorNormalizationTest {

    @Test
    void mapsHttpStatuses() {
        assertEquals(ProviderErrorKind.AUTH, ProviderErrorKind.fromStatus(401));
        assertEquals(ProviderErrorKind.AUTH, ProviderErrorKind.fromStatus(403));
        assertEquals(ProviderErrorKind.RATE_LIMIT, ProviderErrorKind.fromStatus(429));
        assertEquals(ProviderErrorKind.UNAVAILABLE, ProviderErrorKind.fromStatus(500));
        assertEquals(ProviderErrorKind.UNAVAILABLE, ProviderErrorKind.fromStatus(503));
        assertEquals(ProviderErrorKind.INVALID_REQUEST, ProviderErrorKind.fromStatus(400));
        assertEquals(ProviderErrorKind.INVALID_REQUEST, ProviderErrorKind.fromStatus(404));
        assertEquals(ProviderErrorKind.CONTENT_FILTER, ProviderErrorKind.fromStatus(451));
        assertEquals(ProviderErrorKind.UNKNOWN, ProviderErrorKind.fromStatus(418));
    }

    @Test
    void mapsProviderCodes() {
        assertEquals(ProviderErrorKind.AUTH, ProviderErrorKind.fromCode("invalid_api_key"));
        assertEquals(ProviderErrorKind.RATE_LIMIT, ProviderErrorKind.fromCode("rate_limit_exceeded"));
        assertEquals(ProviderErrorKind.RATE_LIMIT, ProviderErrorKind.fromCode("insufficient_quota"));
        assertEquals(ProviderErrorKind.UNAVAILABLE, ProviderErrorKind.fromCode("overloaded_error"));
        assertEquals(ProviderErrorKind.INVALID_REQUEST,
                ProviderErrorKind.fromCode("invalid_request_error"));
        assertEquals(ProviderErrorKind.CONTENT_FILTER, ProviderErrorKind.fromCode("content_filter"));
        assertEquals(ProviderErrorKind.RATE_LIMIT, ProviderErrorKind.fromCode("RESOURCE_EXHAUSTED"));
        assertEquals(ProviderErrorKind.UNKNOWN, ProviderErrorKind.fromCode(null));
    }

    @Test
    void failureMessageCarriesOnlyTheKindAndStatus() {
        ProviderFailure failure = ProviderHttp.httpError(401);
        assertTrue(failure.getMessage().contains("401"), failure.getMessage());
        assertTrue(failure.getMessage().contains("authentication"), failure.getMessage());
        assertFalse(failure.getMessage().contains("Bearer"));
        assertEquals(ProviderErrorKind.AUTH, failure.getKind());
        assertEquals(401, failure.getStatus());
    }
}
