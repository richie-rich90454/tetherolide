package com.tetherolide.storage;

/** One versioned SQL migration loaded from the classpath. */
final class MigrationScript {

    private final int version;
    private final String name;
    private final String sql;
    private final String checksum;

    MigrationScript(int version, String name, String sql, String checksum) {
        this.version = version;
        this.name = name;
        this.sql = sql;
        this.checksum = checksum;
    }

    int version() {
        return this.version;
    }

    String name() {
        return this.name;
    }

    String sql() {
        return this.sql;
    }

    String checksum() {
        return this.checksum;
    }
}
