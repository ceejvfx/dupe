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
            "Works offline \u2014 online just makes it better. "
            + "Everything below works with no connection; the "
            + "internet is only for the optional update check.\n\n"
            + "\u2022 Similar photos (Settings, off by default): "
            + "burst shots and resized copies are grouped for "
            + "your review. Similar is not the same file, so "
            + "nothing there is ever marked for you.\n"
            + "\u2022 Share to Dupe: share files or a folder "
            + "from your gallery or files app and Dupe scans "
            + "them together with your library.\n"
            + "\u2022 Scheduled scans: a daily or weekly scan "
            + "that only notifies you \u2014 it never deletes "
            + "anything.\n"
            + "\u2022 Quick Settings tile: start a scan from "
            + "the pull-down panel.\n"
            + "\u2022 Accent colours, haptics and animation "
            + "controls, alongside Light / Dark / Automatic.\n"
            + "\u2022 Crash report: if the app ever crashes, "
            + "Settings can copy a report to share.\n\n"
            + "Safety is unchanged: only the same file "
            + "(same name, identical contents) is ever "
            + "pre-marked, and one copy always stays.";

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
