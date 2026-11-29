package com.tetherolide.storage;

import java.util.Comparator;

/** Orders migrations by ascending version number. */
final class MigrationVersionOrder implements Comparator<MigrationScript> {

    @Override
    public int compare(MigrationScript first, MigrationScript second) {
        return Integer.compare(first.version(), second.version());
    }
}
