package com.cjd.ziijhaydupe;

/**
 * The family Back rule (v0.16): the phone Back button walks
 * back inside the app first — dialog, sub-screen, search,
 * then the home tab — and only at the root does it exit,
 * and then only on a second press inside a short window,
 * so one stray press never throws the user out. Pure
 * logic: desktop-tested. Each MainActivity owns its own
 * layer order; this class owns the exit window and the
 * one hint wording every app shares.
 */
public final class BackNav {

    /** How long the first root Back press stays armed. */
    public static final long EXIT_WINDOW_MS = 2000L;

    /** Shown on the first root Back press, in every app. */
    public static final String EXIT_HINT =
            "Press Back again to exit";

    private BackNav() {}

    /**
     * True when a root Back press at {@code nowMs} is the
     * second press: the previous root press happened, was
     * not in the future (clock changes never arm an exit),
     * and is still inside the window. A previous press of
     * 0 means none is armed.
     */
    public static boolean isExitPress(long nowMs,
                                      long lastRootBackMs) {
        if (lastRootBackMs <= 0) return false;
        long gap = nowMs - lastRootBackMs;
        return gap >= 0 && gap <= EXIT_WINDOW_MS;
    }
}
