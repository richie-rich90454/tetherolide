package com.tetherolide.diagnostics;

/** Reads this process's resident set size in bytes; a negative value means unavailable. */
public interface RssSource {

    long readRssBytes();
}
