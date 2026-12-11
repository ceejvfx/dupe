package com.cjd.ziijhaydupe;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Last-crash capture. If the app ever crashes, the report
 * is kept on the phone (nothing is sent anywhere) and
 * Settings offers "Copy crash report" so the user can
 * paste it into a message. Works fully offline; sharing
 * the copied text is always the user's choice.
 */
final class CrashReporter {

    private static final String PREFS = "dupe_crash";
    private static final int MAX_CHARS = 12000;

    private CrashReporter() {}

    static void install(final Context ctx) {
        final Context app = ctx.getApplicationContext();
        final Thread.UncaughtExceptionHandler previous =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(
                (thread, error) -> {
                    try {
                        save(app, thread, error);
                    } catch (Exception ignored) {
                        // Never let reporting mask the crash.
                    }
                    if (previous != null) {
                        previous.uncaughtException(thread, error);
                    }
                });
    }

    private static void save(Context ctx, Thread thread,
                             Throwable error) {
        StringWriter sw = new StringWriter();
        error.printStackTrace(new PrintWriter(sw));
        String report = "Dupe by CJVFX "
                + UpdateChecker.ownVersionName(ctx)
                + " (" + UpdateChecker.ownVersionCode(ctx)
                + ") crash report\n"
                + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss",
                        Locale.US).format(new Date())
                + "\nAndroid " + Build.VERSION.RELEASE
                + " (API " + Build.VERSION.SDK_INT + "), "
                + Build.MANUFACTURER + " " + Build.MODEL
                + "\nThread: " + thread.getName()
                + "\n\n" + sw;
        if (report.length() > MAX_CHARS) {
            report = report.substring(0, MAX_CHARS)
                    + "\n(truncated)";
        }
        // commit(), not apply(): the process is about to die.
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString("last_crash", report)
                .putLong("last_crash_at",
                        System.currentTimeMillis())
                .commit();
    }

    static String lastReport(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences(
                PREFS, Context.MODE_PRIVATE);
        String r = p.getString("last_crash", "");
        return r == null ? "" : r;
    }

    static boolean hasReport(Context ctx) {
        return !lastReport(ctx).isEmpty();
    }

    /** Copies the report; returns false when there is none. */
    static boolean copyToClipboard(Context ctx) {
        String report = lastReport(ctx);
        if (report.isEmpty()) return false;
        ClipboardManager cm = (ClipboardManager)
                ctx.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null) return false;
        cm.setPrimaryClip(ClipData.newPlainText(
                "Dupe by CJVFX crash report", report));
        return true;
    }

    static void clear(Context ctx) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().clear().apply();
    }
}
