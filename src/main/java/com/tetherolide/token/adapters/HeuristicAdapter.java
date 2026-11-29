package com.tetherolide.token.adapters;

import java.util.ArrayList;
import java.util.List;
import com.tetherolide.token.TokenCount;

/** Conservative inexact counter that bills CJK code points differently from Latin runs. */
public class HeuristicAdapter implements TokenizerAdapter {

    public static final String FAMILY_ID = "generic";

    private final String familyId;

    public HeuristicAdapter() {
        this.familyId = FAMILY_ID;
    }

    public HeuristicAdapter(String familyId) {
        this.familyId = familyId;
    }

    public String familyId() {
        return familyId;
    }

    public boolean isExact() {
        return false;
    }

    public TokenCount count(String text) {
        if (text == null || text.length() == 0) {
            return new TokenCount(0, false);
        }
        int cjkCost = isCjkHeavy(text) ? 2 : 1;
        int tokens = 0;
        int index = 0;
        int length = text.length();
        while (index < length) {
            int codePoint = text.codePointAt(index);
            int width = Character.charCount(codePoint);
            if (Character.isWhitespace(codePoint)) {
                // Whitespace carries no token cost.
            } else if (isCjk(codePoint)) {
                tokens += cjkCost;
            } else if (Character.isLetterOrDigit(codePoint)) {
                int runLength = 0;
                int scan = index;
                while (scan < length) {
                    int next = text.codePointAt(scan);
                    if (!Character.isLetterOrDigit(next) || isCjk(next)) {
                        break;
                    }
                    runLength++;
                    scan += Character.charCount(next);
                }
                tokens += (runLength + 3) / 4;
                index = scan;
                continue;
            } else {
                tokens++;
            }
            index += width;
        }
        return new TokenCount(tokens, false);
    }

    public List<TokenCount> countBatch(List<String> texts) {
        ArrayList<TokenCount> result = new ArrayList<TokenCount>();
        if (texts == null) {
            return result;
        }
        for (int i = 0; i < texts.size(); i++) {
            result.add(count(texts.get(i)));
        }
        return result;
    }

    private boolean isCjkHeavy(String text) {
        int cjkCount = 0;
        int nonWhitespaceCount = 0;
        int index = 0;
        while (index < text.length()) {
            int codePoint = text.codePointAt(index);
            if (!Character.isWhitespace(codePoint)) {
                nonWhitespaceCount++;
                if (isCjk(codePoint)) {
                    cjkCount++;
                }
            }
            index += Character.charCount(codePoint);
        }
        return nonWhitespaceCount > 0 && cjkCount * 2 >= nonWhitespaceCount;
    }

    private boolean isCjk(int codePoint) {
        if (Character.isIdeographic(codePoint)) {
            return true;
        }
        if (codePoint >= 0x3040 && codePoint <= 0x30FF) {
            return true;
        }
        return codePoint >= 0xAC00 && codePoint <= 0xD7AF;
    }
}
