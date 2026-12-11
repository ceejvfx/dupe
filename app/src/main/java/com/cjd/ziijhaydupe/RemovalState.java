package com.cjd.ziijhaydupe;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Shared removal/rename job state between RemovalService (which
 * owns the work and the notification) and MainActivity (which
 * shows the progress sheet and drives the system consent
 * dialogs, the one part only an activity can do).
 *
 * The job lives here, not in intent extras: thousands of marked
 * files would blow the Binder transaction limit, and the state
 * must survive the activity being recreated or the user
 * switching apps mid-removal.
 */
public final class RemovalState {

    public enum Stage {
        IDLE,
        /** Service is deleting path/SAF/direct-media files. */
        REMOVING,
        /** Waiting for the system trash/delete consent. */
        WAITING_MEDIA_CONSENT,
        /** Waiting for the system write consent (renames). */
        WAITING_RENAME_CONSENT,
        /** Service is applying renames. */
        RENAMING,
        DONE
    }

    public interface Listener {
        /** Called from the service thread. */
        void onRemovalProgress();
        /** Called from the service thread when a stage ends. */
        void onRemovalStageDone(Stage stage);
    }

    private static final RemovalState INSTANCE = new RemovalState();

    public static RemovalState get() {
        return INSTANCE;
    }

    private RemovalState() {}

    // ---- live progress (read by sheet + notification) ----
    public volatile boolean running;
    public volatile boolean cancelRequested;
    public volatile Stage stage = Stage.IDLE;
    /** Human phase label, e.g. "Removing…". */
    public volatile String phase = "";
    public volatile int done;
    public volatile int total;
    /** Bytes actually freed so far (removed files only). */
    public volatile long freedBytes;
    public volatile long totalBytes;
    /** True while the system consent dialog is the bottleneck. */
    public volatile boolean indeterminate;
    /** A stage finished while no activity was listening. */
    public volatile boolean stageDoneUnconsumed;

    // ---- job data (set by the activity, used by the service) ----
    public List<DupeEngine.FileItem> marked = new ArrayList<>();
    /** Marked uri -> the unmarked copy that stays. Removal
     *  re-checks both files right before deleting: if the
     *  marked file changed since the scan, or the staying
     *  copy is gone, that marked file is not removed. */
    public Map<String, DupeEngine.FileItem> survivors = new HashMap<>();
    /** Media uris that passed the pre-removal re-check and
     *  may go into the system trash/delete consent. */
    public final Set<String> verifiedMedia = new HashSet<>();
    public PrivShell.Mode mode = PrivShell.Mode.NORMAL;
    /** uriString of every file confirmed removed. */
    public final Set<String> removedUris = new HashSet<>();
    public int removedCount;
    public int failedCount;
    /** Files never attempted because the user cancelled. */
    public int cancelledCount;
    public boolean trashed;

    // ---- rename stage data ----
    public List<DupeEngine.FileItem> renameItems = new ArrayList<>();
    /** uri -> exact target name; null entry = Clean numbering. */
    public Map<String, String> renameTargets;
    public int renameSkipped;
    public boolean renameFromRemoval;
    public String removalMsg;
    public int renamedCount;
    public int renameFailedCount;
    public final Map<String, String> newNames = new HashMap<>();
    public final Map<String, String> newUris = new HashMap<>();

    private Listener listener;

    public synchronized void setListener(Listener l) {
        listener = l;
    }

    public boolean hasListener() {
        synchronized (this) {
            return listener != null;
        }
    }

    public void notifyProgress() {
        Listener l;
        synchronized (this) {
            l = listener;
        }
        if (l != null) l.onRemovalProgress();
    }

    public void notifyStageDone(Stage finished) {
        Listener l;
        synchronized (this) {
            l = listener;
        }
        if (l == null) {
            stageDoneUnconsumed = true;
        } else {
            l.onRemovalStageDone(finished);
        }
    }

    /** Reset everything for a fresh removal job. */
    public void beginRemoval(List<DupeEngine.FileItem> items,
                             PrivShell.Mode jobMode,
                             Map<String, DupeEngine.FileItem> survivorMap) {
        marked = items;
        mode = jobMode;
        survivors = survivorMap == null
                ? new HashMap<>() : survivorMap;
        verifiedMedia.clear();
        removedUris.clear();
        removedCount = 0;
        failedCount = 0;
        cancelledCount = 0;
        trashed = false;
        renameItems = new ArrayList<>();
        renameTargets = null;
        renameSkipped = 0;
        renameFromRemoval = false;
        removalMsg = null;
        renamedCount = 0;
        renameFailedCount = 0;
        newNames.clear();
        newUris.clear();
        cancelRequested = false;
        stageDoneUnconsumed = false;
        done = 0;
        total = items.size();
        freedBytes = 0;
        totalBytes = 0;
        for (DupeEngine.FileItem f : items) totalBytes += f.size;
        phase = "Removing\u2026";
        indeterminate = false;
        stage = Stage.REMOVING;
        running = true;
    }

    /** Reset for a rename-only job (Clean names tab). */
    public void beginRenames(List<DupeEngine.FileItem> items,
                             Map<String, String> targets,
                             int skipped, boolean fromRemoval,
                             String msg) {
        renameItems = items;
        renameTargets = targets;
        renameSkipped = skipped;
        renameFromRemoval = fromRemoval;
        removalMsg = msg;
        renamedCount = 0;
        renameFailedCount = 0;
        newNames.clear();
        newUris.clear();
        if (!fromRemoval) {
            // Standalone rename job: its own progress totals.
            marked = new ArrayList<>();
            removedUris.clear();
            removedCount = 0;
            failedCount = 0;
            cancelledCount = 0;
            trashed = false;
            totalBytes = 0;
            freedBytes = 0;
            cancelRequested = false;
            running = true;
        }
        // A cancel pressed during the removal "Finishing" beat
        // must not poison the rename stage that follows.
        cancelRequested = false;
        done = 0;
        total = items.size();
        phase = fromRemoval
                ? "Renaming kept copies\u2026" : "Renaming\u2026";
        indeterminate = false;
        stage = Stage.RENAMING;
        stageDoneUnconsumed = false;
    }
}
