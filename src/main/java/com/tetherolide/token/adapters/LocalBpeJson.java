package com.tetherolide.token.adapters;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Bounded reader for HuggingFace-style tokenizer.json files.
 *
 * <p>Every collection is capped before it is stored, the byte stream is read only
 * up to {@link LocalBpeAdapter#MAX_FILE_BYTES}, and the file bytes are a local
 * variable that is not retained by the resulting model.</p>
 */
public class LocalBpeJson {

    public static final int MAX_VOCAB_ENTRIES = 1000000;
    public static final int MAX_MERGES = 1000000;
    public static final int MAX_TOKEN_CHARS = 4096;
    public static final int MAX_ADDED_TOKENS = 10000;

    private static final JsonFactory FACTORY = new JsonFactory();

    public static byte[] readBounded(Path path) throws IOException {
        long size = Files.size(path);
        if (size > LocalBpeAdapter.MAX_FILE_BYTES) {
            throw new IllegalArgumentException(
                "tokenizer.json is too large: " + size + " bytes, limit "
                    + LocalBpeAdapter.MAX_FILE_BYTES);
        }
        InputStream stream = Files.newInputStream(path);
        try {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream(
                (int) Math.min(size, 1024L * 1024L));
            byte[] chunk = new byte[8192];
            long total = 0;
            int read = stream.read(chunk);
            while (read != -1) {
                total += read;
                if (total > LocalBpeAdapter.MAX_FILE_BYTES) {
                    throw new IllegalArgumentException(
                        "tokenizer.json grew past the " + LocalBpeAdapter.MAX_FILE_BYTES
                            + " byte limit while reading");
                }
                buffer.write(chunk, 0, read);
                read = stream.read(chunk);
            }
            return buffer.toByteArray();
        } finally {
            stream.close();
        }
    }

    public static LocalBpeModel parse(byte[] bytes) {
        JsonParser parser = null;
        try {
            parser = FACTORY.createParser(bytes);
            return readRoot(parser);
        } catch (IOException error) {
            throw new IllegalArgumentException(
                "Malformed tokenizer.json: " + error.getMessage(), error);
        } finally {
            if (parser != null) {
                try {
                    parser.close();
                } catch (IOException ignored) {
                    // Reading from memory; nothing can be lost by a failed close.
                }
            }
        }
    }

    private static LocalBpeModel readRoot(JsonParser parser) throws IOException {
        if (parser.nextToken() != JsonToken.START_OBJECT) {
            throw new IllegalArgumentException("tokenizer.json root must be an object");
        }
        Build build = new Build();
        while (parser.nextToken() == JsonToken.FIELD_NAME) {
            String field = parser.currentName();
            parser.nextToken();
            if ("model".equals(field)) {
                readModel(parser, build);
            } else if ("pre_tokenizer".equals(field)) {
                build.preTokenizer = readPreTokenizer(parser);
            } else if ("normalizer".equals(field)) {
                build.normalizer = readNormalizer(parser);
            } else if ("added_tokens".equals(field)) {
                readAddedTokens(parser, build);
            } else {
                parser.skipChildren();
            }
        }
        return buildModel(build);
    }

    private static void readModel(JsonParser parser, Build build) throws IOException {
        if (parser.currentToken() != JsonToken.START_OBJECT) {
            throw new IllegalArgumentException("tokenizer.json model must be an object");
        }
        while (parser.nextToken() == JsonToken.FIELD_NAME) {
            String field = parser.currentName();
            JsonToken value = parser.nextToken();
            if ("type".equals(field) && value == JsonToken.VALUE_STRING) {
                build.modelType = parser.getText();
            } else if ("vocab".equals(field)) {
                readVocab(parser, build);
            } else if ("merges".equals(field)) {
                readMerges(parser, build);
            } else if ("unk_token".equals(field) && value == JsonToken.VALUE_STRING) {
                build.unkToken = parser.getText();
            } else if ("byte_fallback".equals(field)) {
                build.byteFallback = value == JsonToken.VALUE_TRUE;
            } else {
                parser.skipChildren();
            }
        }
    }

    private static void readVocab(JsonParser parser, Build build) throws IOException {
        if (parser.currentToken() != JsonToken.START_OBJECT) {
            throw new IllegalArgumentException("model.vocab must be an object");
        }
        int count = 0;
        while (parser.nextToken() == JsonToken.FIELD_NAME) {
            String token = parser.currentName();
            JsonToken value = parser.nextToken();
            if (value != JsonToken.VALUE_NUMBER_INT) {
                throw new IllegalArgumentException("model.vocab values must be integer ids");
            }
            int id = parser.getIntValue();
            if (id < 0) {
                throw new IllegalArgumentException("model.vocab ids must not be negative");
            }
            if (token.length() > MAX_TOKEN_CHARS) {
                throw new IllegalArgumentException("model.vocab token is longer than "
                    + MAX_TOKEN_CHARS + " characters");
            }
            count++;
            if (count > MAX_VOCAB_ENTRIES) {
                throw new IllegalArgumentException("model.vocab is larger than "
                    + MAX_VOCAB_ENTRIES + " entries");
            }
            if (build.vocab.containsKey(token)) {
                throw new IllegalArgumentException("model.vocab contains a duplicate token");
            }
            build.vocab.put(token, Integer.valueOf(id));
        }
        if (parser.currentToken() != JsonToken.END_OBJECT) {
            throw new IllegalArgumentException("model.vocab is not a complete object");
        }
        build.sawVocab = true;
    }

    private static void readMerges(JsonParser parser, Build build) throws IOException {
        if (parser.currentToken() != JsonToken.START_ARRAY) {
            throw new IllegalArgumentException("model.merges must be an array");
        }
        int rank = 0;
        while (parser.nextToken() != JsonToken.END_ARRAY) {
            if (rank >= MAX_MERGES) {
                throw new IllegalArgumentException("model.merges is larger than "
                    + MAX_MERGES + " entries");
            }
            String left;
            String right;
            if (parser.currentToken() == JsonToken.START_ARRAY) {
                if (parser.nextToken() != JsonToken.VALUE_STRING) {
                    throw new IllegalArgumentException("merge pairs must be strings");
                }
                left = parser.getText();
                if (parser.nextToken() != JsonToken.VALUE_STRING) {
                    throw new IllegalArgumentException("merge pairs must be strings");
                }
                right = parser.getText();
                if (parser.nextToken() != JsonToken.END_ARRAY) {
                    throw new IllegalArgumentException("merge pairs must have two strings");
                }
            } else if (parser.currentToken() == JsonToken.VALUE_STRING) {
                String pair = parser.getText();
                int space = pair.indexOf(' ');
                if (space <= 0 || space >= pair.length() - 1) {
                    throw new IllegalArgumentException(
                        "string merges must contain two space-separated tokens");
                }
                left = pair.substring(0, space);
                right = pair.substring(space + 1);
            } else {
                throw new IllegalArgumentException("model.merges entries must be pairs");
            }
            addMerge(build, left, right, rank);
            rank++;
        }
    }

    private static void addMerge(Build build, String left, String right, int rank) {
        Integer leftId = build.vocab.get(left);
        Integer rightId = build.vocab.get(right);
        if (leftId == null || rightId == null) {
            build.mergeResults.add(Integer.valueOf(-1));
            return;
        }
        long key = LocalBpeModel.pairKey(leftId.intValue(), rightId.intValue());
        if (!build.mergeRanks.containsKey(Long.valueOf(key))) {
            build.mergeRanks.put(Long.valueOf(key), Integer.valueOf(rank));
        }
        Integer merged = build.vocab.get(left + right);
        build.mergeResults.add(merged == null ? Integer.valueOf(-1) : merged);
    }

    private static void readAddedTokens(JsonParser parser, Build build) throws IOException {
        if (parser.currentToken() != JsonToken.START_ARRAY) {
            parser.skipChildren();
            return;
        }
        int count = 0;
        while (parser.nextToken() != JsonToken.END_ARRAY) {
            if (parser.currentToken() != JsonToken.START_OBJECT) {
                parser.skipChildren();
                continue;
            }
            count = readAddedToken(parser, build, count);
        }
    }

    private static int readAddedToken(JsonParser parser, Build build, int count)
            throws IOException {
        AddedToken token = new AddedToken();
        while (parser.nextToken() == JsonToken.FIELD_NAME) {
            readAddedTokenField(parser, token);
        }
        if (token.content == null) {
            return count;
        }
        return storeAddedToken(build, token, count);
    }

    private static void readAddedTokenField(JsonParser parser, AddedToken token)
            throws IOException {
        String field = parser.currentName();
        JsonToken value = parser.nextToken();
        if ("content".equals(field) && value == JsonToken.VALUE_STRING) {
            token.content = parser.getText();
        } else if ("id".equals(field) && value == JsonToken.VALUE_NUMBER_INT) {
            token.id = parser.getIntValue();
        } else if (isPositionField(field) && value == JsonToken.VALUE_TRUE) {
            token.losesPositions = true;
        } else {
            parser.skipChildren();
        }
    }

    private static boolean isPositionField(String field) {
        return "lstrip".equals(field) || "rstrip".equals(field) || "single_word".equals(field);
    }

    private static int storeAddedToken(Build build, AddedToken token, int count) {
        int next = count + 1;
        if (next > MAX_ADDED_TOKENS) {
            throw new IllegalArgumentException("added_tokens is larger than "
                + MAX_ADDED_TOKENS + " entries");
        }
        if (token.content.length() > MAX_TOKEN_CHARS) {
            throw new IllegalArgumentException("an added token is longer than "
                + MAX_TOKEN_CHARS + " characters");
        }
        build.addedTokenIds.put(token.content, Integer.valueOf(token.id));
        if (token.losesPositions) {
            // lstrip/rstrip/single_word matching is not reproduced.
            build.addedTokenExact = false;
        }
        return next;
    }

    private static BpePreTokenizer readPreTokenizer(JsonParser parser) throws IOException {
        if (parser.currentToken() == JsonToken.VALUE_NULL) {
            return BpePreTokenizer.identity();
        }
        if (parser.currentToken() != JsonToken.START_OBJECT) {
            parser.skipChildren();
            return BpePreTokenizer.approximate();
        }
        PreTokenizerState state = new PreTokenizerState();
        while (parser.nextToken() == JsonToken.FIELD_NAME) {
            readPreTokenizerField(parser, state);
        }
        String type = state.type;
        if (type == null) {
            return BpePreTokenizer.approximate();
        }
        if ("Sequence".equals(type)) {
            BpePreTokenizer tokenizer = BpePreTokenizer.sequence(state.stages);
            if (!state.exact) {
                tokenizer = tokenizer.inexact();
            }
            if (state.metaspacePrepend) {
                tokenizer = tokenizer.withMetaspacePrepend();
            }
            return tokenizer;
        }
        if ("Whitespace".equals(type) || "WhitespaceSplit".equals(type)) {
            return BpePreTokenizer.single(BpePreTokenizer.STAGE_WHITESPACE);
        }
        if ("BertPreTokenizer".equals(type)) {
            return BpePreTokenizer.single(BpePreTokenizer.STAGE_BERT);
        }
        if ("Punctuation".equals(type)) {
            return BpePreTokenizer.single(BpePreTokenizer.STAGE_PUNCTUATION);
        }
        if ("Metaspace".equals(type)) {
            return metaspace(state);
        }
        if ("ByteLevel".equals(type)) {
            if (state.useRegex) {
                return BpePreTokenizer.single(BpePreTokenizer.STAGE_BYTE_LEVEL);
            }
            return BpePreTokenizer.single(BpePreTokenizer.STAGE_BYTE_LEVEL_PLAIN);
        }
        return BpePreTokenizer.approximate();
    }

    private static BpePreTokenizer metaspace(PreTokenizerState state) {
        boolean prepend = state.addPrefixSpace || !"never".equals(state.prependScheme);
        boolean exact = !"first".equals(state.prependScheme);
        BpePreTokenizer tokenizer = BpePreTokenizer.single(BpePreTokenizer.STAGE_METASPACE);
        if (!exact) {
            tokenizer = tokenizer.inexact();
        }
        if (prepend) {
            tokenizer = tokenizer.withMetaspacePrepend();
        }
        return tokenizer;
    }

    private static void readPreTokenizerField(JsonParser parser, PreTokenizerState state)
            throws IOException {
        String field = parser.currentName();
        JsonToken value = parser.nextToken();
        if ("type".equals(field) && value == JsonToken.VALUE_STRING) {
            state.type = parser.getText();
        } else if ("pretokenizers".equals(field) && value == JsonToken.START_ARRAY) {
            while (parser.nextToken() != JsonToken.END_ARRAY) {
                BpePreTokenizer child = readPreTokenizer(parser);
                state.stages.addAll(child.getStages());
                state.exact = state.exact && child.isExact();
                state.metaspacePrepend = state.metaspacePrepend || child.isMetaspacePrepend();
            }
        } else if ("use_regex".equals(field)
                && (value == JsonToken.VALUE_TRUE || value == JsonToken.VALUE_FALSE)) {
            state.useRegex = parser.getBooleanValue();
        } else if ("prepend_scheme".equals(field) && value == JsonToken.VALUE_STRING) {
            state.prependScheme = parser.getText();
        } else if ("add_prefix_space".equals(field) && value == JsonToken.VALUE_TRUE) {
            state.addPrefixSpace = true;
        } else {
            parser.skipChildren();
        }
    }

    /** Mutable parse state for one added_tokens entry. */
    private static final class AddedToken {
        private String content;
        private int id = -1;
        private boolean losesPositions;
    }

    /** Mutable parse state for one pre-tokenizer object. */
    private static final class PreTokenizerState {
        private String type;
        private String prependScheme;
        private boolean addPrefixSpace;
        private boolean useRegex = true;
        private final ArrayList<String> stages = new ArrayList<String>();
        private boolean exact = true;
        private boolean metaspacePrepend;
    }

    private static BpeNormalizer readNormalizer(JsonParser parser) throws IOException {
        if (parser.currentToken() == JsonToken.VALUE_NULL) {
            return BpeNormalizer.identity();
        }
        if (parser.currentToken() != JsonToken.START_OBJECT) {
            parser.skipChildren();
            return BpeNormalizer.unsupported();
        }
        String type = null;
        ArrayList<String> operations = new ArrayList<String>();
        boolean exact = true;
        while (parser.nextToken() == JsonToken.FIELD_NAME) {
            String field = parser.currentName();
            JsonToken value = parser.nextToken();
            if ("type".equals(field) && value == JsonToken.VALUE_STRING) {
                type = parser.getText();
            } else if ("normalizers".equals(field) && value == JsonToken.START_ARRAY) {
                while (parser.nextToken() != JsonToken.END_ARRAY) {
                    BpeNormalizer child = readNormalizer(parser);
                    operations.addAll(child.getOperations());
                    exact = exact && child.isExact();
                }
            } else {
                parser.skipChildren();
            }
        }
        if (type == null) {
            return BpeNormalizer.unsupported();
        }
        if ("Sequence".equals(type)) {
            return new BpeNormalizer(operations, exact);
        }
        if ("Lowercase".equals(type)) {
            operations.add(BpeNormalizer.OP_LOWERCASE);
            return new BpeNormalizer(operations, true);
        }
        if (isUnicodeForm(type)) {
            operations.add(type);
            return new BpeNormalizer(operations, true);
        }
        return BpeNormalizer.unsupported();
    }

    private static boolean isUnicodeForm(String type) {
        return "NFC".equals(type) || "NFD".equals(type)
            || "NFKC".equals(type) || "NFKD".equals(type);
    }

    private static LocalBpeModel buildModel(Build build) {
        if (!"BPE".equals(build.modelType)) {
            throw new IllegalArgumentException(
                "only BPE tokenizer models are supported, found: " + build.modelType);
        }
        if (!build.sawVocab) {
            throw new IllegalArgumentException("tokenizer.json has no model.vocab");
        }
        int unkId = -1;
        if (build.unkToken != null) {
            Integer fromVocab = build.vocab.get(build.unkToken);
            Integer fromAdded = build.addedTokenIds.get(build.unkToken);
            if (fromVocab != null) {
                unkId = fromVocab.intValue();
            } else if (fromAdded != null) {
                unkId = fromAdded.intValue();
            }
        }
        HashMap<Character, List<String>> addedByFirstChar =
            new HashMap<Character, List<String>>();
        for (String token : build.addedTokenIds.keySet()) {
            if (token.length() == 0) {
                continue;
            }
            Character first = Character.valueOf(token.charAt(0));
            List<String> bucket = addedByFirstChar.get(first);
            if (bucket == null) {
                bucket = new ArrayList<String>();
                addedByFirstChar.put(first, bucket);
            }
            bucket.add(token);
        }
        for (List<String> bucket : addedByFirstChar.values()) {
            LocalBpeModel.sortLongestFirst(bucket);
        }
        boolean exact = build.addedTokenExact
            && build.preTokenizer.isExact()
            && build.normalizer.isExact();
        return new LocalBpeModel(build.vocab, build.mergeRanks, build.mergeResults,
            build.addedTokenIds, addedByFirstChar, build.preTokenizer, build.normalizer,
            build.byteFallback, unkId, exact);
    }

    private static class Build {
        private final Map<String, Integer> vocab = new HashMap<String, Integer>();
        private final Map<Long, Integer> mergeRanks = new HashMap<Long, Integer>();
        private final List<Integer> mergeResults = new ArrayList<Integer>();
        private final Map<String, Integer> addedTokenIds = new HashMap<String, Integer>();
        private BpePreTokenizer preTokenizer = BpePreTokenizer.identity();
        private BpeNormalizer normalizer = BpeNormalizer.identity();
        private String modelType;
        private String unkToken;
        private boolean byteFallback;
        private boolean sawVocab;
        private boolean addedTokenExact = true;
    }
}
