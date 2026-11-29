package com.tetherolide.token.adapters;

import java.util.List;
import com.tetherolide.token.TokenCount;

/** Family-aware token counter whose results state their own exactness. */
public interface TokenizerAdapter {

    String familyId();

    boolean isExact();

    TokenCount count(String text);

    List<TokenCount> countBatch(List<String> texts);
}
