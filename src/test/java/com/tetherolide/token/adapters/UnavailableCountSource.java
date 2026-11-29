package com.tetherolide.token.adapters;

/** Test source that reports no provider count for any input. */
public class UnavailableCountSource implements OfficialCountSource {

    public long count(String text) {
        return -1;
    }
}
