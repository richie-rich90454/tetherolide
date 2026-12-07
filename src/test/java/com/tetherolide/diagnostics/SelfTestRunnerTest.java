package com.tetherolide.diagnostics;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Runner aggregation, failure isolation, bounds and secret filtering. */
public class SelfTestRunnerTest {

    @TempDir
    Path tempDirectory;

    @Test
    public void reportAggregatesEveryOutcome() {
        SelfTestRunner runner = new SelfTestRunner();
        runner.add(new FixedCheck("pass", SelfTestOutcome.pass("ok")));
        runner.add(new FixedCheck("fail", SelfTestOutcome.fail("broken")));
        runner.add(new FixedCheck("skip", SelfTestOutcome.skip("not configured")));

        SelfTestReport report = runner.run();

        assertEquals(3, report.getResults().size());
        assertEquals(1, report.getPassCount());
        assertEquals(1, report.getFailCount());
        assertEquals(1, report.getSkipCount());
        assertEquals(SelfTestStatus.FAIL, report.getOverallStatus());
        assertFalse(report.isSuccessful());
    }

    @Test
    public void allPassGivesPassOverall() {
        SelfTestRunner runner = new SelfTestRunner();
        runner.add(new FixedCheck("one", SelfTestOutcome.pass("ok")));
        runner.add(new FixedCheck("two", SelfTestOutcome.pass("ok")));

        SelfTestReport report = runner.run();

        assertEquals(SelfTestStatus.PASS, report.getOverallStatus());
        assertTrue(report.isSuccessful());
    }

    @Test
    public void allSkippedGivesSkipOverall() {
        SelfTestRunner runner = new SelfTestRunner();
        runner.add(new FixedCheck("one", SelfTestOutcome.skip("missing")));

        SelfTestReport report = runner.run();

        assertEquals(SelfTestStatus.SKIP, report.getOverallStatus());
        assertTrue(report.isSuccessful());
    }

    @Test
    public void failingCheckBecomesFailAndKeepsRunning() {
        SelfTestRunner runner = new SelfTestRunner();
        runner.add(new ThrowingCheck("exploded"));
        runner.add(new FixedCheck("after", SelfTestOutcome.pass("still runs")));

        SelfTestReport report = runner.run();

        assertEquals(2, report.getResults().size());
        SelfTestResult failed = report.getResults().get(0);
        assertEquals(SelfTestStatus.FAIL, failed.getStatus());
        assertTrue(failed.getMessage().contains("IllegalStateException"));
        assertTrue(failed.getMessage().contains("exploded"));
        assertEquals(SelfTestStatus.PASS, report.getResults().get(1).getStatus());
    }

    @Test
    public void messagesAreBounded() {
        StringBuilder huge = new StringBuilder();
        for (int index = 0; index < 5000; index++) {
            huge.append('x');
        }
        SelfTestRunner runner = new SelfTestRunner();
        runner.add(new FixedCheck("long", SelfTestOutcome.pass(huge.toString())));

        SelfTestResult result = runner.run().getResults().get(0);

        assertTrue(result.getMessage().length() <= SelfTestRunner.MAX_MESSAGE_CHARS + 3);
        assertTrue(result.getMessage().endsWith("..."));
    }

    @Test
    public void credentialBearingMessagesAreRedacted() {
        SelfTestRunner runner = new SelfTestRunner();
        runner.add(new FixedCheck("secret", SelfTestOutcome.pass("api_key=sk-live-12345")));

        SelfTestResult result = runner.run().getResults().get(0);

        assertEquals("[redacted]", result.getMessage());
    }

    @Test
    public void endpointUserInfoIsRedacted() {
        SelfTestRunner runner = new SelfTestRunner();
        runner.add(new FixedCheck("endpoint",
            SelfTestOutcome.pass("connect https://user:pass@example.com/v1")));

        String message = runner.run().getResults().get(0).getMessage();

        assertFalse(message.contains("user:pass"));
        assertTrue(message.contains("[redacted]@example.com"));
    }

    @Test
    public void elapsedIsMeasuredAndStorageCheckUsesTheTempDirectory() {
        SelfTestChecks checks = new SelfTestChecks(null, tempDirectory, null, null);
        SelfTestRunner runner = new SelfTestRunner();
        checks.addTo(runner);

        SelfTestReport report = runner.run();

        SelfTestResult storage = find(report, "Storage");
        assertNotNull(storage);
        assertEquals(SelfTestStatus.PASS, storage.getStatus());
        assertTrue(storage.getElapsedMillis() >= 0L);
        assertEquals(SelfTestStatus.SKIP, find(report, "Database integrity").getStatus());
        assertEquals(SelfTestStatus.SKIP, find(report, "Backup create and verify").getStatus());
    }

    private static SelfTestResult find(SelfTestReport report, String name) {
        List<SelfTestResult> results = report.getResults();
        for (int index = 0; index < results.size(); index++) {
            if (name.equals(results.get(index).getName())) {
                return results.get(index);
            }
        }
        return null;
    }

    private static final class FixedCheck implements SelfTestCheck {

        private final String name;
        private final SelfTestOutcome outcome;

        FixedCheck(String nameValue, SelfTestOutcome outcomeValue) {
            this.name = nameValue;
            this.outcome = outcomeValue;
        }

        public String name() {
            return this.name;
        }

        public SelfTestOutcome run() {
            return this.outcome;
        }
    }

    private static final class ThrowingCheck implements SelfTestCheck {

        private final String message;

        ThrowingCheck(String messageValue) {
            this.message = messageValue;
        }

        public String name() {
            return "throwing";
        }

        public SelfTestOutcome run() {
            throw new IllegalStateException(this.message);
        }
    }
}
