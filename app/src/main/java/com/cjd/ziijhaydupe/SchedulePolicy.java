package com.cjd.ziijhaydupe;

/**
 * Scheduled-scan choices. A scheduled scan only ever
 * notifies; it never marks or deletes anything, and it
 * works fully offline. Pure Java for desktop tests.
 */
public final class SchedulePolicy {

    public static final int OFF = 0;
    public static final int DAILY = 1;
    public static final int WEEKLY = 2;

    private SchedulePolicy() {}

    public static int normalize(int pref) {
        return pref == DAILY || pref == WEEKLY ? pref : OFF;
    }

    /** Period in millis, or 0 when off. */
    public static long periodMillis(int pref) {
        switch (normalize(pref)) {
            case DAILY: return 24L * 3600 * 1000;
            case WEEKLY: return 7L * 24 * 3600 * 1000;
            default: return 0L;
        }
    }

    public static String label(int pref) {
        switch (normalize(pref)) {
            case DAILY: return "Daily";
            case WEEKLY: return "Weekly";
            default: return "Off";
        }
    }
}
