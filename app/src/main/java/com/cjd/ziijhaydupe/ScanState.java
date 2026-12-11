package com.cjd.ziijhaydupe;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Shared scan state between ScanService (which owns the work)
 * and MainActivity (which only displays it). The scan keeps
 * running in the service while the user is in other apps; the
 * activity syncs from here whenever it comes back.
 */
public final class ScanState {

    public interface Listener {
        /** Called from the service thread. */
        void onScanProgress(String text);
        /** Called from the service thread. */
        void onScanFinished(boolean cancelled);
    }

    private static final ScanState INSTANCE = new ScanState();

    public static ScanState get() {
        return INSTANCE;
    }

    private ScanState() {}

    public volatile boolean scanning;
    public volatile boolean cancelRequested;
    public volatile String progressText = "";
    public volatile List<DupeEngine.FileItem> scanned = new ArrayList<>();
    public volatile List<DupeEngine.Group> groups = new ArrayList<>();
    public volatile boolean hasScanned;
    /** True when a scan finished and the UI has not shown it yet. */
    public volatile boolean finishUnconsumed;
    /**
     * Honest note about the last scan's mode, e.g. a Shizuku or
     * Root scan that fell back to Normal. Empty when nothing
     * needs explaining.
     */
    public volatile String modeNote = "";
    /**
     * Mode that actually produced the current results (a
     * failed Root/Shizuku walk that fell back records NORMAL).
     * Removal/rename of path-based files must use this, not
     * whatever mode is selected in Settings afterwards.
     */
    public volatile PrivShell.Mode scanMode = PrivShell.Mode.NORMAL;
    /** True when the last scan hashed different-name files too
     *  ("Show more matches" was on), so same-content review
     *  groups can be built without a rescan. */
    public volatile boolean hashedDifferentNames;

    private Listener listener;

    public synchronized void setListener(Listener l) {
        listener = l;
    }

    public void notifyProgress(String text) {
        progressText = text;
        Listener l;
        synchronized (this) {
            l = listener;
        }
        if (l != null) l.onScanProgress(text);
    }

    public void notifyFinished(boolean cancelled) {
        Listener l;
        synchronized (this) {
            l = listener;
        }
        if (l != null) l.onScanFinished(cancelled);
    }

    public static String fmtSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double v = bytes;
        String[] units = {"KB", "MB", "GB", "TB"};
        int u = -1;
        while (v >= 1024 && u < units.length - 1) {
            v /= 1024;
            u++;
        }
        return String.format(Locale.ROOT, "%.1f %s", v, units[u]);
    }
}
