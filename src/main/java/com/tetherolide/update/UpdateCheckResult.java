package com.tetherolide.update;

/**
 * Outcome of one update manifest check. A result is only a notice: it never
 * carries a downloaded artifact and nothing here installs anything.
 */
public final class UpdateCheckResult {

    /** Clear states for the UI; no state implies a download or install happened. */
    public enum Status {
        NOT_CONFIGURED,
        UP_TO_DATE,
        AVAILABLE,
        UNAVAILABLE
    }

    private final Status status;
    private final String currentVersion;
    private final String latestVersion;
    private final String downloadUrl;
    private final String notesUrl;
    private final String message;
    private final boolean checksumVerified;

    private UpdateCheckResult(Status statusValue, String currentVersionValue,
            String latestVersionValue, String downloadUrlValue, String notesUrlValue,
            String messageValue, boolean checksumVerifiedValue) {
        this.status = statusValue;
        this.currentVersion = currentVersionValue;
        this.latestVersion = latestVersionValue;
        this.downloadUrl = downloadUrlValue;
        this.notesUrl = notesUrlValue;
        this.message = messageValue;
        this.checksumVerified = checksumVerifiedValue;
    }

    public static UpdateCheckResult notConfigured(String currentVersion) {
        return new UpdateCheckResult(Status.NOT_CONFIGURED, currentVersion, "", "", "",
            "No update manifest URL is configured.", false);
    }

    public static UpdateCheckResult unavailable(String currentVersion, String message) {
        return new UpdateCheckResult(Status.UNAVAILABLE, currentVersion, "", "", "",
            message, false);
    }

    public static UpdateCheckResult upToDate(String currentVersion, String latestVersion,
            boolean checksumVerified) {
        String message = "Tetherolide " + currentVersion + " is up to date."
            + verificationNote(checksumVerified);
        return new UpdateCheckResult(Status.UP_TO_DATE, currentVersion, latestVersion,
            "", "", message, checksumVerified);
    }

    public static UpdateCheckResult available(String currentVersion, String latestVersion,
            String downloadUrl, String notesUrl, boolean checksumVerified) {
        StringBuilder message = new StringBuilder();
        message.append("Tetherolide ").append(latestVersion).append(" is available (current ")
            .append(currentVersion).append("). Download it manually from ")
            .append(downloadUrl).append(".");
        if (notesUrl.length() > 0) {
            message.append(" Release notes: ").append(notesUrl).append(".");
        }
        message.append(verificationNote(checksumVerified));
        return new UpdateCheckResult(Status.AVAILABLE, currentVersion, latestVersion,
            downloadUrl, notesUrl, message.toString(), checksumVerified);
    }

    private static String verificationNote(boolean checksumVerified) {
        if (checksumVerified) {
            return " The manifest checksum matched the pinned value.";
        }
        return " No manifest checksum is pinned, so the manifest contents are unverified.";
    }

    public Status getStatus() {
        return status;
    }

    public String getCurrentVersion() {
        return currentVersion;
    }

    public String getLatestVersion() {
        return latestVersion;
    }

    public String getDownloadUrl() {
        return downloadUrl;
    }

    public String getNotesUrl() {
        return notesUrl;
    }

    public String getMessage() {
        return message;
    }

    public boolean isChecksumVerified() {
        return checksumVerified;
    }
}
