package com.cjd.ziijhaydupe;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.HapticFeedbackConstants;
import android.view.View;

/**
 * Gentle tactile feedback on the moments that matter (tab
 * change, marking a file, scan done, removal done). Uses
 * the view haptic API, so it follows the phone's own
 * touch-feedback setting and needs no permission. The
 * in-app toggle lives in Settings (on by default).
 */
final class Haptics {

    private Haptics() {}

    static boolean enabled(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences(
                "dupe", Context.MODE_PRIVATE);
        return p.getBoolean("haptics", true);
    }

    /** Light tick: tabs, chips, switches. */
    static void tick(View v) {
        if (v != null && enabled(v.getContext())) {
            v.performHapticFeedback(
                    HapticFeedbackConstants.CLOCK_TICK);
        }
    }

    /** Firmer tap: marking a file, starting a scan. */
    static void tap(View v) {
        if (v != null && enabled(v.getContext())) {
            v.performHapticFeedback(
                    HapticFeedbackConstants.CONTEXT_CLICK);
        }
    }

    /** Success buzz: scan finished, removal finished. */
    static void success(View v) {
        if (v == null || !enabled(v.getContext())) return;
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            v.performHapticFeedback(
                    HapticFeedbackConstants.CONFIRM);
        } else {
            v.performHapticFeedback(
                    HapticFeedbackConstants.LONG_PRESS);
        }
    }

    /** Warning buzz: an action was refused (one copy stays). */
    static void reject(View v) {
        if (v == null || !enabled(v.getContext())) return;
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            v.performHapticFeedback(
                    HapticFeedbackConstants.REJECT);
        } else {
            v.performHapticFeedback(
                    HapticFeedbackConstants.LONG_PRESS);
        }
    }
}
