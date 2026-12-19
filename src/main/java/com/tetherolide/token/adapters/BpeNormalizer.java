package com.tetherolide.token.adapters;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The subset of a tokenizer.json normalizer that can be reproduced exactly:
 * the four Unicode normalization forms, lowercase, and sequences of those.
 * Any other normalizer is skipped and the count is reported as estimated.
 */
public class BpeNormalizer {

    public static final String OP_LOWERCASE = "lowercase";

    private final List<String> operations;
    private final boolean exact;

    public BpeNormalizer(List<String> operations, boolean exact) {
        this.operations = new ArrayList<String>(operations);
        this.exact = exact;
    }

    public static BpeNormalizer identity() {
        return new BpeNormalizer(new ArrayList<String>(), true);
    }

    public static BpeNormalizer unsupported() {
        return new BpeNormalizer(new ArrayList<String>(), false);
    }

    public boolean isExact() {
        return exact;
    }

    public List<String> getOperations() {
        return new ArrayList<String>(operations);
    }

    public String apply(String text) {
        String result = text;
        for (int index = 0; index < operations.size(); index++) {
            result = applyOne(operations.get(index), result);
        }
        return result;
    }

    private String applyOne(String operation, String text) {
        if (OP_LOWERCASE.equals(operation)) {
            return text.toLowerCase(Locale.ROOT);
        }
        Normalizer.Form form = formFor(operation);
        if (form == null) {
            return text;
        }
        return Normalizer.normalize(text, form);
    }

    private Normalizer.Form formFor(String operation) {
        if ("NFC".equals(operation)) {
            return Normalizer.Form.NFC;
        }
        if ("NFD".equals(operation)) {
            return Normalizer.Form.NFD;
        }
        if ("NFKC".equals(operation)) {
            return Normalizer.Form.NFKC;
        }
        if ("NFKD".equals(operation)) {
            return Normalizer.Form.NFKD;
        }
        // why: readNormalizer only records the four forms checked above
        return null;
    }
}
