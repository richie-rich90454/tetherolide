package com.tetherolide.storage;

/** Marks one checked-out connection so the pool can report how long it was held. */
final class ConnectionLease {

    private final long startedNanos;

    ConnectionLease() {
        this.startedNanos = System.nanoTime();
    }

    long startedNanos() {
        return this.startedNanos;
    }
}
