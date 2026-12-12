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
            "Less scrolling. The Scan tab is compact with a "
            + "sticky Scan bar above the tabs, scan options "
            + "start collapsed, and Settings sections start "
            + "collapsed behind tappable headings.\n\n"
            + "\u2022 Help lives behind one Help button on "
            + "the Scan tab and in Settings \u2014 main "
            + "screens keep only a tiny hint, no instruction "
            + "blocks. The full guide is unchanged inside "
            + "Help.\n"
            + "\u2022 Duplicates and Clean names keep their "
            + "fixed action bars (Remove / Rename) while the "
            + "list scrolls.\n\n"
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
