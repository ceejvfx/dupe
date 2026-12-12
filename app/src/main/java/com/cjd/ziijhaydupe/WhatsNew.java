package com.cjd.ziijhaydupe;

/**
 * "What's new" after an update, plus the offline-first
 * promise in one place so every screen says it the same
 * honest way. Pure Java for desktop tests.
 */
public final class WhatsNew {

    private WhatsNew() {}

    /** Shown on the Scan tab and in Settings. */
    public static final String OFFLINE_LINE =
            "Works offline \u2014 online just makes it better";

    public static final String OFFLINE_DETAIL =
            "Scanning, grouping, similar-photo review, scheduled "
            + "scans and removing copies all happen on your "
            + "phone, with or without a connection. The only "
            + "thing the internet is ever used for is the "
            + "optional once-a-day update check, so you hear "
            + "about a newer Dupe by CJVFX. Offline, that check "
            + "simply skips \u2014 nothing nags, nothing blocks, "
            + "and no file ever leaves your phone.";

    public static final String TITLE = "What's new in Dupe by CJVFX";

    public static final String BODY =
            "The Back button now walks back inside the app: "
            + "Duplicates, Clean names and Settings return "
            + "to Scan, a folder filter clears first, and a "
            + "running scan asks before stopping. Only at "
            + "the Scan tab does Back exit, on a second "
            + "press.\n\n"
            + "\u2022 Back on the removing/renaming sheet "
            + "just puts the sheet away \u2014 the job keeps "
            + "going, progress in the notification.\n"
            + "\u2022 Marked copies are never cleared by "
            + "Back.\n\n"
            + "Works offline \u2014 online just makes it "
            + "better. Safety is unchanged: only the same "
            + "file (same name AND same contents) is ever "
            + "pre-marked, similar photos are never marked "
            + "for you, and one copy always stays.";

    /**
     * Show once after an update. A fresh install (nothing
     * seen before) is not greeted with a changelog, and the
     * same version never shows twice.
     */
    public static boolean shouldShow(long lastSeenVersionCode,
                                     long currentVersionCode) {
        return lastSeenVersionCode > 0
                && lastSeenVersionCode < currentVersionCode;
    }
}
