package com.cjd.ziijhaydupe;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Foreground service that owns the scan.
 *
 * Scanning, grouping and hashing all happen here on background
 * threads, so the scan keeps going while the user uses other
 * apps or the screen is off. A persistent notification shows
 * progress with a Cancel action; a second notification reports
 * the result. Results land in ScanState for the UI to display.
 */
public class ScanService extends Service {

    public static final String ACTION_CANCEL =
            "com.cjd.ziijhaydupe.ACTION_CANCEL_SCAN";
    public static final String EXTRA_MUSIC = "music";
    public static final String EXTRA_PHOTOS = "photos";
    public static final String EXTRA_VIDEOS = "videos";
    public static final String EXTRA_DOWNLOADS = "downloads";
    public static final String EXTRA_WHOLE = "whole";
    public static final String EXTRA_SHOW_SAME_NAME = "showSameName";
    public static final String EXTRA_KEEPER_RULE = "keeperRule";
    public static final String EXTRA_SAF_TREES = "safTrees";
    public static final String EXTRA_SCAN_MODE = "scanMode";
    public static final String EXTRA_INCLUDE_APP_DATA = "includeAppData";
    public static final String EXTRA_INCLUDE_HIDDEN = "includeHidden";
    /** URIs shared to Dupe from another app (files/folder). */
    public static final String EXTRA_SHARED_URIS = "sharedUris";
    /** Similar-photo review groups (never pre-marked). */
    public static final String EXTRA_SIMILAR_PHOTOS =
            "similarPhotos";

    private static final String CHANNEL_SCAN = "scan";
    private static final String CHANNEL_RESULT = "result";
    private static final int NOTIF_SCAN = 2001;
    private static final int NOTIF_RESULT = 2002;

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
        if (intent != null && ACTION_CANCEL.equals(intent.getAction())) {
            ScanState.get().cancelRequested = true;
            return START_NOT_STICKY;
        }
        if (intent == null || working) {
            return START_NOT_STICKY;
        }
        working = true;
        ScanState state = ScanState.get();
        state.scanning = true;
        state.cancelRequested = false;
        state.finishUnconsumed = false;

        // Show the notification right away so the scan is never
        // invisible, even if the user leaves the app at once.
        startForegroundCompat(buildProgressNotification(
                "Scanning\u2026", 0, 0, true));

