package com.cjd.ziijhaydupe;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.provider.DocumentsContract;
import android.provider.MediaStore;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Foreground service that owns removal and rename work.
 *
 * Deleting or renaming thousands of copies used to run
 * silently in the activity — Carl pressed Remove and saw no
 * loading at all. Now every batch reports progress to
 * RemovalState (the activity's progress sheet) and to a
 * persistent notification, so the job stays visible and keeps
 * going while other apps are used. The only steps left to the
 * activity are the system consent dialogs (trash/delete/write
 * requests), which Android only allows an activity to launch;
 * between stages this service stays in the foreground showing
 * "Waiting for approval…" until the activity sends the next
 * stage or ACTION_FINISH with the final summary.
 */
public class RemovalService extends Service {

    public static final String ACTION_REMOVE =
            "com.cjd.ziijhaydupe.ACTION_REMOVE";
    public static final String ACTION_RENAME =
            "com.cjd.ziijhaydupe.ACTION_RENAME";
    public static final String ACTION_WAITING =
            "com.cjd.ziijhaydupe.ACTION_REMOVAL_WAITING";
    public static final String ACTION_CANCEL =
            "com.cjd.ziijhaydupe.ACTION_CANCEL_REMOVAL";
    public static final String ACTION_FINISH =
            "com.cjd.ziijhaydupe.ACTION_FINISH_REMOVAL";
    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_TEXT = "text";

    private static final String CHANNEL_PROGRESS = "removal";
    private static final String CHANNEL_RESULT = "result";
    private static final int NOTIF_PROGRESS = 2003;
    private static final int NOTIF_RESULT = 2004;
    /** UI/notification updates happen per batch, never per file. */
    private static final int BATCH = 25;
    private static final int PATH_CHUNK = 200;

    private volatile boolean working;
    private long lastNotifAt;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannels();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_NOT_STICKY;
        String action = intent.getAction();
        RemovalState state = RemovalState.get();
        if (ACTION_CANCEL.equals(action)) {
            if (state.stage == RemovalState.Stage.REMOVING
                    || state.stage == RemovalState.Stage.RENAMING) {
                state.cancelRequested = true;
                state.phase = "Stopping\u2026";
                publishProgress(true);
            }
            return START_NOT_STICKY;
        }
        if (ACTION_FINISH.equals(action)) {
            finishJob(intent.getStringExtra(EXTRA_TITLE),
                    intent.getStringExtra(EXTRA_TEXT));
            return START_NOT_STICKY;
        }
        if (ACTION_WAITING.equals(action)) {
            // Consent dialog is up; stay foreground and say so.
            startForegroundCompat(buildProgressNotification());
            publishProgress(true);
            return START_NOT_STICKY;
        }
        if (working) return START_NOT_STICKY;
        if (ACTION_REMOVE.equals(action)
                || ACTION_RENAME.equals(action)) {
            working = true;
            startForegroundCompat(buildProgressNotification());
            publishProgress(true);
            final boolean rename = ACTION_RENAME.equals(action);
            Thread t = new Thread(() -> {
                try {
                    if (rename) runRenames();
                    else runRemoval();
                } catch (Exception ignored) {
                    // Counts in RemovalState stay honest; the
                    // activity reports whatever actually happened.
                } finally {
                    working = false;
                    RemovalState.Stage finished = rename
                            ? RemovalState.Stage.RENAMING
                            : RemovalState.Stage.REMOVING;
                    state.phase = "Finishing\u2026";
                    state.indeterminate = true;
                    publishProgress(true);
                    state.notifyStageDone(finished);
                }
            });
            t.setName(rename ? "ziijhaydupe-rename"
                    : "ziijhaydupe-remove");
            t.start();
        }
        return START_NOT_STICKY;
    }

    // ------------------------------------------------------------ removal

    private void runRemoval() {
        RemovalState state = RemovalState.get();
        // Re-check every marked file (and the copy that stays)
        // right before deleting anything. Scan results can be
        // old: a marked file may have been replaced with new
        // content, or the staying copy deleted elsewhere.
        // Anything that no longer matches the scan is left
        // alone and counted as not removed.
        state.phase = "Checking copies again\u2026";
        publishProgress(true);
        java.util.Set<String> verified = verifyMarked(state);
        List<DupeEngine.FileItem> pathItems = new ArrayList<>();
        List<DupeEngine.FileItem> safItems = new ArrayList<>();
        List<DupeEngine.FileItem> mediaItems = new ArrayList<>();
        int base = 0;
        for (DupeEngine.FileItem f : state.marked) {
            if (!verified.contains(f.uriString)) {
                if (state.cancelRequested) state.cancelledCount++;
                else state.failedCount++;
                base++;
                continue;
            }
            if (f.fromPath) pathItems.add(f);
            else if (f.fromSaf) safItems.add(f);
            else mediaItems.add(f);
        }
        state.done = base;
        state.phase = "Removing\u2026";
        publishProgress(true);
        // Android 11+ media goes through one system trash/delete
        // consent, launched by the activity after this stage.
        boolean mediaNeedsConsent = Build.VERSION.SDK_INT >= 30
                && !mediaItems.isEmpty();
        if (mediaNeedsConsent) {
            for (DupeEngine.FileItem f : mediaItems) {
                state.verifiedMedia.add(f.uriString);
            }
        }

        // Shizuku/Root paths, in chunks so freed space and the
        // count keep moving and Cancel lands between chunks.
        Map<String, DupeEngine.FileItem> byPath = new HashMap<>();
        List<String> paths = new ArrayList<>();
        for (DupeEngine.FileItem f : pathItems) {
            byPath.put(f.uriString, f);
            paths.add(f.uriString);
        }
        for (int i = 0; i < paths.size(); i += PATH_CHUNK) {
            List<String> chunk = paths.subList(i,
                    Math.min(paths.size(), i + PATH_CHUNK));
            if (state.cancelRequested) {
                state.cancelledCount += paths.size() - i;
                state.done = base + (paths.size() - i);
                publishProgress(true);
                base += paths.size() - i;
                break;
            }
            final int chunkBase = base;
            Map<String, Boolean> res = PrivShell.deletePaths(
                    this, state.mode, chunk, progress(chunkBase));
            List<String> removedPaths = new ArrayList<>();
            for (String path : chunk) {
                DupeEngine.FileItem f = byPath.get(path);
                if (Boolean.TRUE.equals(res.get(path))) {
                    markRemoved(state, f);
                    removedPaths.add(path);
                } else if (res.containsKey(path)) {
                    state.failedCount++;
                } else {
                    // Never attempted (cancelled mid-chunk).
                    state.cancelledCount++;
                }
            }
            scanPaths(removedPaths);
            base += chunk.size();
            state.done = base;
            publishProgress(true);
        }

        // SAF picked-folder files.
        base = removeLoop(state, safItems, base, f -> {
            try {
                return DocumentsContract.deleteDocument(
                        getContentResolver(), Uri.parse(f.uriString));
            } catch (Exception e) {
                return false;
            }
        });

        // Android 8\u201310 media: direct delete, batched.
        if (!mediaNeedsConsent) {
            removeLoop(state, mediaItems, base, f -> {
                try {
                    return getContentResolver().delete(
                            Uri.parse(f.uriString), null, null) > 0;
                } catch (Exception e) {
                    return false;
                }
            });
        }
        // Deferred media stays uncounted until the consent
        // result; done/total already include it in total.
    }

    /**
     * Uris of marked files that still match the scan: same
     * size, same content hash when one was recorded, and the
     * staying copy still present with matching size/hash.
     */
    private java.util.Set<String> verifyMarked(RemovalState state) {
        java.util.Set<String> ok = new java.util.HashSet<>();
        // Unique files to check: marked + their survivors.
        Map<String, DupeEngine.FileItem> toCheck = new HashMap<>();
        for (DupeEngine.FileItem f : state.marked) {
            toCheck.put(f.uriString, f);
            DupeEngine.FileItem s = state.survivors.get(f.uriString);
            if (s != null) toCheck.put(s.uriString, s);
        }
        Map<String, Boolean> fileOk = new HashMap<>();
        List<DupeEngine.FileItem> pathFiles = new ArrayList<>();
        List<DupeEngine.FileItem> uriFiles = new ArrayList<>();
        for (DupeEngine.FileItem f : toCheck.values()) {
            if (f.fromPath) pathFiles.add(f);
            else uriFiles.add(f);
        }
        if (!pathFiles.isEmpty()) {
            List<String> paths = new ArrayList<>();
            List<DupeEngine.FileItem> copies = new ArrayList<>();
            for (DupeEngine.FileItem f : pathFiles) {
                paths.add(f.uriString);
                DupeEngine.FileItem copy = new DupeEngine.FileItem(
                        f.name, f.uriString, f.folder, f.size,
                        f.modified, f.fromSaf, true, f.identity);
                copies.add(copy);
            }
            Map<String, Long> sizes =
                    PrivShell.fileSizes(this, state.mode, paths);
            PrivShell.hashPaths(this, state.mode, copies, null);
            for (int i = 0; i < pathFiles.size(); i++) {
                DupeEngine.FileItem f = pathFiles.get(i);
                Long sz = sizes.get(f.uriString);
                boolean good = sz != null && sz == f.size
                        && (f.quickHash == null
                                || f.quickHash.equals(
                                        copies.get(i).quickHash));
                fileOk.put(f.uriString, good);
            }
        }
        int checked = 0;
        for (DupeEngine.FileItem f : uriFiles) {
            if (state.cancelRequested) break;
            boolean good;
            if (f.quickHash != null) {
                good = f.quickHash.equals(Scanner.quickHash(
                        getContentResolver(), f));
            } else {
                long sz = Scanner.currentSize(getContentResolver(), f);
                good = sz >= 0 ? sz == f.size
                        : Scanner.exists(getContentResolver(), f);
            }
            fileOk.put(f.uriString, good);
            if (++checked % BATCH == 0) publishProgress(false);
        }
        for (DupeEngine.FileItem f : state.marked) {
            DupeEngine.FileItem s = state.survivors.get(f.uriString);
            if (Boolean.TRUE.equals(fileOk.get(f.uriString))
                    && s != null
                    && Boolean.TRUE.equals(fileOk.get(s.uriString))) {
                ok.add(f.uriString);
            }
        }
        return ok;
    }

    private interface Deleter {
        boolean delete(DupeEngine.FileItem f);
    }

    /** Returns the new progress base after this list. */
    private int removeLoop(RemovalState state,
                           List<DupeEngine.FileItem> items, int base,
                           Deleter deleter) {
        for (int i = 0; i < items.size(); i++) {
            if (state.cancelRequested) {
                state.cancelledCount += items.size() - i;
                state.done = base + items.size();
                publishProgress(true);
                return base + items.size();
            }
            DupeEngine.FileItem f = items.get(i);
            if (deleter.delete(f)) markRemoved(state, f);
            else state.failedCount++;
            state.done = base + i + 1;
            if ((i + 1) % BATCH == 0 || i + 1 == items.size()) {
                publishProgress(false);
            }
        }
        return base + items.size();
    }

    private void markRemoved(RemovalState state,
                             DupeEngine.FileItem f) {
        if (state.removedUris.add(f.uriString)) {
            state.removedCount++;
            state.freedBytes += f.size;
        }
    }

    // ------------------------------------------------------------ renames

    private void runRenames() {
        RemovalState state = RemovalState.get();
        List<DupeEngine.FileItem> items = state.renameItems;
        Map<String, String> targets = state.renameTargets;

        // Shizuku/Root renames through the shell, chunked.
        List<String> pairs = new ArrayList<>();
        Map<String, String> pathTargets = new HashMap<>();
        Map<String, String> pathDests = new HashMap<>();
        int pathCount = 0;
        for (DupeEngine.FileItem f : items) {
            if (!f.fromPath) continue;
            pathCount++;
            String cleaned = targetName(targets, f);
            if (cleaned == null) continue;
            int slash = f.uriString.lastIndexOf('/');
            String dst = f.uriString.substring(0, slash + 1) + cleaned;
            pairs.add(f.uriString);
            pairs.add(dst);
            pathTargets.put(f.uriString, cleaned);
            pathDests.put(f.uriString, dst);
        }
        int base = 0;
        int pairChunk = PATH_CHUNK * 2;
        for (int i = 0; i < pairs.size(); i += pairChunk) {
            List<String> chunk = pairs.subList(i,
                    Math.min(pairs.size(), i + pairChunk));
            if (state.cancelRequested) {
                state.renameFailedCount += (pairs.size() - i) / 2;
                break;
            }
            final int chunkBase = base;
            Map<String, Boolean> res = PrivShell.renamePaths(
                    this, state.mode, chunk, progress(chunkBase));
            List<String> changed = new ArrayList<>();
            for (int j = 0; j + 1 < chunk.size(); j += 2) {
                String src = chunk.get(j);
                if (Boolean.TRUE.equals(res.get(src))) {
                    state.renamedCount++;
                    state.newNames.put(src, pathTargets.get(src));
                    state.newUris.put(src, pathDests.get(src));
                    changed.add(src);
                    changed.add(pathDests.get(src));
                } else {
                    state.renameFailedCount++;
                }
            }
            scanPaths(changed);
            base += chunk.size() / 2;
            state.done = base;
            publishProgress(true);
        }
        // Path items with no clean target count as failed.
        int planned = pairs.size() / 2;
        if (pathCount > planned) {
            state.renameFailedCount += pathCount - planned;
            base += pathCount - planned;
            state.done = base;
            publishProgress(true);
        }

        // SAF + media renames, batched.
        List<DupeEngine.FileItem> rest = new ArrayList<>();
        for (DupeEngine.FileItem f : items) {
            if (!f.fromPath) rest.add(f);
        }
        for (int i = 0; i < rest.size(); i++) {
            if (state.cancelRequested) {
                state.renameFailedCount += rest.size() - i;
                state.done = base + rest.size();
                publishProgress(true);
                return;
            }
            DupeEngine.FileItem f = rest.get(i);
            String cleaned = targetName(targets, f);
            boolean ok = false;
            if (cleaned != null) {
                try {
                    if (f.fromSaf) {
                        Uri result = DocumentsContract.renameDocument(
                                getContentResolver(),
                                Uri.parse(f.uriString), cleaned);
                        if (result != null) {
                            ok = true;
                            state.newUris.put(f.uriString,
                                    result.toString());
                        }
                    } else {
                        ContentValues values = new ContentValues();
                        values.put(MediaStore.MediaColumns.DISPLAY_NAME,
                                cleaned);
                        ok = getContentResolver().update(
                                Uri.parse(f.uriString), values,
                                null, null) > 0;
                    }
                } catch (Exception ignored) {
                }
            }
            if (ok) {
                state.renamedCount++;
                state.newNames.put(f.uriString, cleaned);
            } else {
                state.renameFailedCount++;
            }
            state.done = base + i + 1;
            if ((i + 1) % BATCH == 0 || i + 1 == rest.size()) {
                publishProgress(false);
            }
        }
    }

    private String targetName(Map<String, String> targets,
                              DupeEngine.FileItem f) {
        return targets != null ? targets.get(f.uriString)
                : NameNormalizer.cleanedName(f.name);
    }

    /** Progress callback mapping chunk counts onto the job total. */
    private Scanner.Progress progress(final int base) {
        final RemovalState state = RemovalState.get();
        return new Scanner.Progress() {
            @Override
            public void onProgress(String stage, int processed) {
                state.done = base + processed;
                publishProgress(false);
            }

            @Override
            public boolean isCancelled() {
                return state.cancelRequested;
            }
        };
    }

    /** Tell the system media index paths changed (best effort). */
    private void scanPaths(List<String> paths) {
        if (paths.isEmpty()) return;
        try {
            android.media.MediaScannerConnection.scanFile(this,
                    paths.toArray(new String[0]), null, null);
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------ notifications

    private void finishJob(String title, String text) {
        RemovalState state = RemovalState.get();
        state.running = false;
        state.stage = RemovalState.Stage.DONE;
        state.indeterminate = false;
        if (title != null && text != null) {
            Notification n = new Notification.Builder(
                    this, CHANNEL_RESULT)
                    .setSmallIcon(R.drawable.ic_tab_groups)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle()
                            .bigText(text))
                    .setContentIntent(openAppIntent())
                    .setAutoCancel(true)
                    .build();
            NotificationManager nm =
                    getSystemService(NotificationManager.class);
            if (nm != null) nm.notify(NOTIF_RESULT, n);
        }
        stopForeground(true);
        stopSelf();
    }

    private void publishProgress(boolean force) {
        RemovalState state = RemovalState.get();
        state.notifyProgress();
        long now = System.currentTimeMillis();
        if (!force && now - lastNotifAt < 400
                && state.done < state.total) {
            return;
        }
        lastNotifAt = now;
        NotificationManager nm =
                getSystemService(NotificationManager.class);
        if (nm != null && state.running) {
            nm.notify(NOTIF_PROGRESS, buildProgressNotification());
        }
    }

    private String progressText() {
        RemovalState state = RemovalState.get();
        StringBuilder sb = new StringBuilder(state.phase);
        if (state.total > 0) {
            sb.append(' ').append(state.done)
                    .append(" of ").append(state.total)
                    .append(state.total == 1 ? " file" : " files");
        }
        if (state.stage == RemovalState.Stage.REMOVING
                || state.renameFromRemoval) {
            sb.append(" \u00B7 ").append(
                    ScanState.fmtSize(state.freedBytes))
                    .append(" freed");
        }
        return sb.toString();
    }

    private Notification buildProgressNotification() {
        RemovalState state = RemovalState.get();
        Intent cancel = new Intent(this, RemovalService.class);
        cancel.setAction(ACTION_CANCEL);
        PendingIntent cancelPi = PendingIntent.getService(this, 2,
                cancel, PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
        String title = state.stage == RemovalState.Stage.RENAMING
                || state.stage
                == RemovalState.Stage.WAITING_RENAME_CONSENT
                ? "Dupe by CJVFX is renaming"
                : "Dupe by CJVFX is removing copies";
        Notification.Builder b = new Notification.Builder(
                this, CHANNEL_PROGRESS)
                .setSmallIcon(R.drawable.ic_tab_groups)
                .setContentTitle(title)
                .setContentText(progressText())
                .setContentIntent(openAppIntent())
                .setOngoing(true)
                .setOnlyAlertOnce(true);
        boolean cancellable =
                state.stage == RemovalState.Stage.REMOVING
                        || state.stage == RemovalState.Stage.RENAMING;
        if (cancellable && !state.cancelRequested) {
            b.addAction(new Notification.Action.Builder(
                    null, "Cancel", cancelPi).build());
        }
        if (state.indeterminate || state.total <= 0) {
            b.setProgress(0, 0, true);
        } else {
            b.setProgress(state.total,
                    Math.min(state.done, state.total), false);
        }
        return b.build();
    }

    private void createChannels() {
        NotificationManager nm =
                getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel progress = new NotificationChannel(
                CHANNEL_PROGRESS, "Removing copies",
                NotificationManager.IMPORTANCE_LOW);
        progress.setDescription(
                "Shows removal progress while Dupe by CJVFX works.");
        nm.createNotificationChannel(progress);
        NotificationChannel result = new NotificationChannel(
                CHANNEL_RESULT, "Scan results",
                NotificationManager.IMPORTANCE_DEFAULT);
        result.setDescription("Tells you when a scan is done.");
        nm.createNotificationChannel(result);
    }

    private PendingIntent openAppIntent() {
        Intent i = new Intent(this, MainActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(this, 0, i,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
    }

    private void startForegroundCompat(Notification n) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_PROGRESS, n,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(NOTIF_PROGRESS, n);
            }
        } catch (Exception ignored) {
            // Foreground promotion refused: keep working rather
            // than crash mid-removal.
        }
    }
}
