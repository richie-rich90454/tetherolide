package com.tetherolide.search;

import java.util.Comparator;

/** Orders hits worst first so a PriorityQueue can retain only the best page. */
public final class HitRankComparator implements Comparator<SearchHit> {

    @Override
    public int compare(SearchHit first, SearchHit second) {
        int byScore = Double.compare(first.getScore(), second.getScore());
        if (byScore != 0) {
            return byScore;
        }
        int byTime = Long.compare(first.getCreatedAt(), second.getCreatedAt());
        if (byTime != 0) {
            return byTime;
        }
        return first.getMessageId().toString().compareTo(second.getMessageId().toString());
    }
}
