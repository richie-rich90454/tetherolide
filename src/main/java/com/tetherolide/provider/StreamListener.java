package com.tetherolide.provider;

/** Named callback for asynchronous inference output. */
public interface StreamListener {

    void onChunk(InferenceChunk chunk);

    void onError(Throwable error);

    void onComplete();

    /**
     * Deterministic consumer for structured-output streams.
     *
     * <p>Fragments are appended in arrival order and the total is bounded, so a
     * misbehaving provider cannot grow memory without limit. Non-structured chunks
     * are ignored, which lets the same listener sit in a mixed stream.</p>
     */
    final class StructuredAccumulator implements StreamListener {

        /** Largest accumulated JSON document kept by one accumulator. */
        public static final int MAX_TOTAL_CHARS = 1000000;

        private final StringBuilder json = new StringBuilder();
        private String schemaId = "";
        private String errorMessage = "";
        private boolean truncated;
        private boolean complete;

        public void onChunk(InferenceChunk chunk) {
            if (chunk == null || !InferenceChunk.STRUCTURED_DELTA.equals(chunk.getType())) {
                return;
            }
            if (schemaId.length() == 0) {
                schemaId = chunk.getSchemaId();
            }
            append(chunk.getStructuredJson());
        }

        private void append(String fragment) {
            if (fragment == null || fragment.length() == 0 || truncated) {
                return;
            }
            int room = MAX_TOTAL_CHARS - json.length();
            if (fragment.length() > room) {
                if (room > 0) {
                    json.append(fragment, 0, room);
                }
                truncated = true;
            } else {
                json.append(fragment);
            }
        }

        public void onError(Throwable error) {
            errorMessage = error == null ? "Unknown error" : error.getMessage();
            complete = true;
        }

        public void onComplete() {
            complete = true;
        }

        public String getJson() {
            return json.toString();
        }

        public String getSchemaId() {
            return schemaId;
        }

        public boolean isTruncated() {
            return truncated;
        }

        public String getErrorMessage() {
            return errorMessage;
        }

        public boolean isComplete() {
            return complete;
        }
    }
}
