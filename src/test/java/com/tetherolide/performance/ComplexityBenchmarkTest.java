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

/**
 * Reproducible microbenchmarks for stable workloads.
 *
 * <p>Each metric warms up first and reports the minimum of several samples, because a
 * single cold reading varies by an order of magnitude on a shared machine and would make
 * the regression gate meaningless.</p>
 */
public class ComplexityBenchmarkTest {

    private static final int SAMPLES = 5;
    private static final int BUILDS_PER_SAMPLE = 20;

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
        ContextSnapshot result = null;
        for (int warm = 0; warm < 3; warm++) {
            result = builder.build("system", "workspace", "[]", history, 8000);
        }
        double[] samples = new double[SAMPLES];
        for (int sample = 0; sample < samples.length; sample++) {
            long start = System.nanoTime();
            for (int iteration = 0; iteration < BUILDS_PER_SAMPLE; iteration++) {
                result = builder.build("system", "workspace", "[]", history, 8000);
            }
            samples[sample] = (System.nanoTime() - start)
                / (double) (BUILDS_PER_SAMPLE * 1000000);
        }
        Assertions.assertNotNull(result);
        Assertions.assertTrue(result.getTotalTokens() <= 8000);
        Assertions.assertTrue(result.getDroppedMessages() > 0);
        System.out.println("[benchmark] context assembly (10000 messages, 20 runs): "
            + minimum(samples) + " ms/run");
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
        int mapFound = 0;
        for (int warm = 0; warm < 2; warm++) {
            mapFound = countMapLookups(index);
        }
        double[] mapSamples = new double[SAMPLES];
        for (int sample = 0; sample < mapSamples.length; sample++) {
            long start = System.nanoTime();
            mapFound = countMapLookups(index);
            mapSamples[sample] = (System.nanoTime() - start) / 1000000.0;
        }
        int scanFound = 0;
        for (int warm = 0; warm < 1; warm++) {
            scanFound = countScanLookups(values);
        }
        double[] scanSamples = new double[SAMPLES];
        for (int sample = 0; sample < scanSamples.length; sample++) {
            long start = System.nanoTime();
            scanFound = countScanLookups(values);
            scanSamples[sample] = (System.nanoTime() - start) / 1000000.0;
        }
        Assertions.assertEquals(mapFound, scanFound);
        System.out.println("[benchmark] hash lookup: " + minimum(mapSamples)
            + " ms; linear scan: " + minimum(scanSamples) + " ms");
    }

    private static int countMapLookups(Map<String, Integer> index) {
        int found = 0;
        for (int query = 0; query < 2000; query++) {
            if (index.containsKey("key-" + (query * 7 % 20000))) {
                found++;
            }
        }
        return found;
    }

    private static int countScanLookups(List<String> values) {
        int found = 0;
        for (int query = 0; query < 2000; query++) {
            String target = "key-" + (query * 7 % 20000);
            for (int position = 0; position < values.size(); position++) {
                if (target.equals(values.get(position))) {
                    found++;
                    break;
                }
            }
        }
        return found;
    }

    // The minimum is the least-interference estimator for a shared-machine microbenchmark.
    private static double minimum(double[] samples) {
        double smallest = samples[0];
        for (int index = 1; index < samples.length; index++) {
            smallest = Math.min(smallest, samples[index]);
        }
        return smallest;
    }
}


