package com.tetherolide.performance;

import com.tetherolide.context.ContextBuilder;
import com.tetherolide.context.ContextSnapshot;
import com.tetherolide.domain.ChatMessage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Reproducible microbenchmarks for stable workloads; timings are informational. */
public class ComplexityBenchmarkTest {

    @Test
    public void contextAssemblyStaysWithinBudget() {
        ArrayList<ChatMessage> history = new ArrayList<ChatMessage>();
        for (int index = 0; index < 10000; index++) {
            ChatMessage message = new ChatMessage();
            message.setRole(index % 2 == 0 ? "user" : "assistant");
            message.setText("message " + index + " with a short repeatable payload");
            history.add(message);
        }
        ContextBuilder builder = new ContextBuilder();
        long start = System.nanoTime();
        ContextSnapshot result = null;
        for (int iteration = 0; iteration < 20; iteration++) {
            result = builder.build("system", "workspace", "[]", history, 8000);
        }
        long elapsed = System.nanoTime() - start;
        Assertions.assertNotNull(result);
        Assertions.assertTrue(result.getTotalTokens() <= 8000);
        Assertions.assertTrue(result.getDroppedMessages() > 0);
        System.out.println("[benchmark] context assembly (10000 messages, 20 runs): "
            + (elapsed / 20000000.0) + " ms/run");
    }

    @Test
    public void hashLookupBeatsRepeatedLinearScan() {
        ArrayList<String> values = new ArrayList<String>();
        Map<String, Integer> index = new HashMap<String, Integer>();
        for (int position = 0; position < 20000; position++) {
            String key = "key-" + position;
            values.add(key);
            index.put(key, Integer.valueOf(position));
        }
        long mapStart = System.nanoTime();
        int mapFound = 0;
        for (int query = 0; query < 2000; query++) {
            if (index.containsKey("key-" + (query * 7 % 20000))) {
                mapFound++;
            }
        }
        long mapElapsed = System.nanoTime() - mapStart;

        long scanStart = System.nanoTime();
        int scanFound = 0;
        for (int query = 0; query < 2000; query++) {
            String target = "key-" + (query * 7 % 20000);
            for (int position = 0; position < values.size(); position++) {
                if (target.equals(values.get(position))) {
                    scanFound++;
                    break;
                }
            }
        }
        long scanElapsed = System.nanoTime() - scanStart;
        Assertions.assertEquals(mapFound, scanFound);
        System.out.println("[benchmark] hash lookup: " + (mapElapsed / 1000000.0)
            + " ms; linear scan: " + (scanElapsed / 1000000.0) + " ms");
    }
}
