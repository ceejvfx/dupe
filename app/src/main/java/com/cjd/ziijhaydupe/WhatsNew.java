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
            "Dupe is easier to use. The Scan tab now leads "
            + "with plain steps and one big Scan button, "
            + "options moved below it, and the tabs are "
            + "called Scan, Duplicates, Clean names and "
            + "Settings.\n\n"
            + "\u2022 A short first-run guide explains, in "
            + "plain words, that only the same file (same "
            + "name AND same contents) counts as a "
            + "duplicate, and that similar photos are "
            + "review-only, never auto-deleted. Read it "
            + "again any time in Settings, under Help.\n"
            + "\u2022 Help in Settings covers Normal, "
            + "Shizuku and Root in plain words, when "
            + "removal is permanent, scheduled scans and "
            + "working offline.\n"
            + "\u2022 Empty screens now say what to do next: "
            + "no scan yet offers a one-tap scan, and no "
            + "duplicates found is shown as the good news "
            + "it is.\n\n"
            + "Works offline \u2014 online just makes it "
            + "better. Safety is unchanged: only the same "
            + "file is ever pre-marked, similar photos are "
            + "never marked for you, and one copy always "
            + "stays.";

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
