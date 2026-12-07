package com.tetherolide.token;

import com.tetherolide.token.adapters.FixedCountSource;
import com.tetherolide.token.adapters.TokenizerAdapter;
import com.tetherolide.token.adapters.TokenizerRegistry;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Tests that non-text parts are counted explicitly and never silently zero. */
public class MultimodalCounterTest {

    @Test
    public void imageHasANonzeroEstimate() {
        MultimodalCounter counter = new MultimodalCounter(new TokenEstimator());
        ArrayList<ContentPart> textOnly = new ArrayList<ContentPart>();
        textOnly.add(ContentPart.text("hello"));
        ArrayList<ContentPart> withImage = new ArrayList<ContentPart>();
        withImage.add(ContentPart.text("hello"));
        withImage.add(ContentPart.image(-1L));

        TokenCount textCount = counter.count(textOnly);
        TokenCount imageCount = counter.count(withImage);

        Assertions.assertTrue(imageCount.getCount() > textCount.getCount());
        Assertions.assertEquals(MultimodalCounter.IMAGE_TOKENS,
            imageCount.getCount() - textCount.getCount());
        Assertions.assertFalse(imageCount.isExact());
    }

    @Test
    public void explicitEstimateIsUsed() {
        MultimodalCounter counter = new MultimodalCounter(new TokenEstimator());
        ArrayList<ContentPart> parts = new ArrayList<ContentPart>();
        parts.add(ContentPart.image(150L));

        Assertions.assertEquals(150, counter.count(parts).getCount());
    }

    @Test
    public void audioAndFileScaleWithTheirUnits() {
        MultimodalCounter counter = new MultimodalCounter(new TokenEstimator());
        ArrayList<ContentPart> audio = new ArrayList<ContentPart>();
        audio.add(ContentPart.audio(10L));
        ArrayList<ContentPart> file = new ArrayList<ContentPart>();
        file.add(ContentPart.file(2048L));

        Assertions.assertEquals(10L * MultimodalCounter.AUDIO_TOKENS_PER_SECOND,
            counter.count(audio).getCount());
        Assertions.assertEquals(2L * MultimodalCounter.FILE_TOKENS_PER_KILOBYTE,
            counter.count(file).getCount());
    }

    @Test
    public void textOnlyKeepsAdapterExactness() {
        TokenizerRegistry registry = new TokenizerRegistry(new FixedCountSource(7));
        TokenizerAdapter adapter = registry.adapterFor("gpt-4o");
        MultimodalCounter counter = new MultimodalCounter(adapter);
        ArrayList<ContentPart> parts = new ArrayList<ContentPart>();
        parts.add(ContentPart.text("abcd"));

        TokenCount count = counter.count(parts);

        Assertions.assertEquals(7, count.getCount());
        Assertions.assertTrue(count.isExact());
    }

    @Test
    public void mixedPartsAreNeverExact() {
        TokenizerRegistry registry = new TokenizerRegistry(new FixedCountSource(7));
        MultimodalCounter counter = new MultimodalCounter(registry.adapterFor("gpt-4o"));
        ArrayList<ContentPart> parts = new ArrayList<ContentPart>();
        parts.add(ContentPart.text("abcd"));
        parts.add(ContentPart.image(-1L));

        TokenCount count = counter.count(parts);

        Assertions.assertEquals(7 + MultimodalCounter.IMAGE_TOKENS, count.getCount());
        Assertions.assertFalse(count.isExact());
    }

    @Test
    public void emptyInputIsZeroButNotExact() {
        MultimodalCounter counter = new MultimodalCounter(new TokenEstimator());
        TokenCount nullCount = counter.count(null);
        TokenCount emptyCount = counter.count(new ArrayList<ContentPart>());

        Assertions.assertEquals(0, nullCount.getCount());
        Assertions.assertFalse(nullCount.isExact());
        Assertions.assertEquals(0, emptyCount.getCount());
        Assertions.assertFalse(emptyCount.isExact());
    }

    @Test
    public void unknownModalityIsNeverZero() {
        MultimodalCounter counter = new MultimodalCounter(new TokenEstimator());
        ArrayList<ContentPart> parts = new ArrayList<ContentPart>();
        parts.add(new ContentPart("video", "", 0L, -1L));

        Assertions.assertEquals(1, counter.count(parts).getCount());
    }

    @Test
    public void estimatorAndRegistryExposePartCounting() {
        ArrayList<ContentPart> parts = new ArrayList<ContentPart>();
        parts.add(ContentPart.text("abcd"));
        parts.add(ContentPart.image(-1L));

        TokenCount fromEstimator = new TokenEstimator().countParts(parts);
        TokenizerRegistry registry = new TokenizerRegistry(new FixedCountSource(7));
        TokenCount fromRegistry = registry.countParts("gpt-4o", parts);
        List<TokenCount> batch = registry.adapterFor("gpt-4o").countBatch(new ArrayList<String>());

        Assertions.assertTrue(fromEstimator.getCount() > 0);
        Assertions.assertEquals(7 + MultimodalCounter.IMAGE_TOKENS, fromRegistry.getCount());
        Assertions.assertEquals(0, batch.size());
    }
}
