package com.cjd.ziijhaydupe;

/**
 * Pure wording for the in-app "Report a problem" form:
 * the email subject and body are assembled here so the
 * exact text the user reviews in their email/share app
 * is desktop-testable. Nothing here sends anything.
 */
public final class ReportLogic {

    /** Where reports are addressed. The user still reviews
     *  and presses Send in their own email app. */
    public static final String SUPPORT_EMAIL =
            "carljustinedagohoy@gmail.com";

    public static final String[] TYPES = {
            "Bug report", "Suggestion", "Question", "Other"};

    private ReportLogic() {}

    public static String typeName(int index) {
        if (index < 0 || index >= TYPES.length) return TYPES[0];
        return TYPES[index];
    }

    /** A report needs at least a description before it can
     *  be sent or shared. Drafts may stay half-written. */
    public static boolean readyToSend(String description) {
        return description != null
                && !description.trim().isEmpty();
    }

    private static String clean(String s) {
        return s == null ? "" : s.trim();
    }

    /** "[App v1.2] Bug report: short summary" — the summary
     *  falls back to the first line of the description. */
    public static String subject(String appName, String version,
                                 int typeIndex, String summary,
                                 String description) {
        String head = clean(summary);
        if (head.isEmpty()) {
            String d = clean(description);
            int nl = d.indexOf('\n');
            head = nl >= 0 ? d.substring(0, nl).trim() : d;
        }
        if (head.length() > 70) {
            head = head.substring(0, 67).trim() + "...";
        }
        StringBuilder sb = new StringBuilder();
        sb.append('[').append(clean(appName));
        if (!clean(version).isEmpty()) {
            sb.append(" v").append(clean(version));
        }
        sb.append("] ").append(typeName(typeIndex));
        if (!head.isEmpty()) sb.append(": ").append(head);
        return sb.toString();
    }

    /**
     * The full report text. Optional parts (steps, contact,
     * screenshot note) appear only when the user provided
     * them. deviceInfo is the short, shown-on-screen block
     * (app/version/Android/phone model) — never identifiers
     * like IMEI, serial, phone number or location.
     */
    public static String body(String appName, int typeIndex,
                              String summary, String description,
                              String steps, String contact,
                              boolean hasScreenshot,
                              String deviceInfo) {
        StringBuilder sb = new StringBuilder();
        sb.append(typeName(typeIndex)).append(" for ")
                .append(clean(appName)).append("\n");
        if (!clean(summary).isEmpty()) {
            sb.append("\nSummary\n").append(clean(summary))
                    .append("\n");
        }
        sb.append("\nWhat happened\n")
                .append(clean(description)).append("\n");
        if (!clean(steps).isEmpty()) {
            sb.append("\nSteps to reproduce\n")
                    .append(clean(steps)).append("\n");
        }
        if (hasScreenshot) {
            sb.append("\nScreenshot: attached by the user.\n");
        }
        if (!clean(contact).isEmpty()) {
            sb.append("\nReply to (given by the user): ")
                    .append(clean(contact)).append("\n");
        }
        if (!clean(deviceInfo).isEmpty()) {
            sb.append("\n--- App and device (added by the app, "
                    + "shown before sending) ---\n")
                    .append(clean(deviceInfo)).append("\n");
        }
        return sb.toString();
    }
}
