package com.tetherolide.conversation.advanced;

import java.nio.ByteBuffer;
import java.util.UUID;

/** Converts identifiers to and from the BINARY(16) columns used by storage. */
final class AdvancedIds {

    private AdvancedIds() {
    }

    static byte[] toBytes(UUID id) {
        if (id == null) {
            return null; // why: a null id has no bytes
        }
        ByteBuffer buffer = ByteBuffer.allocate(16);
        buffer.putLong(id.getMostSignificantBits());
        buffer.putLong(id.getLeastSignificantBits());
        return buffer.array();
    }

    static UUID fromBytes(byte[] bytes) {
        if (bytes == null || bytes.length != 16) {
            return null; // why: only a 16-byte value is a UUID
        }
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        return new UUID(buffer.getLong(), buffer.getLong());
    }
}
