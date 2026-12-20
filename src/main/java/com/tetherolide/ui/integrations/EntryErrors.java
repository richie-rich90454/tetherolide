package com.tetherolide.ui.integrations;

import java.util.ArrayList;

/**
 * Last diagnostic message per integration entry, so an error stays attached to
 * the item it belongs to instead of living only in a page footer.
 */
final class EntryErrors {

    private final ArrayList<String> keys = new ArrayList<String>();
    private final ArrayList<String> messages = new ArrayList<String>();

    void put(String key, String message) {
        if (key == null || key.length() == 0) {
            return;
        }
        String text = message == null ? "" : message;
        int index = keys.indexOf(key);
        if (index >= 0) {
            messages.set(index, text);
        } else {
            keys.add(key);
            messages.add(text);
        }
    }

    void clear(String key) {
        int index = keys.indexOf(key);
        if (index >= 0) {
            keys.remove(index);
            messages.remove(index);
        }
    }

    /** The stored message, or an empty string when the entry has no error. */
    String get(String key) {
        int index = keys.indexOf(key);
        return index < 0 ? "" : messages.get(index);
    }
}
