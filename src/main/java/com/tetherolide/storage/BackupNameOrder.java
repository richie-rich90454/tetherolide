package com.tetherolide.storage;

import java.io.File;
import java.util.Comparator;

/** Orders backup directories by name so the oldest rotation entries come first. */
final class BackupNameOrder implements Comparator<File> {

    @Override
    public int compare(File first, File second) {
        return first.getName().compareTo(second.getName());
    }
}
