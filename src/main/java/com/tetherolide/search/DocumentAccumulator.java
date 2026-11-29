package com.tetherolide.search;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.UUID;

/** Collects postings for one candidate document and computes its score. */
final class DocumentAccumulator {

    private final UUID documentId;
    private final HashMap<String, Integer> termFrequency;
    private final HashMap<String, ArrayList<Integer>> positions;
    private UUID conversationId;
    private String role;
    private long createdAt;
    private String text;

    DocumentAccumulator(UUID id) {
        this.documentId = id;
        this.termFrequency = new HashMap<String, Integer>();
        this.positions = new HashMap<String, ArrayList<Integer>>();
        this.conversationId = null;
        this.role = "";
        this.createdAt = 0L;
        this.text = "";
    }

    UUID getDocumentId() {
        return this.documentId;
    }

    UUID getConversationId() {
        return this.conversationId;
    }

    String getRole() {
        return this.role;
    }

    long getCreatedAt() {
        return this.createdAt;
    }

    String getText() {
        return this.text;
    }

    void setMetadata(UUID conversationIdValue, String roleValue, long createdAtValue, String textValue) {
        this.conversationId = conversationIdValue;
        this.role = roleValue;
        this.createdAt = createdAtValue;
        this.text = textValue;
    }

    void add(String term, int position) {
        Integer frequency = this.termFrequency.get(term);
        if (frequency == null) {
            this.termFrequency.put(term, Integer.valueOf(1));
        } else {
            this.termFrequency.put(term, Integer.valueOf(frequency.intValue() + 1));
        }
        ArrayList<Integer> termPositions = this.positions.get(term);
        if (termPositions == null) {
            termPositions = new ArrayList<Integer>();
            this.positions.put(term, termPositions);
        }
        termPositions.add(Integer.valueOf(position));
    }

    ArrayList<String> matchedTerms() {
        return new ArrayList<String>(this.termFrequency.keySet());
    }

    boolean containsAll(ArrayList<String> terms) {
        for (int index = 0; index < terms.size(); index++) {
            if (!this.termFrequency.containsKey(terms.get(index))) {
                return false;
            }
        }
        return true;
    }

    boolean containsAny(ArrayList<String> terms) {
        for (int index = 0; index < terms.size(); index++) {
            if (this.termFrequency.containsKey(terms.get(index))) {
                return true;
            }
        }
        return false;
    }

    boolean matchesPhrase(ArrayList<String> phraseTerms) {
        if (phraseTerms.size() == 0) {
            return true;
        }
        ArrayList<Integer> firstPositions = this.positions.get(phraseTerms.get(0));
        if (firstPositions == null) {
            return false;
        }
        for (int candidate = 0; candidate < firstPositions.size(); candidate++) {
            int start = firstPositions.get(candidate).intValue();
            if (this.followsAtOffsets(phraseTerms, start)) {
                return true;
            }
        }
        return false;
    }

    double score(ArrayList<String> weightedTerms, HashMap<String, Integer> documentFrequency,
            int documentCount) {
        double total = 0.0;
        for (int index = 0; index < weightedTerms.size(); index++) {
            String term = weightedTerms.get(index);
            Integer frequency = this.termFrequency.get(term);
            if (frequency != null) {
                Integer documentHits = documentFrequency.get(term);
                int hits = documentHits == null ? 0 : documentHits.intValue();
                total += frequency.doubleValue() * inverseDocumentFrequency(hits, documentCount);
            }
        }
        return total;
    }

    static double inverseDocumentFrequency(int documentHits, int documentCount) {
        // Smoothed IDF keeps a term present in every document from scoring zero.
        return Math.log(1.0 + ((double) documentCount / (1.0 + documentHits)));
    }

    private boolean followsAtOffsets(ArrayList<String> phraseTerms, int start) {
        for (int offset = 1; offset < phraseTerms.size(); offset++) {
            ArrayList<Integer> nextPositions = this.positions.get(phraseTerms.get(offset));
            if (nextPositions == null
                    || !nextPositions.contains(Integer.valueOf(start + offset))) {
                return false;
            }
        }
        return true;
    }
}
