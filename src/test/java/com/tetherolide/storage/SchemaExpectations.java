package com.tetherolide.storage;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Reads the shipped migration manifest so tests never hardcode a schema version. */
final class SchemaExpectations {

    private SchemaExpectations() {
    }

    static int versionCount() {
        InputStream stream = SchemaExpectations.class.getResourceAsStream(
            "/database/migrations/migrations.txt");
        if (stream == null) {
            throw new IllegalStateException("migration manifest is missing");
        }
        try {
            BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8));
            int count = 0;
            String line = reader.readLine();
            while (line != null) {
                String trimmed = line.trim();
                if (trimmed.length() > 0 && !trimmed.startsWith("#")) {
                    count++;
                }
                line = reader.readLine();
            }
            return count;
        } catch (IOException error) {
            throw new IllegalStateException("migration manifest could not be read", error);
        } finally {
            try {
                stream.close();
            } catch (IOException ignored) {
                // The manifest is small and already read; a close failure changes nothing.
            }
        }
    }
}
