package com.tetherolide.provider;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Structured deltas must accumulate in order and stop at a fixed bound. */
public final class StructuredDeltaAccumulationTest {

    @Test
    public void fragmentsAccumulateInOrderAndIgnoreOtherChunks() {
        StreamListener.StructuredAccumulator accumulator = new StreamListener.StructuredAccumulator();
        accumulator.onChunk(structured("weather.v1", "{\"temp\":"));

        InferenceChunk text = new InferenceChunk();
        text.setType(InferenceChunk.DELTA);
        text.setText(" ignored");
        accumulator.onChunk(text);

        accumulator.onChunk(structured("weather.v1", "21}"));

        Assertions.assertEquals("{\"temp\":21}", accumulator.getJson());
        Assertions.assertEquals("weather.v1", accumulator.getSchemaId());
        Assertions.assertFalse(accumulator.isTruncated());
    }

    @Test
    public void perChunkFragmentIsBounded() {
        InferenceChunk chunk = new InferenceChunk();
        chunk.setType(InferenceChunk.STRUCTURED_DELTA);
        chunk.setStructuredJson(repeat('x', InferenceChunk.MAX_STRUCTURED_CHARS + 5));

        Assertions.assertTrue(chunk.isStructuredTruncated());
        Assertions.assertEquals(InferenceChunk.MAX_STRUCTURED_CHARS, chunk.getStructuredJson().length());
    }

    @Test
    public void accumulatorStopsAtTheTotalBound() {
        StreamListener.StructuredAccumulator accumulator = new StreamListener.StructuredAccumulator();
        String fragment = repeat('a', InferenceChunk.MAX_STRUCTURED_CHARS);
        int chunks = (StreamListener.StructuredAccumulator.MAX_TOTAL_CHARS
                / InferenceChunk.MAX_STRUCTURED_CHARS) + 2;
        for (int index = 0; index < chunks; index++) {
            accumulator.onChunk(structured("large.v1", fragment));
        }

        Assertions.assertTrue(accumulator.isTruncated());
        Assertions.assertEquals(StreamListener.StructuredAccumulator.MAX_TOTAL_CHARS,
                accumulator.getJson().length());
    }

    @Test
    public void errorAndCompletionAreReported() {
        StreamListener.StructuredAccumulator accumulator = new StreamListener.StructuredAccumulator();
        accumulator.onChunk(structured("s1", "{}"));
        accumulator.onError(new IllegalStateException("boom"));

        Assertions.assertTrue(accumulator.isComplete());
        Assertions.assertEquals("boom", accumulator.getErrorMessage());

        StreamListener.StructuredAccumulator other = new StreamListener.StructuredAccumulator();
        other.onComplete();
        Assertions.assertTrue(other.isComplete());
        Assertions.assertEquals("", other.getErrorMessage());
    }

    private static InferenceChunk structured(String schemaId, String fragment) {
        InferenceChunk chunk = new InferenceChunk();
        chunk.setType(InferenceChunk.STRUCTURED_DELTA);
        chunk.setSchemaId(schemaId);
        chunk.setStructuredJson(fragment);
        return chunk;
    }

    private static String repeat(char value, int count) {
        StringBuilder builder = new StringBuilder(count);
        for (int index = 0; index < count; index++) {
            builder.append(value);
        }
        return builder.toString();
    }
}
