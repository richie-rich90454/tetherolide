package com.tetherolide.token.adapters;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Byte-pair-encoding model parsed from a HuggingFace-style tokenizer.json.
 *
 * <p>All maps are bounded by the caps enforced in {@link LocalBpeJson}. Merges are
 * keyed by a single long per symbol pair, so no string is allocated per merge step.
 * The parsed file contents are never retained: only the vocab, merge table and
 * the small pipeline description live in this object.</p>
 */
public class LocalBpeModel {

    private static final String[] BYTE_TOKENS = buildByteTokens();

    private final Map<String, Integer> vocab;
    private final Map<Long, Integer> mergeRanks;
    private final List<Integer> mergeResults;
    private final Map<String, Integer> addedTokenIds;
    private final Map<Character, List<String>> addedByFirstChar;
    private final BpePreTokenizer preTokenizer;
    private final BpeNormalizer normalizer;
    private final boolean byteFallback;
    private final int unkId;
    private final boolean exact;

    public LocalBpeModel(Map<String, Integer> vocab, Map<Long, Integer> mergeRanks,
            List<Integer> mergeResults, Map<String, Integer> addedTokenIds,
            Map<Character, List<String>> addedByFirstChar, BpePreTokenizer preTokenizer,
            BpeNormalizer normalizer, boolean byteFallback, int unkId, boolean exact) {
        this.vocab = vocab;
        this.mergeRanks = mergeRanks;
        this.mergeResults = mergeResults;
        this.addedTokenIds = addedTokenIds;
        this.addedByFirstChar = addedByFirstChar;
        this.preTokenizer = preTokenizer;
        this.normalizer = normalizer;
        this.byteFallback = byteFallback;
        this.unkId = unkId;
        this.exact = exact;
    }

    public boolean isExact() {
        return exact;
    }

    public int vocabSize() {
        return vocab.size();
    }

    public int mergeCount() {
        return mergeResults.size();
    }

    public long count(String text) {
        return encode(text).size();
    }

    /** Token ids in model order; -1 marks an unknown piece when no unk token exists. */
    public List<Integer> encode(String text) {
        ArrayList<Integer> result = new ArrayList<Integer>();
        if (text == null || text.length() == 0) {
            return result;
        }
        // Added tokens are matched on the raw text, the way the reference
        // implementation matches non-normalized tokens; everything between them
        // goes through the normalizer and the pre-tokenizer.
        int index = 0;
        StringBuilder pending = new StringBuilder();
        while (index < text.length()) {
            String match = matchAddedToken(text, index);
            if (match == null) {
                int codePoint = text.codePointAt(index);
                pending.appendCodePoint(codePoint);
                index += Character.charCount(codePoint);
            } else {
                encodeSegment(normalizer.apply(pending.toString()), result);
                pending.setLength(0);
                Integer addedId = addedTokenIds.get(match);
                result.add(addedId == null ? Integer.valueOf(-1) : addedId);
                index += match.length();
            }
        }
        encodeSegment(normalizer.apply(pending.toString()), result);
        return result;
    }

    private String matchAddedToken(String text, int index) {
        if (addedByFirstChar.isEmpty()) {
            // why: no added tokens are registered, so nothing can match
            return null;
        }
        List<String> candidates = addedByFirstChar.get(Character.valueOf(text.charAt(index)));
        if (candidates == null) {
            // why: no added token starts with this character
            return null;
        }
        for (int position = 0; position < candidates.size(); position++) {
            String candidate = candidates.get(position);
            if (text.startsWith(candidate, index)) {
                return candidate;
            }
        }
        // why: candidates exist for this character but none matches at this position
        return null;
    }

    private void encodeSegment(String segment, List<Integer> result) {
        if (segment.length() == 0) {
            return;
        }
        List<String> chunks = preTokenizer.split(segment);
        for (int index = 0; index < chunks.size(); index++) {
            String chunk = chunks.get(index);
            if (chunk.length() == 0) {
                continue;
            }
            ArrayList<Integer> symbols = initialSymbols(chunk);
            merge(symbols);
            for (int position = 0; position < symbols.size(); position++) {
                result.add(symbols.get(position));
            }
        }
    }

