package com.cjd.ziijhaydupe;

import java.util.Locale;

/** Small helpers for showing numbers the way people expect them. */
public final class Friendly {

    private Friendly() {
    }

    /** 1234567 -> "1.2 MB", 4600000000 -> "4.3 GB" */
    public static String formatBytes(long bytes) {
        if (bytes < 0) bytes = 0;
        final String[] units = {"B", "KB", "MB", "GB", "TB"};
        double value = bytes;
        int unit = 0;
        while (value >= 1024 && unit < units.length - 1) {
            value /= 1024;
            unit++;
        }
        if (unit == 0) {
            return bytes + " B";
        }
        String num = String.format(Locale.US, "%.1f", value);
        if (num.endsWith(".0")) num = num.substring(0, num.length() - 2);
        return num + " " + units[unit];
    }

    /** A memory figure from a PSS reading in KB: "512 KB",
     *  "182 MB" (whole MB), or "1.5 GB" (GB with one decimal). */
    public static String formatMemory(long pssKb) {
        if (pssKb < 0) pssKb = 0;
        if (pssKb < 1024) return pssKb + " KB";
        if (pssKb < 1024 * 1024) {
            return Math.round(pssKb / 1024.0) + " MB";
        }
        return String.format(Locale.US, "%.1f GB", pssKb / (1024.0 * 1024.0));
    }

    /** 7380000 ms -> "2h 3m", 2280000 -> "38m", 45000 -> "1m". */
    public static String formatDuration(long ms) {
        if (ms < 0) ms = 0;
        long minutes = ms / 60000;
        if (minutes < 1) return "under 1m";
        long hours = minutes / 60;
        long rest = minutes % 60;
        if (hours <= 0) return minutes + "m";
        if (rest <= 0) return hours + "h";
        return hours + "h " + rest + "m";
    }

    /** An epoch time as a clock: "3:40 PM". */
    public static String formatClock(long epochMs) {
        java.text.SimpleDateFormat f =
                new java.text.SimpleDateFormat("h:mm a", Locale.US);
        return f.format(new java.util.Date(epochMs));
    }

    /** An epoch time for lists: "Today \u00B7 3:40 PM",
     *  "Yesterday \u00B7 9:05 AM", or "Dec 4 \u00B7 3:40 PM". */
    public static String formatWhen(long epochMs) {
        java.util.Calendar then = java.util.Calendar.getInstance();
        then.setTimeInMillis(epochMs);
        java.util.Calendar now = java.util.Calendar.getInstance();
        String day;
        if (sameDay(then, now)) {
            day = "Today";
        } else {
            now.add(java.util.Calendar.DAY_OF_YEAR, -1);
            if (sameDay(then, now)) {
                day = "Yesterday";
            } else {
                day = new java.text.SimpleDateFormat("MMM d", Locale.US)
                        .format(new java.util.Date(epochMs));
            }
        }
        return day + " \u00B7 " + formatClock(epochMs);
    }

    private static boolean sameDay(java.util.Calendar a, java.util.Calendar b) {
        return a.get(java.util.Calendar.YEAR) == b.get(java.util.Calendar.YEAR)
                && a.get(java.util.Calendar.DAY_OF_YEAR)
                == b.get(java.util.Calendar.DAY_OF_YEAR);
    }

    /** Display name for a picked file path/uri tail. */
    public static String shortName(String name) {
        if (name == null) return "file";
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0 && slash < name.length() - 1) {
            return name.substring(slash + 1);
        }
        return name;
    }
}
