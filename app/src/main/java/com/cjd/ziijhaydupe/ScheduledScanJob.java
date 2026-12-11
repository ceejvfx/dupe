package com.cjd.ziijhaydupe;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobParameters;
import android.app.job.JobService;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The scheduled scan: runs a Normal scan in the background
 * (daily or weekly, user's choice) and posts ONE
 * notification when duplicates are found.
 *
 * Notify only, always: this job never marks, removes or
 * renames anything — pre-marking happens only inside the
 * exact same-name + same-content groups the user reviews
 * in the app, exactly like a manual scan. Fully offline.
 * If the media permission was never granted, it stays
 * silent instead of nagging.
 */
public class ScheduledScanJob extends JobService {

    private static final String CHANNEL = "scheduled";
    private static final int NOTIF_ID = 2003;
    private volatile boolean stopped;
    private Thread worker;

    @Override
    public boolean onStartJob(final JobParameters params) {
        stopped = false;
        worker = new Thread(() -> {
            try {
                runScheduledScan();
            } catch (Exception ignored) {
                // A failed background scan stays silent; the
                // next period tries again.
            } finally {
                jobFinished(params, false);
            }
        });
        worker.setName("ziijhaydupe-scheduled-scan");
        worker.start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        stopped = true;
        return true; // retry at the next period
    }

    private void runScheduledScan() {
        if (ScanState.get().scanning
                || RemovalState.get().running) {
            return; // never fight a manual scan/removal
        }
        SharedPreferences prefs = getSharedPreferences(
                "dupe", MODE_PRIVATE);
        if (ScheduleManager.currentPref(this)
                == SchedulePolicy.OFF) {
            return;
        }
        Scanner.Options opt = new Scanner.Options();
        opt.music = prefs.getBoolean("scanMusic", true);
        opt.photos = prefs.getBoolean("scanPhotos", true);
        opt.videos = prefs.getBoolean("scanVideos", true);
        opt.downloads = prefs.getBoolean("scanDownloads", true);
        opt.wholeStorage = prefs.getBoolean("scanWhole", false);
        opt.includeHidden =
                prefs.getBoolean("includeHidden", false);
        boolean showSameName =
                prefs.getBoolean("showSameName", false);
        DupeEngine.KeeperRule rule = DupeEngine.KeeperRule
                .fromPref(prefs.getInt("keeperRule", 0));
        List<Uri> trees = new ArrayList<>();
        String saved = prefs.getString("safTrees", "");
        if (saved != null) {
            for (String s : saved.split("\n")) {
                if (!s.trim().isEmpty()) {
                    trees.add(Uri.parse(s.trim()));
                }
            }
        }
        Scanner.Progress progress = new Scanner.Progress() {
            @Override
            public void onProgress(String stage, int found) {
            }

            @Override
            public boolean isCancelled() {
                return stopped;
            }
        };
        List<DupeEngine.FileItem> items =
                Scanner.scan(this, opt, trees, progress);
        if (stopped || items.isEmpty()) return;
        items = DupeEngine.dedupeItems(items);
        hashAll(DupeEngine.hashCandidates(items, showSameName));
        if (stopped) return;
        List<DupeEngine.Group> groups =
                DupeEngine.group(items, showSameName, rule);
        if (prefs.getBoolean("similarPhotos", false)) {
            groups.addAll(SimilarPhotos.findSimilar(
                    this, items, groups,
                    new SimilarPhotos.Progress() {
                        @Override
                        public void onProgress(String text) {
                        }

                        @Override
                        public boolean isCancelled() {
                            return stopped;
                        }
                    }));
        }
        prefs.edit().putLong("lastScheduledScanAt",
                System.currentTimeMillis()).apply();

        int exactGroups = 0;
        int marked = 0;
        long bytes = 0;
        for (DupeEngine.Group g : groups) {
            if (g.kind == DupeEngine.Kind.EXACT) {
                exactGroups++;
                marked += g.markedCount();
                bytes += g.markedBytes();
            }
        }
        if (exactGroups == 0) return; // quiet when all clean

        // Publish for review, like a manual scan would.
        ScanState state = ScanState.get();
        state.scanned = items;
        state.groups = groups;
        state.hasScanned = true;
        state.scanMode = PrivShell.Mode.NORMAL;
        state.hashedDifferentNames = showSameName;
        state.modeNote = "Scheduled scan ("
                + SchedulePolicy.label(
                        ScheduleManager.currentPref(this))
                + "). Nothing was deleted.";
        state.finishUnconsumed = true;

        notifyDuplicates(exactGroups, marked, bytes);
    }

    private void hashAll(List<DupeEngine.FileItem> toHash) {
        final int total = toHash.size();
        if (total == 0) return;
        AtomicInteger next = new AtomicInteger();
        int threads = Math.min(4, Math.max(1,
                Runtime.getRuntime().availableProcessors()));
        ExecutorService pool =
                Executors.newFixedThreadPool(threads);
        for (int i = 0; i < threads; i++) {
            pool.execute(() -> {
                int idx;
                while ((idx = next.getAndIncrement()) < total) {
                    if (stopped) return;
                    DupeEngine.FileItem f = toHash.get(idx);
                    if (!f.fromPath) {
                        f.quickHash = Scanner.quickHash(
                                getContentResolver(), f);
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

    private void notifyDuplicates(int groups, int marked,
                                  long bytes) {
        NotificationManager nm =
                getSystemService(NotificationManager.class);
        if (nm == null) return;
        nm.createNotificationChannel(new NotificationChannel(
                CHANNEL, "Scheduled scans",
                NotificationManager.IMPORTANCE_DEFAULT));
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 7,
                open, PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
        String text = groups + " duplicate groups, " + marked
                + " extra copies (" + ScanState.fmtSize(bytes)
                + "). Nothing was deleted \u2014 tap to review.";
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_tab_groups)
                .setContentTitle(
                        "Scheduled scan found duplicates")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle()
                        .bigText(text))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build();
        nm.notify(NOTIF_ID, n);
    }
}
