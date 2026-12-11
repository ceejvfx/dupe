package com.cjd.ziijhaydupe;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;

/**
 * Arms/disarms the periodic scheduled scan with
 * JobScheduler (persisted across restarts; the system
 * picks a battery-friendly moment near the period). The
 * job only scans and notifies — it never deletes, and it
 * needs no connection.
 */
final class ScheduleManager {

    static final int JOB_ID = 4201;

    private ScheduleManager() {}

    static int currentPref(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences(
                "dupe", Context.MODE_PRIVATE);
        return SchedulePolicy.normalize(
                p.getInt("scheduleScan", SchedulePolicy.OFF));
    }

    /** Re-arm from the saved preference (app start). */
    static void restore(Context ctx) {
        try {
            apply(ctx, currentPref(ctx));
        } catch (Exception ignored) {
            // Scheduling must never break app start.
        }
    }

    static void apply(Context ctx, int pref) {
        JobScheduler js = (JobScheduler) ctx.getSystemService(
                Context.JOB_SCHEDULER_SERVICE);
        if (js == null) return;
        int mode = SchedulePolicy.normalize(pref);
        if (mode == SchedulePolicy.OFF) {
            js.cancel(JOB_ID);
            return;
        }
        long period = SchedulePolicy.periodMillis(mode);
        JobInfo job = new JobInfo.Builder(JOB_ID,
                new ComponentName(ctx, ScheduledScanJob.class))
                .setPeriodic(period, Math.min(period / 4,
                        6L * 3600 * 1000))
                .setPersisted(true)
                .setRequiresBatteryNotLow(true)
                .build();
        js.schedule(job);
    }
}
