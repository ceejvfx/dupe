package com.cjd.ziijhaydupe;

/** Plain-language guidance (v0.14): the first-run guide, the
 *  Help text in Settings, and which empty state a tab shows.
 *  Pure logic so the choices are desktop-tested. This class
 *  only explains the safety rule; it never marks or removes
 *  anything. The rule itself lives in DupeEngine and is
 *  unchanged: only the same file (same name AND same
 *  contents) is ever pre-marked. */
public final class GuideLogic {

    // Empty-state kinds for the Duplicates / Clean names tabs.
    public static final int NO_SCAN_YET = 0;
    public static final int NOTHING_FOUND = 1;
    public static final int HAS_RESULTS = 2;

    private GuideLogic() {}

    /** Which state a results tab is in. "Nothing found" after
     *  a scan is good news, not an error. */
    public static int emptyState(boolean hasScanned, int resultCount) {
        if (!hasScanned) return NO_SCAN_YET;
        return resultCount > 0 ? HAS_RESULTS : NOTHING_FOUND;
    }

    /** The first-run guide shows once, until dismissed. A
     *  launch that came from the Quick Settings tile or a
     *  share goes straight to scanning instead; the guide
     *  then waits for the next normal launch. */
    public static boolean shouldShowGuide(boolean guideSeen,
                                          boolean directScanLaunch) {
        return !guideSeen && !directScanLaunch;
    }

    /** What's-new waits until the guide has been seen, so an
     *  update never stacks two dialogs on one launch. */
    public static boolean shouldShowWhatsNew(long lastSeenVersionCode,
                                             long currentVersionCode,
                                             boolean guideSeen) {
        return guideSeen
                && WhatsNew.shouldShow(lastSeenVersionCode,
                        currentVersionCode);
    }

    /** Short version, shown once on first run and re-openable
     *  from Settings \u2192 Help. */
    public static final String FIRST_RUN_TEXT =
            "Dupe finds extra copies of the same file so you "
            + "can free up space safely.\n\n"
            + "Start here\n"
            + "1  Tap Scan for duplicates. Nothing is removed "
            + "during a scan.\n"
            + "2  Review what Dupe found on the Duplicates tab. "
            + "One copy is always kept.\n"
            + "3  Tap Remove only when the marked copies look "
            + "right.\n\n"
            + "What counts as a duplicate?\n"
            + "Only the same file: the same name AND the same "
            + "contents. \"1. Example.mp3\" and \"Example.mp3\" "
            + "count as the same name. Two different songs that "
            + "share a name are different files and are never "
            + "marked for you. The same contents under "
            + "different names are not marked either \u2014 the "
            + "name may be what each file is for.\n\n"
            + "Similar photos are review-only. Burst shots and "
            + "resized copies may look alike, but similar is "
            + "not the same file, so Dupe never marks or "
            + "auto-deletes them.\n\n"
            + "Works offline \u2014 online just makes it "
            + "better. You can read this guide again any time "
            + "in Settings, under Help.";

    /** Full Help text (Settings \u2192 Help \u2192 Read the
     *  simple guide). */
    public static final String HELP_TEXT =
            "Dupe finds extra copies of the same file so you "
            + "can free up space safely.\n\n"
            + "Start here\n"
            + "1  On the Scan tab, tap Scan for duplicates. "
            + "That is the main button; the choices under it "
            + "are optional. Nothing is removed during a "
            + "scan.\n"
            + "2  On the Duplicates tab, review each group. "
            + "The copy marked Keep stays. Tap a file to mark "
            + "or unmark it, or tap Keep this to keep a "
            + "different copy. One copy in every group always "
            + "stays.\n"
            + "3  Tap Remove when you are ready, and check the "
            + "confirmation before you agree.\n\n"
            + "What counts as a duplicate?\n"
            + "Only the same file: the same name AND the same "
            + "contents, checked in full and checked again "
            + "right before removal. Track numbers and copy "
            + "marks do not change the name, so \"1. "
            + "Example.mp3\", \"Example(1).mp3\" and "
            + "\"Example.mp3\" are copies of one name.\n"
            + "Two different songs that share a name are "
            + "different files and are never marked for you. "
            + "The same contents under different names are "
            + "not marked either \u2014 icon packs and app "
            + "files often need every name. Settings has a "
            + "\"Show more matches\" switch if you want to "
            + "review those near-matches yourself; nothing "
            + "there is ever marked automatically.\n\n"
            + "Similar photos\n"
            + "Optional and off by default (Settings). Burst "
            + "shots and resized copies are grouped "
            + "review-only, for your review. Similar is not the same file, so "
            + "nothing there is ever pre-marked or "
            + "auto-deleted.\n\n"
            + "Removing copies\n"
            + "In Normal mode on Android 11 and newer, removed "
            + "files go to the system trash first, so you can "
            + "restore them for a while. In Shizuku or Root "
            + "mode, and on older Android versions, removal "
            + "is permanent \u2014 there is no trash and "
            + "removed files cannot be restored. Dupe says "
            + "which one applies before anything is "
            + "removed.\n\n"
            + "Which scan mode should I pick?\n"
            + "Normal \u2014 best for most phones. No extra "
            + "setup and no root. It scans music, photos, "
            + "videos and downloads, plus any folder you "
            + "pick.\n"
            + "Shizuku \u2014 scans all of shared storage "
            + "without picking folders. Needs the free "
            + "Shizuku helper app, started again after each "
            + "phone restart. No root needed.\n"
            + "Root \u2014 the same wider scan, only if your "
            + "phone is already rooted (for example Magisk).\n"
            + "Wider is not faster: checking file contents "
            + "takes the same time in every mode. If Shizuku "
            + "or Root is not available when you scan, Dupe "
            + "falls back to a Normal scan and tells you.\n\n"
            + "Scheduled scan\n"
            + "Settings can turn on a daily or weekly scan. "
            + "It only notifies you when duplicates are found "
            + "\u2014 it never deletes or renames anything. "
            + "You review everything in the app, as always.\n\n"
            + "Clean names\n"
            + "The Clean names tab removes the track number "
            + "at the start of a name: \"27. You Don't Know "
            + "Me.mp3\" becomes \"You Don't Know Me.mp3\". You "
            + "see every rename first, and a name that is "
            + "already taken is skipped, never overwritten.\n\n"
            + "Good to know\n"
            + "Share files or a folder to Dupe from another "
            + "app to scan them with your library, or add the "
            + "Quick Settings tile to start a scan in one "
            + "tap. Hidden folders are skipped unless you "
            + "turn them on in Settings. Works offline "
            + "\u2014 online just makes it better: scanning, "
            + "grouping, scheduled scans and removal all "
            + "happen on your phone, and the only internet "
            + "use is the optional once-a-day update check.";
}
