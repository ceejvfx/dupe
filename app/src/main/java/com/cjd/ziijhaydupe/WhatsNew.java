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
            "Report a problem is here: Settings opens a "
            + "feedback form \u2014 describe the bug or "
            + "idea, attach a screenshot if it helps, and "
            + "send it by email or share it. The app/version "
            + "and phone lines it adds are shown first, the "
            + "draft saves offline on your phone, and nothing "
            + "is sent until you press Send in your own "
            + "app.\n\n"
            + "Help can now be scrolled and closed properly "
            + "\u2014 the guide, What's new, the Shizuku and "
            + "Root guides and every confirmation scroll "
            + "inside the card while the buttons always stay "
            + "on screen. Back or a tap outside closes the "
            + "card too.\n\n"
            + "\u2022 On the removing/renaming sheet, the "
            + "Cancel button now stays pinned and visible "
            + "while the counts scroll.\n\n"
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
