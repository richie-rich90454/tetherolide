package com.tetherolide.token.adapters;

/** Test source that always reports one fixed provider count. */
public class FixedCountSource implements OfficialCountSource {

    private final long value;

    public FixedCountSource(long value) {
        this.value = value;
    }

    public long count(String text) {
        return value;
    }
}
