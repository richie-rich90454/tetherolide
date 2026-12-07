package com.tetherolide.performance;

import com.tetherolide.context.ContextBuilder;
import com.tetherolide.context.ContextSnapshot;
import com.tetherolide.domain.ChatMessage;
import com.tetherolide.provider.InferenceRequest;
import com.tetherolide.storage.Database;
import com.tetherolide.storage.SettingRepository;
import com.tetherolide.stress.StressFiles;
import java.lang.management.ManagementFactory;
import java.nio.file.Path;
import java.util.ArrayList;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** FULL_PLAN 24: attributes measured time to app logic, provider fixture, DB and JVM. */
public class OverheadAttributionBenchmarkTest {

    private static final int DATABASE_OPERATIONS = 50;
    private static final int PROVIDER_CALLS = 200;
    private static final int CONTEXT_BUILDS = 200;
    private static final int CONTEXT_TOKENS = 8000;

    @Test
    @Timeout(120)
    public void overheadIsAttributedToEachSegment() throws Exception {
        long jvmUptime = ManagementFactory.getRuntimeMXBean().getUptime();
        Path directory = StressFiles.newDirectory("tetherolide-overhead-benchmark-");
        Database database = null;
        try {
            database = new Database(directory);
            database.migrate();

            long databaseNanos = measureDatabase(database);
            long providerNanos = measureProviderFixture();
            long appNanos = measureContextBuilding();
            long measured = databaseNanos + providerNanos + appNanos;

            System.out.println("[overhead] segment table");
            printRow("JVM startup/classload (uptime)", jvmUptime * 1000000L, measured);
            printRow("Database (migrate + settings)", databaseNanos, measured);
            printRow("Provider fixture (local adapter)", providerNanos, measured);
            printRow("Application logic (context build)", appNanos, measured);

            Assertions.assertTrue(databaseNanos > 0L);
            Assertions.assertTrue(providerNanos > 0L);
            Assertions.assertTrue(appNanos > 0L);
        } finally {
            if (database != null) {
                database.close();
            }
            StressFiles.delete(directory);
        }
    }

    private static long measureDatabase(Database database) {
        SettingRepository settings = new SettingRepository(database);
        long start = System.nanoTime();
        for (int index = 0; index < DATABASE_OPERATIONS; index++) {
            settings.put("benchmark.key." + index, "value-" + index);
            String value = settings.get("benchmark.key." + index, "");
            if (value.length() == 0) {
                Assertions.fail("A setting was not persisted");
            }
        }
        return System.nanoTime() - start;
    }

    private static long measureProviderFixture() {
        BenchmarkSupport.AnsweringAdapter adapter =
            new BenchmarkSupport.AnsweringAdapter("fixture answer");
        BenchmarkSupport.NoOpListener listener = new BenchmarkSupport.NoOpListener();
        InferenceRequest request = new InferenceRequest();
        request.setModelId("benchmark-provider");
        request.setAccount(BenchmarkSupport.account());
        long start = System.nanoTime();
        for (int index = 0; index < PROVIDER_CALLS; index++) {
            adapter.execute(request, listener);
        }
        return System.nanoTime() - start;
    }

    private static long measureContextBuilding() {
        ArrayList<ChatMessage> history = new ArrayList<ChatMessage>();
        for (int index = 0; index < 10; index++) {
            ChatMessage message = new ChatMessage();
            message.setRole(index % 2 == 0 ? "user" : "assistant");
            message.setText("attribution payload " + index + " alpha beta gamma");
            history.add(message);
        }
        ContextBuilder builder = new ContextBuilder();
        long start = System.nanoTime();
        ContextSnapshot last = null;
        for (int index = 0; index < CONTEXT_BUILDS; index++) {
            last = builder.build("system", "workspace", "[]", history, CONTEXT_TOKENS);
        }
        long elapsed = System.nanoTime() - start;
        Assertions.assertNotNull(last);
        Assertions.assertTrue(last.getTotalTokens() <= CONTEXT_TOKENS);
        return elapsed;
    }

    private static void printRow(String label, long nanos, long measuredNanos) {
        double share = measuredNanos == 0L ? 0.0 : (nanos * 100.0) / measuredNanos;
        System.out.println("[overhead] " + label + ": "
            + String.format("%.2f", BenchmarkSupport.millis(nanos)) + " ms ("
            + String.format("%.1f", share) + "% of measured)");
    }
}
