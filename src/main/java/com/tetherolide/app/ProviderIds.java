package com.tetherolide.app;

import java.util.UUID;

/** Parses stored account ids, treating anything unusable as absent. */
final class ProviderIds {

    private ProviderIds() {
    }

    static UUID parse(String value) {
        if (value == null || value.length() == 0) {
            return null; // why: no stored id means there is no account to look up
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException invalid) {
            return null; // why: a malformed id is treated as an unknown account
        }
    }
}