        final Intent job = intent;
        Thread t = new Thread(() -> {
            boolean cancelled = false;
            try {
                cancelled = runScan(job);
            } catch (Exception e) {
                // A failed scan still ends cleanly below, and
                // says so instead of reporting the previous
                // results as a fresh "Scan done".
                state.modeNote = "This scan failed"
                        + (e.getMessage() == null ? ""
                                : " (" + e.getMessage() + ")")
                        + "; previous results were kept.";
            } finally {
                state.scanning = false;
                state.finishUnconsumed = true;
                working = false;
                postResultNotification(cancelled);
                state.notifyFinished(cancelled);
                stopForeground(true);
                stopSelf();
            }
        });
        t.setName("ziijhaydupe-scan");
        t.start();
        return START_NOT_STICKY;
    }

    /** Returns true when the user cancelled. */
    private boolean runScan(Intent intent) {
        ScanState state = ScanState.get();
        Scanner.Options opt = new Scanner.Options();
        opt.music = intent.getBooleanExtra(EXTRA_MUSIC, true);
        opt.photos = intent.getBooleanExtra(EXTRA_PHOTOS, true);
        opt.videos = intent.getBooleanExtra(EXTRA_VIDEOS, true);
        opt.downloads = intent.getBooleanExtra(EXTRA_DOWNLOADS, true);
        opt.wholeStorage = intent.getBooleanExtra(EXTRA_WHOLE, false);
        boolean showSameName =
                intent.getBooleanExtra(EXTRA_SHOW_SAME_NAME, false);
        DupeEngine.KeeperRule keeperRule = DupeEngine.KeeperRule
                .fromPref(intent.getIntExtra(EXTRA_KEEPER_RULE, 0));
        List<Uri> trees = new ArrayList<>();
        String[] saved = intent.getStringArrayExtra(EXTRA_SAF_TREES);
        if (saved != null) {
            for (String s : saved) {
                if (s != null && !s.isEmpty()) trees.add(Uri.parse(s));
            }
        }

        Scanner.Progress progress = new Scanner.Progress() {
            @Override
            public void onProgress(String stage, int found) {
                String text = "Scanning " + stage + "\u2026 "
                        + found + " files";
                state.notifyProgress(text);
                updateProgressNotification(text, 0, 0, true);
            }

            @Override
            public boolean isCancelled() {
                return state.cancelRequested;
            }
        };

        PrivShell.Mode mode = PrivShell.Mode.fromPref(
                intent.getIntExtra(EXTRA_SCAN_MODE, 0));
        boolean includeAppData = intent.getBooleanExtra(
                EXTRA_INCLUDE_APP_DATA, false);
        boolean includeHidden = intent.getBooleanExtra(
                EXTRA_INCLUDE_HIDDEN, false);
        opt.includeHidden = includeHidden;
        state.modeNote = "";
        // Previous good results are sacred: an empty or failed
        // scan must never wipe them (that is exactly the bug
        // where a broken Root walk replaced 2,906 groups with
        // "0 files checked").
        final boolean hadPrevious = state.hasScanned
                && !state.scanned.isEmpty();
        List<DupeEngine.FileItem> items = null;
        PrivShell.Mode usedMode = PrivShell.Mode.NORMAL;
        if (mode != PrivShell.Mode.NORMAL) {
            // Optional Shizuku/Root walk of all shared storage.
            // If it cannot run — or finds nothing, which means
            // it broke — fall back to Normal and say so plainly.
            try {
                items = PrivShell.scanSharedStorage(
                        this, mode, includeAppData,
                        includeHidden, progress);
                usedMode = mode;
                state.modeNote = (mode == PrivShell.Mode.ROOT
                        ? "Root" : "Shizuku")
                        + " scan: all of shared storage"
                        + (includeAppData
                        ? ", including app data folders." : ".");
            } catch (Exception e) {
                items = null;
                state.modeNote = (mode == PrivShell.Mode.ROOT
                        ? "Root" : "Shizuku")
                        + " scan failed (" + e.getMessage()
                        + "), scanned normally instead.";
                state.notifyProgress(state.modeNote);
                updateProgressNotification(
                        "Normal scan instead\u2026", 0, 0, true);
            }
            savePrivDiagnostic();
        }
        if (items == null) {
            items = Scanner.scan(this, opt, trees, progress);
        }
        // Files/folders shared to Dupe join the same scan
        // and the same exact same-name + same-content rule.
        String[] sharedSaved =
                intent.getStringArrayExtra(EXTRA_SHARED_URIS);
        if (sharedSaved != null && sharedSaved.length > 0) {
            List<Uri> shared = new ArrayList<>();
            for (String s : sharedSaved) {
                if (s != null && !s.isEmpty()) {
                    shared.add(Uri.parse(s));
                }
            }
            List<DupeEngine.FileItem> sharedItems =
                    Scanner.scanShared(this, shared,
                            includeHidden, progress);
            items.addAll(sharedItems);
            state.modeNote = (state.modeNote.isEmpty() ? ""
                    : state.modeNote + " ")
                    + "Included " + sharedItems.size()
                    + " shared file"
                    + (sharedItems.size() == 1 ? "" : "s")
                    + " in this scan.";
        }
        if (items.isEmpty() && hadPrevious) {
            // Keep the last successful results on screen.
            state.modeNote = (state.modeNote.isEmpty() ? ""
                    : state.modeNote + " ")
                    + "This scan found 0 files, so your previous"
                    + " results were kept.";
            state.notifyProgress(state.modeNote);
            return state.cancelRequested;
        }

        // One physical file counts once, however many
        // collections/folders it was seen through; marks start
        // fresh from the keeper suggestions.
        items = DupeEngine.dedupeItems(items);

        // Only identical content counts as a duplicate, so
        // hash first: every file whose size another file
        // shares (unique sizes can never be exact copies and
        // are never read), in parallel.
        hashAll(DupeEngine.hashCandidates(items, showSameName),
                state, usedMode);

        state.notifyProgress("Grouping copies\u2026");
        updateProgressNotification("Grouping copies\u2026", 0, 0, true);
        List<DupeEngine.Group> found =
                DupeEngine.group(items, showSameName, keeperRule);

        // Similar photos: review-only groups appended after
        // the exact groups. Nothing there is pre-marked —
        // similar is not the same file.
        if (intent.getBooleanExtra(EXTRA_SIMILAR_PHOTOS,
                false) && !state.cancelRequested) {
            List<DupeEngine.Group> similar =
                    SimilarPhotos.findSimilar(this, items,
                            found, new SimilarPhotos.Progress() {
                                @Override
                                public void onProgress(
                                        String text) {
                                    state.notifyProgress(text);
                                    updateProgressNotification(
                                            text, 0, 0, true);
                                }

                                @Override
                                public boolean isCancelled() {
                                    return state.cancelRequested;
                                }
                            });
            found.addAll(similar);
        }

        state.scanned = items;
        state.groups = found;
        state.hasScanned = true;
        state.scanMode = usedMode;
        state.hashedDifferentNames = showSameName;
        return state.cancelRequested;
    }

    /** Persist the privileged-mode diagnostic for Settings. */
    private void savePrivDiagnostic() {
        String d = PrivShell.lastDiagnostic();
        if (d == null || d.isEmpty()) return;
        String stamp = new java.text.SimpleDateFormat(
                "MMM d, h:mm a", java.util.Locale.ROOT)
                .format(new java.util.Date());
        getSharedPreferences("dupe", MODE_PRIVATE).edit()
                .putString("privDiag", stamp + " — " + d)
                .apply();
    }

    private void hashAll(List<DupeEngine.FileItem> toHash,
                         ScanState state, PrivShell.Mode mode) {
        final int total = toHash.size();
        if (total == 0) return;
        // Path-based files (Shizuku/Root scan) are hashed through
        // the shell in batches; the app itself may not be able
        // to open them. Content checks cost the same either way.
        List<DupeEngine.FileItem> pathItems = new ArrayList<>();
        List<DupeEngine.FileItem> uriItems = new ArrayList<>();
        for (DupeEngine.FileItem f : toHash) {
            if (f.fromPath) pathItems.add(f);
            else uriItems.add(f);
        }
        if (!pathItems.isEmpty() && mode != PrivShell.Mode.NORMAL) {
            final int pathTotal = pathItems.size();
            PrivShell.hashPaths(this, mode, pathItems,
                    new Scanner.Progress() {
                        @Override
                        public void onProgress(String stage, int done) {
                            String text = "Checking copies\u2026 "
                                    + done + " of " + pathTotal;
                            state.notifyProgress(text);
                            updateProgressNotification(
                                    text, pathTotal, done, false);
                        }

                        @Override
                        public boolean isCancelled() {
                            return state.cancelRequested;
                        }
                    });
        }
        final List<DupeEngine.FileItem> uriHash = uriItems;
        if (uriHash.isEmpty()) return;
        final int uriTotal = uriHash.size();
        AtomicInteger done = new AtomicInteger();
        AtomicInteger next = new AtomicInteger();
        int threads = Math.min(4,
                Math.max(1, Runtime.getRuntime().availableProcessors()));
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        for (int i = 0; i < threads; i++) {
            pool.execute(() -> {
                int idx;
                while ((idx = next.getAndIncrement()) < uriTotal) {
                    if (state.cancelRequested) return;
                    DupeEngine.FileItem f = uriHash.get(idx);
                    f.quickHash = Scanner.quickHash(
                            getContentResolver(), f);
                    int d = done.incrementAndGet();
                    if (d % 25 == 0 || d == uriTotal) {
                        String text = "Checking copies\u2026 "
                                + d + " of " + uriTotal;
                        state.notifyProgress(text);
                        updateProgressNotification(
                                text, uriTotal, d, false);
                    }
                }
            });
        }
        pool.shutdown();
        try {
            pool.awaitTermination(2, TimeUnit.HOURS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ------------------------------------------------------ notifications

    private void createChannels() {
        NotificationManager nm =
                getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel scan = new NotificationChannel(
                CHANNEL_SCAN, "Scanning",
                NotificationManager.IMPORTANCE_LOW);
        scan.setDescription(
                "Shows scan progress while Dupe by CJVFX works.");
        nm.createNotificationChannel(scan);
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

    private Notification buildProgressNotification(
            String text, int max, int progress, boolean indeterminate) {
        Intent cancel = new Intent(this, ScanService.class);
        cancel.setAction(ACTION_CANCEL);
        PendingIntent cancelPi = PendingIntent.getService(this, 1,
                cancel, PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(
                this, CHANNEL_SCAN)
                .setSmallIcon(R.drawable.ic_tab_scan)
                .setContentTitle("Dupe by CJVFX is scanning")
                .setContentText(text)
                .setContentIntent(openAppIntent())
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(
                        null, "Cancel", cancelPi).build());
        if (indeterminate) {
            b.setProgress(0, 0, true);
        } else if (max > 0) {
            b.setProgress(max, progress, false);
        }
        return b.build();
    }

    private void updateProgressNotification(
            String text, int max, int progress, boolean indeterminate) {
        long now = System.currentTimeMillis();
        if (now - lastNotifAt < 400
                && !(max > 0 && progress >= max)) {
            return;
        }
        lastNotifAt = now;
        NotificationManager nm =
                getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.notify(NOTIF_SCAN, buildProgressNotification(
                    text, max, progress, indeterminate));
        }
    }

    private void postResultNotification(boolean cancelled) {
        ScanState state = ScanState.get();
        String title;
        String text;
        if (cancelled) {
            title = "Scan stopped";
            text = "Partial results are ready to review.";
        } else if (state.groups.isEmpty()) {
            title = "Scan done";
            text = "Checked " + state.scanned.size()
                    + " files. No duplicates found.";
        } else {
            long bytes = 0;
            int marked = 0;
            for (DupeEngine.Group g : state.groups) {
                bytes += g.markedBytes();
                marked += g.markedCount();
            }
            title = "Scan done";
            text = state.groups.size() + " duplicate groups, "
                    + marked + " extra copies ("
                    + ScanState.fmtSize(bytes)
                    + "). Tap to review.";
        }
        // Fallbacks and kept-results must be visible, not silent.
        if (state.modeNote != null && !state.modeNote.isEmpty()
                && !cancelled) {
            text = text + " " + state.modeNote;
        }
        Notification n = new Notification.Builder(this, CHANNEL_RESULT)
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

    private void startForegroundCompat(Notification n) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_SCAN, n,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(NOTIF_SCAN, n);
            }
        } catch (Exception ignored) {
            // Foreground promotion refused (background-start
            // rules): keep working rather than crash; the
            // result notification still reports the outcome.
        }
    }
}
