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

    /** Longest query text accepted; longer input is truncated instead of scanned whole. */
    public static final int MAX_QUERY_TEXT_LENGTH = 400;

    private static final int QUERY_TIMEOUT_SECONDS = 30;
    private static final int SNIPPET_LENGTH = 200;
    private static final int DEFAULT_MAX_CANDIDATES = 5000;
    private static final long DOCUMENT_COUNT_TTL_MILLIS = 5000L;

    private final Database database;
    private final int maxCandidates;
    private volatile int cachedDocumentCount;
    private volatile long cachedDocumentCountAt;

    public SearchService(Database database) {
        this(database, DEFAULT_MAX_CANDIDATES);
    }

    SearchService(Database database, int maxCandidates) {
        this.database = database;
        this.maxCandidates = maxCandidates > 0 ? maxCandidates : DEFAULT_MAX_CANDIDATES;
        this.cachedDocumentCount = 0;
        this.cachedDocumentCountAt = 0L;
    }

    public List<SearchHit> search(SearchQuery query) {
        ArrayList<SearchHit> noHits = new ArrayList<SearchHit>();
        if (!isQueryValid(query)) {
            return noHits;
        }
        if (!boundedQueryText(query.getText()).equals(query.getText())) {
            query = boundedCopy(query);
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
                ranked.add(new SearchHit(candidate.getDocumentId(), candidate.getConversationId(),
                        candidate.getRole(), "", score, candidate.getCreatedAt()));
            }
            ArrayList<SearchHit> page = this.topPage(ranked, offset, query.getLimit(), window);
            // Message text is a CLOB, so it is read only for the hits the caller actually keeps.
            this.fillSnippets(connection, page, weightedTerms);
            return page;
        } catch (SQLException error) {
            throw new IllegalStateException("Could not execute indexed search", error);
        } finally {
            this.closeQuietly(connection);
        }
    }

    /** Indexed document count for diagnostics, or -1 when the index is unreadable. */
    public int indexedDocumentCount() {
        Connection connection = null;
        try {
            connection = this.database.connection();
            return this.countDocuments(connection);
        } catch (Exception error) {
            return -1;
        } finally {
            this.closeQuietly(connection);
        }
    }

    /** Health marker for diagnostics; one bounded, cached count. */
    public String indexStatus() {
        return this.indexedDocumentCount() < 0 ? "unavailable" : "ready";
    }

    /** Trims and caps query text so an accidental paste cannot become a huge scan. */
    public static String boundedQueryText(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        if (trimmed.length() > MAX_QUERY_TEXT_LENGTH) {
            return trimmed.substring(0, MAX_QUERY_TEXT_LENGTH);
        }
        return trimmed;
    }

    /** A query is usable only when it has bounded text and a positive page size. */
    public static boolean isQueryValid(SearchQuery query) {
        return query != null && query.getLimit() > 0
                && boundedQueryText(query.getText()).length() > 0;
    }

    private static SearchQuery boundedCopy(SearchQuery source) {
        SearchQuery copy = new SearchQuery();
        copy.setText(boundedQueryText(source.getText()));
        copy.setConversationId(source.getConversationId());
        copy.setRole(source.getRole());
        copy.setFromTime(source.getFromTime());
        copy.setToTime(source.getToTime());
        copy.setAllTermsRequired(source.isAllTermsRequired());
        copy.setLimit(source.getLimit());
        copy.setOffset(source.getOffset());
        return copy;
    }

    private int countDocuments(Connection connection) throws SQLException {
        long now = System.currentTimeMillis();
        int cached = this.cachedDocumentCount;
        long cachedAt = this.cachedDocumentCountAt;
        // A short TTL keeps repeated UI queries off the full-table COUNT; zero is never cached
        // so a search issued before the first write still sees new documents.
        if (cached > 0 && cachedAt != 0L && now - cachedAt < DOCUMENT_COUNT_TTL_MILLIS) {
            return cached;
        }
        int count = 0;
        PreparedStatement statement = prepare(connection,
                "SELECT COUNT(*) FROM search_documents");
        try {
            ResultSet result = statement.executeQuery();
            if (result.next()) {
                count = result.getInt(1);
            }
        } finally {
            statement.close();
        }
        this.cachedDocumentCount = count;
        this.cachedDocumentCountAt = now;
        return count;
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
        // Postings drive the query and the CLOB text is left out; one accumulator per document
        // aggregates every term position before any text is fetched.
        String sql = "SELECT t.term AS term, p.document_id AS document_id, "
                + "p.position AS position, d.conversation_id AS conversation_id, "
                + "d.created_at AS created_at, m.role AS role "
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
                    // shortcut: the cap keeps memory bounded but can drop a candidate on huge
                    // result sets; raise it or rank in SQL when recall matters more than memory.
                    if (candidates.size() >= this.maxCandidates) {
                        continue;
                    }
                    accumulator = new DocumentAccumulator(documentId);
                    accumulator.setMetadata(
                            SearchIds.fromBytes(result.getBytes("conversation_id")),
                            result.getString("role"),
                            result.getLong("created_at"),
                            "");
                    candidates.put(documentId, accumulator);
                }
                accumulator.add(result.getString("term"), result.getInt("position"));
            }
        } finally {
            statement.close();
        }
        return candidates;
    }

    private void fillSnippets(Connection connection, ArrayList<SearchHit> hits,
            ArrayList<String> weightedTerms) throws SQLException {
        if (hits.size() == 0) {
            return;
        }
        PreparedStatement statement = prepare(connection, "SELECT text FROM messages WHERE id = ?");
        try {
            for (int index = 0; index < hits.size(); index++) {
                SearchHit hit = hits.get(index);
                statement.setBytes(1, SearchIds.toBytes(hit.getMessageId()));
                ResultSet result = statement.executeQuery();
                String text = "";
                if (result.next()) {
                    text = result.getString(1);
                }
                result.close();
                hit.setSnippet(SnippetGenerator.create(text, weightedTerms, SNIPPET_LENGTH));
            }
        } finally {
            statement.close();
        }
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
