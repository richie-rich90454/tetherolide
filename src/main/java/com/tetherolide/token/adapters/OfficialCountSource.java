package com.tetherolide.token.adapters;

/** Named callback for provider-reported counts; returns -1 when no exact count exists. */
public interface OfficialCountSource {

    long count(String text);
}
