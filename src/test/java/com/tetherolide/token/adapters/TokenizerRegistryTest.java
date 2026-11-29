package com.tetherolide.token.adapters;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import com.tetherolide.token.TokenCount;

/** Tests family selection, unknown-family fallback and registry batch consistency. */
public class TokenizerRegistryTest {

    @Test
    public void knownFamiliesMapToTheirIds() {
        TokenizerRegistry registry = new TokenizerRegistry(new FixedCountSource(4));
        String[] hints = {"gpt-4o", "claude-3", "gemini-pro", "llama-3", "generic"};
        String[] expected = {"gpt", "claude", "gemini", "llama", "generic"};
        for (int i = 0; i < hints.length; i++) {
            Assertions.assertEquals(expected[i], registry.familyIdFor(hints[i]));
            Assertions.assertEquals(expected[i], registry.adapterFor(hints[i]).familyId());
        }
    }

    @Test
    public void familyMatchingIsCaseInsensitive() {
        TokenizerRegistry registry = new TokenizerRegistry(new FixedCountSource(4));
        Assertions.assertEquals("gpt", registry.familyIdFor("GPT4"));
        Assertions.assertEquals("claude", registry.familyIdFor("Anthropic-Claude"));
    }

    @Test
    public void unknownFamilyUsesInexactHeuristic() {
        TokenizerRegistry registry = new TokenizerRegistry(new FixedCountSource(4));
        Assertions.assertEquals("generic", registry.familyIdFor("phi-3"));
        TokenizerAdapter adapter = registry.adapterFor("phi-3");
        Assertions.assertEquals("generic", adapter.familyId());
        Assertions.assertFalse(adapter.isExact());
        TokenCount count = adapter.count("abcd");
        Assertions.assertEquals(1, count.getCount());
        Assertions.assertFalse(count.isExact());
    }

    @Test
    public void nullHintUsesGenericHeuristic() {
        TokenizerRegistry registry = new TokenizerRegistry(new FixedCountSource(4));
        Assertions.assertEquals("generic", registry.familyIdFor(null));
        Assertions.assertFalse(registry.adapterFor(null).isExact());
    }

    @Test
    public void nullSourceNeverProducesExactCounts() {
        TokenizerRegistry registry = new TokenizerRegistry(null);
        TokenizerAdapter adapter = registry.adapterFor("gpt-4o");
        Assertions.assertFalse(adapter.isExact());
        Assertions.assertFalse(adapter.count("abcd").isExact());
    }

    @Test
    public void batchMatchesIndividualCountsThroughRegistry() {
        TokenizerRegistry registry = new TokenizerRegistry(new FixedCountSource(9));
        TokenizerAdapter adapter = registry.adapterFor("claude-3");
        ArrayList<String> texts = new ArrayList<String>();
        texts.add("abcd");
        texts.add("你好世界");
        texts.add("");
        List<TokenCount> batch = adapter.countBatch(texts);
        Assertions.assertEquals(texts.size(), batch.size());
        for (int i = 0; i < texts.size(); i++) {
            TokenCount single = adapter.count(texts.get(i));
            Assertions.assertEquals(single.getCount(), batch.get(i).getCount());
            Assertions.assertEquals(single.isExact(), batch.get(i).isExact());
            Assertions.assertTrue(batch.get(i).isExact());
        }
    }
}
