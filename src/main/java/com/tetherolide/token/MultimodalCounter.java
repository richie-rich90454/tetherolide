package com.tetherolide.token;

import com.tetherolide.token.adapters.TokenizerAdapter;
import java.util.List;

/**
 * Counts text and non-text parts together. Text uses the adapter and may be exact.
 * Attachments are always estimates, and an attachment with no useful size still
 * costs at least one token so it is never silently free.
 */
public class MultimodalCounter {

    /** Conservative flat cost of one image when the caller gives no estimate. */
    public static final long IMAGE_TOKENS = 256L;
    /** Conservative cost of one second of audio. */
    public static final long AUDIO_TOKENS_PER_SECOND = 50L;
    /** Conservative cost of one kibibyte of opaque file content. */
    public static final long FILE_TOKENS_PER_KILOBYTE = 256L;

    private final TokenizerAdapter adapter;

    public MultimodalCounter(TokenizerAdapter adapter) {
        this.adapter = adapter == null ? new TokenEstimator() : adapter;
    }

    public TokenCount count(List<ContentPart> parts) {
        if (parts == null || parts.size() == 0) {
            return new TokenCount(0, false);
        }
        long total = 0;
        boolean exact = true;
        boolean counted = false;
        for (int index = 0; index < parts.size(); index++) {
            ContentPart part = parts.get(index);
            if (part == null) {
                continue;
            }
            counted = true;
            TokenCount partCount = countPart(part);
            total += partCount.getCount();
            if (!partCount.isExact()) {
                exact = false;
            }
        }
        if (!counted) {
            return new TokenCount(0, false);
        }
        return new TokenCount(total, exact);
    }

    private TokenCount countPart(ContentPart part) {
        if (part.isText()) {
            return adapter.count(part.getText());
        }
        long estimate = part.getEstimatedTokens();
        if (estimate <= 0) {
            estimate = defaultEstimate(part);
        }
        if (estimate <= 0) {
            estimate = 1;
        }
        return new TokenCount(estimate, false);
    }

    private long defaultEstimate(ContentPart part) {
        String type = part.getType();
        if (ContentPart.IMAGE.equals(type)) {
            return IMAGE_TOKENS;
        }
        if (ContentPart.AUDIO.equals(type)) {
            long seconds = part.getUnits();
            if (seconds <= 0) {
                return AUDIO_TOKENS_PER_SECOND;
            }
            return seconds * AUDIO_TOKENS_PER_SECOND;
        }
        if (ContentPart.FILE.equals(type)) {
            long bytes = part.getUnits();
            long kilobytes = (bytes + 1023L) / 1024L;
            if (kilobytes <= 0) {
                kilobytes = 1L;
            }
            return kilobytes * FILE_TOKENS_PER_KILOBYTE;
        }
        return 1L;
    }
}
