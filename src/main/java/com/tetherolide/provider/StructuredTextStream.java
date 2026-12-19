package com.tetherolide.provider;

/**
 * Turns a stream of provider text fragments into structured deltas once the text
 * is known to be JSON.
 *
 * <p>The decision is made from the first non-space character: JSON structured
 * output starts with an object or array. Nothing is emitted for plain text, so a
 * provider that ignores a JSON response format produces no fabricated delta.</p>
 *
 * <p>shortcut: trailing prose after a complete JSON value is still forwarded as
 * structured, upgrade to a depth counter if providers start mixing text and JSON.</p>
 */
final class StructuredTextStream {

    private final String schemaId;
    private boolean started;

    StructuredTextStream(String schemaIdValue) {
        this.schemaId = schemaIdValue == null ? StructuredOutput.TEXT_SCHEMA : schemaIdValue;
        this.started = false;
    }

    /** The structured chunk for this fragment, or null when the text is still plain. */
    InferenceChunk next(String fragment) {
        if (fragment == null || fragment.length() == 0) {
            return null;
        }
        if (!started) {
            if (!StructuredOutput.opensJson(fragment)) {
                return null; // why: the fragment does not open JSON
            }
            started = true;
        }
        return StructuredOutput.delta(schemaId, fragment);
    }

    boolean isStarted() {
        return started;
    }
}
