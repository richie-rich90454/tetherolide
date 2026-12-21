package com.tetherolide.ui.library;

import com.tetherolide.knowledge.KnowledgeCollection;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

class CollectionCountsTest {

    private static KnowledgeCollection collection(UUID id, String name) {
        KnowledgeCollection collection = new KnowledgeCollection();
        collection.setId(id);
        collection.setName(name);
        return collection;
    }

    @Test
    void alignKeepsOrderAndDefaultsMissingCountsToZero() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID third = UUID.randomUUID();
        List<KnowledgeCollection> collections = new ArrayList<KnowledgeCollection>();
        collections.add(collection(first, "a"));
        collections.add(collection(second, "b"));
        collections.add(collection(third, "c"));
        Map<UUID, Integer> counts = new HashMap<UUID, Integer>();
        counts.put(second, Integer.valueOf(7));
        counts.put(first, Integer.valueOf(2));

        List<Integer> ordered = CollectionCounts.align(collections, counts);

        Assertions.assertEquals(List.of(2, 7, 0), ordered);
    }

    @Test
    void alignHandlesNoCollections() {
        Assertions.assertTrue(CollectionCounts.align(
            new ArrayList<KnowledgeCollection>(), new HashMap<UUID, Integer>()).isEmpty());
    }
}
