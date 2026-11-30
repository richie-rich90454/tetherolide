package com.tetherolide.context;

/** One retrieved history item carrying its relevance score and source role. */
public final class RetrievedItem {

    private final String text;
    private final double score;
    private final String role;
    private final String sourceId;

    public RetrievedItem(String textValue, double scoreValue) {
        this(textValue, scoreValue, "user", "");
    }

    public RetrievedItem(String textValue, double scoreValue, String roleValue,
                         String sourceIdValue) {
        this.text = textValue == null ? "" : textValue;
        this.score = scoreValue;
        this.role = roleValue == null || roleValue.length() == 0 ? "user" : roleValue;
        this.sourceId = sourceIdValue == null ? "" : sourceIdValue;
    }

    public String getText() {
        return this.text;
    }

    public double getScore() {
        return this.score;
    }

    public String getRole() {
        return this.role;
    }

    public String getSourceId() {
        return this.sourceId;
    }
}
