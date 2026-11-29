package com.tetherolide.token;

/**
 * Conservative fallback token accounting. Provider-reported counts always win; the
 * estimate is deliberately high enough that a budget based on it stays safe.
 */
public class TokenEstimator {

    public TokenCount count(String text) {
        if (text == null || text.length() == 0) {
            return new TokenCount(0, false);
        }
        int tokens = 0;
        int index = 0;
        int length = text.length();
        while (index < length) {
            char current = text.charAt(index);
            if (Character.isWhitespace(current)) {
                index++;
            } else if (Character.isLetterOrDigit(current)) {
                int start = index;
                while (index < length && Character.isLetterOrDigit(text.charAt(index))) {
                    index++;
                }
                int wordLength = index - start;
                tokens += (wordLength + 3) / 4;
            } else {
                tokens++;
                index++;
            }
        }
        return new TokenCount(tokens, false);
    }

    public TokenCount exact(long providerCount) {
        return new TokenCount(providerCount, true);
    }
}
