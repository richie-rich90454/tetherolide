package com.tetherolide.plugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Real child-process JSON-RPC handshake, invocation, timeout and cancellation. */
public class PluginProcessTest {

    @Test
    public void handshakeAndToolInvocationWork() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-process-");
        PluginProcess process = new PluginProcess(PluginTestSupport.executable(),
            PluginTestSupport.arguments(), directory);
        try {
            process.start();
            Assertions.assertTrue(process.isRunning());
            String handshake = process.request("initialize", "{\"pluginId\":\"t\"}", 3000L);
            Assertions.assertTrue(handshake.contains("\"protocolVersion\":\"1\""), handshake);
            String call = process.request("tools/call",
                "{\"name\":\"echo\",\"arguments\":{\"text\":\"ping\"}}", 3000L);
            Assertions.assertTrue(call.contains("ping"), call);
            process.close();
            Assertions.assertTrue(process.waitFor(5L));
            Assertions.assertEquals(0, process.getExitCode());
        } finally {
            process.close();
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void requestTimeoutIsEnforced() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-process-");
        PluginProcess process = new PluginProcess(PluginTestSupport.executable(),
            PluginTestSupport.arguments(), directory);
        try {
            process.start();
            String failure = "";
            try {
                process.request("slow", "{}", 200L);
            } catch (IOException error) {
                failure = error.getMessage();
            }
            Assertions.assertTrue(failure.contains("timed out"), failure);
        } finally {
            process.close();
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void cancellationUnblocksOutstandingRequests() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-process-");
        PluginProcess process = new PluginProcess(PluginTestSupport.executable(),
            PluginTestSupport.arguments(), directory);
        try {
            process.start();
            PendingRequest pending = new PendingRequest(process);
            Thread caller = new Thread(pending, "tetherolide-plugin-cancel-test");
            caller.setDaemon(true);
            caller.start();
            Thread.sleep(150L);
            process.cancel();
            caller.join(3000L);
            Assertions.assertTrue(pending.error.contains("cancelled"), pending.error);
        } finally {
            process.close();
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void stderrBufferStaysBounded() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-process-");
        PluginProcess process = new PluginProcess(PluginTestSupport.executable(),
            PluginTestSupport.arguments(), directory);
        try {
            process.start();
            String result = process.request("noisy", "{}", 5000L);
            Assertions.assertTrue(result.contains("noisy-done"), result);
            process.close();
            Assertions.assertTrue(process.isOutputTruncated());
            Assertions.assertTrue(process.getStderrTail().length() > 0);
            Assertions.assertTrue(process.getStderrTail().length() <= 256 * 1024,
                Integer.toString(process.getStderrTail().length()));
        } finally {
            process.close();
            PluginTestSupport.deleteTree(directory);
        }
    }

    private static final class PendingRequest implements Runnable {

        private final PluginProcess process;
        private String error = "";

        PendingRequest(PluginProcess processValue) {
            this.process = processValue;
        }

        public void run() {
            try {
                process.request("slow", "{}", 10000L);
            } catch (IOException failure) {
                error = failure.getMessage();
            }
        }
    }
}
