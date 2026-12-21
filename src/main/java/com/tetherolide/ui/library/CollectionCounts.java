package com.tetherolide.ui.library;

import com.tetherolide.knowledge.KnowledgeCollection;
import com.tetherolide.storage.Database;
import java.nio.ByteBuffer;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Item counts for every collection from one grouped query.
 *
 * <p>The collection repository counts one collection at a time, which makes a
 * page refresh issue one query per collection. This reads them together; it
 * only reads membership rows, so it never bypasses a write path.</p>
 */
final class CollectionCounts {

    private static final int TIMEOUT_SECONDS = 30;

    private CollectionCounts() {
    }

    /** Counts in the same order as the collections. */
    static List<Integer> load(Database database, List<KnowledgeCollection> collections) {
        return align(collections, read(database));
    }

    static Map<UUID, Integer> read(Database database) {
        HashMap<UUID, Integer> counts = new HashMap<UUID, Integer>();
        Connection connection = null;
        try {
            connection = database.connection();
            PreparedStatement statement = connection.prepareStatement(
                "SELECT collection_id, COUNT(*) FROM knowledge_collection_members "
                + "GROUP BY collection_id");
            try {
                statement.setQueryTimeout(TIMEOUT_SECONDS);
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    UUID id = uuid(result.getBytes(1));
                    if (id != null) {
                        counts.put(id, Integer.valueOf(result.getInt(2)));
                    }
                }
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not count collection items", error);
        } finally {
            if (connection != null) {
                try {
                    connection.close();
                } catch (SQLException ignored) {
                    // why: a failed close must not hide the query error.
                }
            }
        }
        return counts;
    }

    /** Ordered counts, with zero for a collection that has no members. */
    static List<Integer> align(List<KnowledgeCollection> collections,
                               Map<UUID, Integer> counts) {
        ArrayList<Integer> ordered = new ArrayList<Integer>();
        for (int index = 0; index < collections.size(); index++) {
            Integer count = counts.get(collections.get(index).getId());
            ordered.add(Integer.valueOf(count == null ? 0 : count.intValue()));
        }
        return ordered;
    }

    private static UUID uuid(byte[] value) {
        if (value == null || value.length != 16) {
            // why: a malformed or missing id cannot name a collection, so its row is skipped.
            return null;
        }
        ByteBuffer buffer = ByteBuffer.wrap(value);
        return new UUID(buffer.getLong(), buffer.getLong());
    }
}
