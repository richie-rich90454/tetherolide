package com.tetherolide.update;

/**
 * Short notification text for one update check result. This is only a notice:
 * it never carries a downloaded artifact and never starts a download.
 */
public final class UpdateNotice {

    private UpdateNotice() {
    }

    /** One-line title for the notification center. */
    public static String title(UpdateCheckResult result) {
        if (result == null) {
            return "Update check";
        }
        UpdateCheckResult.Status status = result.getStatus();
        if (status == UpdateCheckResult.Status.AVAILABLE) {
            return "Update available";
        }
        if (status == UpdateCheckResult.Status.UP_TO_DATE) {
            return "Up to date";
        }
        if (status == UpdateCheckResult.Status.NOT_CONFIGURED) {
            return "Update check not configured";
        }
        return "Update check unavailable";
    }

    /** Honest detail text: version and download link, the reason, or a setup hint. */
    public static String detail(UpdateCheckResult result) {
        if (result == null) {
            return "The update check returned no result.";
        }
        UpdateCheckResult.Status status = result.getStatus();
        if (status == UpdateCheckResult.Status.AVAILABLE) {
            StringBuilder detail = new StringBuilder();
            detail.append("Tetherolide ").append(result.getLatestVersion())
                .append(" is available (current ").append(result.getCurrentVersion())
                .append("). Download it manually from ").append(result.getDownloadUrl())
                .append(".");
            if (result.getNotesUrl() != null && result.getNotesUrl().length() > 0) {
                detail.append(" Release notes: ").append(result.getNotesUrl()).append(".");
            }
            if (!result.isChecksumVerified()) {
                detail.append(" The manifest checksum is not pinned, so the manifest is unverified.");
            }
            return detail.toString();
        }
        if (status == UpdateCheckResult.Status.NOT_CONFIGURED) {
            return "No update manifest URL is configured. Open Settings to add one.";
        }
        return result.getMessage();
    }
}
