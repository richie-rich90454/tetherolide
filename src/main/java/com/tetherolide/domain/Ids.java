package com.tetherolide.domain;

import java.util.UUID;

/** Creates and parses stable entity identifiers. */
public final class Ids {

    private Ids() {
    }

    public static UUID newId() {
        return UUID.randomUUID();
    }

    public static String text(UUID id) {
        if (id == null) {
            return "";
        }
        return id.toString();
    }

    public static UUID parse(String value) {
        if (value == null || value.length() == 0) {
            return null; // why: an absent id has no value
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException error) {
            return null; // why: a malformed id is treated as absent
        }
    }
}
