package com.tetherolide.diagnostics;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Runs named checks in order and turns each one into a bounded, secret-free result.
 *
 * <p>A check that throws becomes a FAIL instead of stopping the run. Messages are
 * filtered for credential markers and URL user-info, local paths are shortened,
 * and every message is capped at {@link #MAX_MESSAGE_CHARS}.</p>
 */
public final class SelfTestRunner {

    /** Longest message kept in a result. */
    public static final int MAX_MESSAGE_CHARS = 300;

    private static final String REDACTED = "[redacted]";
    private static final String ELLIPSIS = "...";

    // Why: any of these markers means the text may carry a credential, so it is dropped.
    private static final String[] KEY_MARKERS = {
        "api_key", "apikey", "api-key", "secret", "token", "password", "passwd",
        "authorization", "bearer ", "credential", "private_key", "private-key",
        "access_key", "access-key", "client_secret", "client-secret", "client_id", "sk-"
    };

    private final ArrayList<SelfTestCheck> checks = new ArrayList<SelfTestCheck>();

    public SelfTestRunner() {
    }

    public void add(SelfTestCheck check) {
        if (check != null) {
            this.checks.add(check);
        }
    }

    public int size() {
        return this.checks.size();
    }

    public SelfTestReport run() {
        ArrayList<SelfTestResult> results = new ArrayList<SelfTestResult>();
        for (int index = 0; index < this.checks.size(); index++) {
            SelfTestCheck check = this.checks.get(index);
            long started = System.nanoTime();
            SelfTestOutcome outcome = runOne(check);
            long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
            results.add(new SelfTestResult(check.name(), outcome.getStatus(),
                sanitize(outcome.getMessage()), elapsed));
        }
        return new SelfTestReport(results);
    }

    private static SelfTestOutcome runOne(SelfTestCheck check) {
        try {
            SelfTestOutcome outcome = check.run();
            if (outcome == null) {
                return SelfTestOutcome.fail("Check returned no result.");
            }
            return outcome;
        } catch (RuntimeException error) {
            String message = error.getMessage();
            return SelfTestOutcome.fail(error.getClass().getName()
                + (message == null ? "" : ": " + message));
        }
    }

    /**
     * Drops credential-bearing text, hides URL user-info, shortens local paths,
     * flattens whitespace and bounds the result.
     */
    static String sanitize(String message) {
        if (message == null || message.length() == 0) {
            return "";
        }
        String text = shortenLocalPaths(message);
        text = redactUserInfo(text);
        String lowered = text.toLowerCase(Locale.ROOT);
        for (int index = 0; index < KEY_MARKERS.length; index++) {
            if (lowered.indexOf(KEY_MARKERS[index]) >= 0) {
                return REDACTED;
            }
        }
        text = collapseWhitespace(text);
        if (text.length() > MAX_MESSAGE_CHARS) {
            return text.substring(0, MAX_MESSAGE_CHARS) + ELLIPSIS;
        }
        return text;
    }

    private static String shortenLocalPaths(String text) {
        String result = replace(text, System.getProperty("user.home"), "~");
        return replace(result, System.getProperty("user.dir"), "<workdir>");
    }

    private static String replace(String text, String target, String replacement) {
        if (target == null || target.length() < 3) {
            return text;
        }
        return text.replace(target, replacement);
    }

    /** Replaces "scheme://user:pass@host" user-info with "[redacted]". */
    private static String redactUserInfo(String text) {
        String current = text;
        int searchFrom = 0;
        while (true) {
            int scheme = current.indexOf("://", searchFrom);
            if (scheme < 0) {
                return current;
            }
            int start = scheme + 3;
            int at = current.indexOf('@', start);
            int space = firstWhitespace(current, start);
            if (at >= 0 && (space < 0 || at < space)) {
                current = current.substring(0, start) + REDACTED + current.substring(at);
                searchFrom = start + REDACTED.length() + 1;
            } else {
                searchFrom = start;
            }
        }
    }

    private static int firstWhitespace(String text, int from) {
        for (int index = from; index < text.length(); index++) {
            if (Character.isWhitespace(text.charAt(index))) {
                return index;
            }
        }
        return -1;
    }

    private static String collapseWhitespace(String text) {
        StringBuilder output = new StringBuilder();
        boolean pendingSpace = false;
        for (int index = 0; index < text.length(); index++) {
            char current = text.charAt(index);
            if (current == ' ' || current == '\n' || current == '\r' || current == '\t') {
                pendingSpace = output.length() > 0;
            } else {
                if (pendingSpace) {
                    output.append(' ');
                    pendingSpace = false;
                }
                output.append(current);
            }
        }
        return output.toString();
    }
}
