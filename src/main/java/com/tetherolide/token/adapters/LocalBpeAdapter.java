package com.tetherolide.token.adapters;

import com.tetherolide.token.TokenCount;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * Exact token counting with a user-supplied HuggingFace-style tokenizer.json.
 *
 * <p>This is the highest-priority local adapter: it is only installed when the
 * {@code tokenizer.local.path} setting points at a file, and it never overrides
 * an official provider count. Its {@link TokenCount} is exact only when the whole
 * pipeline in the file (normalizer, added tokens, pre-tokenizer) was reproduced;
 * otherwise the count is a BPE count of a documented fallback split and is
 * reported as estimated.</p>
 */
public class LocalBpeAdapter implements TokenizerAdapter {

    /** Hard limit for the tokenizer file; larger files are rejected before parsing. */
    public static final long MAX_FILE_BYTES = 64L * 1024L * 1024L;

    private final String familyId;
    private final LocalBpeModel model;

    public LocalBpeAdapter(String familyId, LocalBpeModel model) {
        this.familyId = familyId == null || familyId.trim().length() == 0
            ? HeuristicAdapter.FAMILY_ID
            : familyId;
        this.model = model;
    }

    public static LocalBpeAdapter load(String path, String familyId) {
        if (path == null || path.trim().length() == 0) {
            throw new IllegalArgumentException("tokenizer.local.path is empty");
        }
        return load(Paths.get(path.trim()), familyId);
    }

    public static LocalBpeAdapter load(Path path, String familyId) {
        byte[] bytes;
        try {
            bytes = LocalBpeJson.readBounded(path);
        } catch (IOException error) {
            throw new IllegalArgumentException(
                "Unable to read tokenizer file " + path + ": " + error.getMessage(), error);
        }
        // bytes stays local: the model keeps only the parsed maps, so the file
        // contents become garbage as soon as this method returns.
        LocalBpeModel parsed = LocalBpeJson.parse(bytes);
        return new LocalBpeAdapter(familyId, parsed);
    }

    public String familyId() {
        return familyId;
    }

    public boolean isExact() {
        return model.isExact();
    }

    public TokenCount count(String text) {
        return new TokenCount(model.count(text), model.isExact());
    }

    /** Token ids for one string, useful for checking a loaded vocab against samples. */
    public List<Integer> encode(String text) {
        return model.encode(text);
    }

    public List<TokenCount> countBatch(List<String> texts) {
        ArrayList<TokenCount> result = new ArrayList<TokenCount>();
        if (texts == null) {
            return result;
        }
        for (int index = 0; index < texts.size(); index++) {
            result.add(count(texts.get(index)));
        }
        return result;
    }
}
