package com.tetherolide.search;

import com.tetherolide.storage.Database;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.PriorityQueue;
import java.util.UUID;

/** Ranks indexed postings into a filtered, paginated list of search hits. */
public final class SearchService {

    private static final int QUERY_TIMEOUT_SECONDS = 30;
    private static final int SNIPPET_LENGTH = 200;

    private final Database database;

    public SearchService(Database database) {
        this.database = database;
    }

    public List<SearchHit> search(SearchQuery query) {
        ArrayList<SearchHit> noHits = new ArrayList<SearchHit>();
        if (query == null || query.getLimit() <= 0) {
            return noHits;
        }
        ParsedQuery parsed = QueryParser.parse(query);
        if (parsed.isEmpty()) {
            return noHits;
        }
        int offset = Math.max(0, query.getOffset());
        int window = (int) Math.min((long) offset + query.getLimit(), Integer.MAX_VALUE);

        Connection connection = null;
        try {
            connection = this.database.connection();
            int documentCount = this.countDocuments(connection);
            if (documentCount == 0) {
                return noHits;
            }
            HashMap<UUID, DocumentAccumulator> candidates =
                    this.collectCandidates(connection, parsed);
            HashMap<String, Integer> documentFrequency = this.documentFrequencies(candidates);
            ArrayList<String> weightedTerms = parsed.allTerms();
            ArrayList<SearchHit> ranked = new ArrayList<SearchHit>();
            for (DocumentAccumulator candidate : candidates.values()) {
                if (!this.matches(candidate, parsed, query)) {
                    continue;
                }
                double score = candidate.score(weightedTerms, documentFrequency, documentCount);
                if (parsed.hasPhrase()) {
                    score += this.phraseBonus(parsed.getPhraseTerms(), documentFrequency,
                            documentCount);
                }
                String snippet = SnippetGenerator.create(candidate.getText(), weightedTerms,
                        SNIPPET_LENGTH);
                ranked.add(new SearchHit(candidate.getDocumentId(), candidate.getConversationId(),
                        candidate.getRole(), snippet, score, candidate.getCreatedAt()));
            }
            return this.topPage(ranked, offset, query.getLimit(), window);
        } catch (SQLException error) {
            throw new IllegalStateException("Could not execute indexed search", error);
        } finally {
            this.closeQuietly(connection);
        }
    }

    private int countDocuments(Connection connection) throws SQLException {
        PreparedStatement statement = prepare(connection,
                "SELECT COUNT(*) FROM search_documents");
        try {
            ResultSet result = statement.executeQuery();
            if (result.next()) {
                return result.getInt(1);
            }
        } finally {
            statement.close();
        }
        return 0;
    }

    private HashMap<UUID, DocumentAccumulator> collectCandidates(Connection connection,
            ParsedQuery parsed) throws SQLException {
        HashMap<UUID, DocumentAccumulator> candidates = new HashMap<UUID, DocumentAccumulator>();
        ArrayList<String> terms = parsed.allTerms();
        StringBuilder placeholders = new StringBuilder();
        for (int index = 0; index < terms.size(); index++) {
            if (index > 0) {
                placeholders.append(", ");
            }
            placeholders.append('?');
        }
        // Postings are the driving table, so message text is never scanned in full.
        String sql = "SELECT t.term AS term, p.document_id AS document_id, "
                + "p.position AS position, d.conversation_id AS conversation_id, "
                + "d.created_at AS created_at, m.role AS role, m.text AS message_text "
                + "FROM search_postings p "
                + "JOIN search_terms t ON t.id = p.term_id "
                + "JOIN search_documents d ON d.id = p.document_id "
                + "JOIN messages m ON m.id = d.message_id "
                + "WHERE t.term IN (" + placeholders.toString() + ")";
        PreparedStatement statement = prepare(connection, sql);
        try {
            for (int index = 0; index < terms.size(); index++) {
                statement.setString(index + 1, terms.get(index));
            }
            ResultSet result = statement.executeQuery();
            while (result.next()) {
                UUID documentId = SearchIds.fromBytes(result.getBytes("document_id"));
                if (documentId == null) {
                    continue;
                }
                DocumentAccumulator accumulator = candidates.get(documentId);
                if (accumulator == null) {
                    accumulator = new DocumentAccumulator(documentId);
                    accumulator.setMetadata(
                            SearchIds.fromBytes(result.getBytes("conversation_id")),
                            result.getString("role"),
                            result.getLong("created_at"),
                            result.getString("message_text"));
                    candidates.put(documentId, accumulator);
                }
                accumulator.add(result.getString("term"), result.getInt("position"));
            }
        } finally {
            statement.close();
        }
        return candidates;
    }