    private ArrayList<Integer> initialSymbols(String chunk) {
        ArrayList<Integer> symbols = new ArrayList<Integer>();
        int index = 0;
        while (index < chunk.length()) {
            String piece;
            if (preTokenizer.isByteLevel()) {
                piece = String.valueOf(chunk.charAt(index));
                index++;
            } else {
                int codePoint = chunk.codePointAt(index);
                int width = Character.charCount(codePoint);
                piece = chunk.substring(index, index + width);
                index += width;
            }
            addSymbol(piece, symbols);
        }
        return symbols;
    }

    private void addSymbol(String piece, List<Integer> symbols) {
        Integer id = vocab.get(piece);
        if (id != null) {
            symbols.add(id);
            return;
        }
        if (byteFallback && addByteSymbols(piece, symbols)) {
            return;
        }
        symbols.add(Integer.valueOf(unkId));
    }

    private boolean addByteSymbols(String piece, List<Integer> symbols) {
        byte[] bytes = piece.getBytes(StandardCharsets.UTF_8);
        for (int index = 0; index < bytes.length; index++) {
            if (!vocab.containsKey(BYTE_TOKENS[bytes[index] & 0xFF])) {
                return false;
            }
        }
        for (int index = 0; index < bytes.length; index++) {
            symbols.add(vocab.get(BYTE_TOKENS[bytes[index] & 0xFF]));
        }
        return true;
    }

    private static String[] buildByteTokens() {
        String[] table = new String[256];
        for (int value = 0; value < 256; value++) {
            String hex = Integer.toHexString(value).toUpperCase(Locale.ROOT);
            if (hex.length() < 2) {
                hex = "0" + hex;
            }
            table[value] = "<0x" + hex + ">";
        }
        return table;
    }

    /**
     * Repeatedly merges the lowest-rank adjacent pair. Quadratic in chunk length,
     * which is fine because pre-tokenization keeps chunks word-sized.
     */
    private void merge(ArrayList<Integer> symbols) {
        while (symbols.size() > 1) {
            int bestRank = Integer.MAX_VALUE;
            int bestPosition = -1;
            for (int index = 0; index < symbols.size() - 1; index++) {
                Integer rank = mergeRanks.get(
                    pairKey(symbols.get(index).intValue(), symbols.get(index + 1).intValue()));
                if (rank != null && rank.intValue() < bestRank) {
                    bestRank = rank.intValue();
                    bestPosition = index;
                }
            }
            if (bestPosition < 0) {
                return;
            }
            int result = mergeResults.get(bestRank).intValue();
            if (result < 0) {
                return;
            }
            int left = symbols.get(bestPosition).intValue();
            int right = symbols.get(bestPosition + 1).intValue();
            ArrayList<Integer> next = new ArrayList<Integer>(symbols.size());
            int index = 0;
            while (index < symbols.size()) {
                boolean pair = index + 1 < symbols.size()
                    && symbols.get(index).intValue() == left
                    && symbols.get(index + 1).intValue() == right;
                if (pair) {
                    next.add(Integer.valueOf(result));
                    index += 2;
                } else {
                    next.add(symbols.get(index));
                    index++;
                }
            }
            symbols.clear();
            symbols.addAll(next);
        }
    }

    static long pairKey(int left, int right) {
        return ((long) left << 32) | (right & 0xFFFFFFFFL);
    }

    /** Longest-first ordering so a shorter added token never hides a longer one. */
    static void sortLongestFirst(List<String> tokens) {
        for (int index = 1; index < tokens.size(); index++) {
            String current = tokens.get(index);
            int position = index - 1;
            while (position >= 0 && tokens.get(position).length() < current.length()) {
                tokens.set(position + 1, tokens.get(position));
                position--;
            }
            tokens.set(position + 1, current);
        }
    }
}