    private HashMap<String, Integer> documentFrequencies(
            HashMap<UUID, DocumentAccumulator> candidates) {
        HashMap<String, Integer> frequencies = new HashMap<String, Integer>();
        for (DocumentAccumulator candidate : candidates.values()) {
            ArrayList<String> terms = candidate.matchedTerms();
            for (int index = 0; index < terms.size(); index++) {
                String term = terms.get(index);
                Integer count = frequencies.get(term);
                if (count == null) {
                    frequencies.put(term, Integer.valueOf(1));
                } else {
                    frequencies.put(term, Integer.valueOf(count.intValue() + 1));
                }
            }
        }
        return frequencies;
    }

    private double phraseBonus(ArrayList<String> phraseTerms,
            HashMap<String, Integer> documentFrequency, int documentCount) {
        double total = 0.0;
        for (int index = 0; index < phraseTerms.size(); index++) {
            Integer hits = documentFrequency.get(phraseTerms.get(index));
            int frequency = hits == null ? 0 : hits.intValue();
            total += DocumentAccumulator.inverseDocumentFrequency(frequency, documentCount);
        }
        return total;
    }

    private boolean matches(DocumentAccumulator candidate, ParsedQuery parsed, SearchQuery query) {
        if (parsed.hasPhrase() && !candidate.matchesPhrase(parsed.getPhraseTerms())) {
            return false;
        }
        ArrayList<String> terms = parsed.getTerms();
        if (terms.size() > 0) {
            boolean matched;
            if (parsed.isAllTermsRequired()) {
                matched = candidate.containsAll(terms);
            } else {
                matched = candidate.containsAny(terms)
                        || (parsed.hasPhrase() && candidate.matchesPhrase(parsed.getPhraseTerms()));
            }
            if (!matched) {
                return false;
            }
        }
        UUID conversationId = query.getConversationId();
        if (conversationId != null && !conversationId.equals(candidate.getConversationId())) {
            return false;
        }
        String role = query.getRole();
        if (role != null && role.length() > 0 && !role.equals(candidate.getRole())) {
            return false;
        }
        if (candidate.getCreatedAt() < query.getFromTime()
                || candidate.getCreatedAt() > query.getToTime()) {
            return false;
        }
        return true;
    }

    private ArrayList<SearchHit> topPage(ArrayList<SearchHit> ranked, int offset, int limit,
            int window) {
        ArrayList<SearchHit> page = new ArrayList<SearchHit>();
        // The named comparator keeps the worst hits at the heap root.
        PriorityQueue<SearchHit> heap = new PriorityQueue<SearchHit>(new HitRankComparator());
        for (SearchHit hit : ranked) {
            heap.add(hit);
            if (heap.size() > window) {
                heap.remove();
            }
        }
        ArrayList<SearchHit> ascending = new ArrayList<SearchHit>();
        while (!heap.isEmpty()) {
            ascending.add(heap.remove());
        }
        int total = ascending.size();
        for (int index = total - 1; index >= 0; index--) {
            int rank = total - 1 - index;
            if (rank >= offset && page.size() < limit) {
                page.add(ascending.get(index));
            }
        }
        return page;
    }

    private static PreparedStatement prepare(Connection connection, String sql) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(sql);
        statement.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
        return statement;
    }

    private void closeQuietly(Connection connection) {
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException ignored) {
                // A failed close must not hide the original search error.
            }
        }
    }
}
