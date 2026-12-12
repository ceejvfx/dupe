package com.cjd.ziijhaydupe;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.ClipData;
import android.content.Intent;
import android.content.IntentSender;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Dupe by CJVFX: finds files that are copies of each other by
 * name — "1. Example.mp3" and "Example.mp3" are the same song —
 * and removes the extra copies safely. One activity, four tabs
 * (Scan / Duplicates / Clean names / Settings), iOS-style
 * family design. The Scan tab leads with the one main action;
 * options live below it.
 */
public class MainActivity extends Activity {

    /** QS tile tap: open and start a scan. */
    public static final String ACTION_QS_SCAN =
            "com.cjd.ziijhaydupe.ACTION_QS_SCAN";

    private static final int REQ_PERMS = 41;
    private static final int REQ_FOLDER = 42;
    private static final int REQ_TRASH = 43;
    private static final int REQ_DELETE = 44;
    private static final int REQ_WRITE = 45;
    private static final int REQ_NOTIF = 46;

    private SharedPreferences prefs;
    private final ExecutorService bg = Executors.newSingleThreadExecutor();

    private FrameLayout pageHost;
    private LinearLayout tabBar;
    private LinearLayout actionBar;
    private TextView actionText;
    private final TextView[] tabLabels = new TextView[4];
    private final ImageView[] tabIcons = new ImageView[4];
    private int currentTab = 0;

    private MiniMascotView mascot;
    private TextView scanStatus;
    private TextView scanButton;
    private LinearLayout scanBar;
    private TextView scanBarButton;
    private LinearLayout folderList;
    private TextView groupsSummary;
    private BaseAdapter groupsAdapter;
    /** Groups after the filter chip + sort choice are applied. */
    private List<DupeEngine.Group> shownGroups = new ArrayList<>();
    private LinearLayout filterChips;
    private TextView sortLabel;
    private BaseAdapter cleanAdapter;
    private List<CleanCandidate> cleanShown = new ArrayList<>();
    private List<CleanCandidate> cleanCache;
    private List<DupeEngine.FileItem> cleanCacheFor;
    private TextView cleanCountText;
    private TextView renameButton;
    private LinearLayout batteryCard;
    private LinearLayout historyHost;
    private TextView shizukuStatusText;
    private TextView rootStatusText;
    private TextView shizukuActionText;
    private TextView privDiagText;

    private volatile boolean scanning;
    private boolean isDark;
    /** Files/folders shared to Dupe, waiting for the scan. */
    private final List<Uri> pendingShared = new ArrayList<>();
    /** Notification permission asked for the schedule, not
     *  for a scan that should start right away. */
    private boolean notifForSchedule;
    /** Bumped whenever results are replaced; stale background
     *  regroup/filter completions from an older scan are
     *  discarded instead of overwriting current results. */
    private int resultsGeneration;
    private List<DupeEngine.FileItem> scanned = new ArrayList<>();
    private List<DupeEngine.Group> groups = new ArrayList<>();
    private boolean hasScanned;
    private final java.util.Set<String> cleanSelected =
            new java.util.HashSet<>();
    private String cleanFolderFilter;
    private TextView removeButton;
    // Removal/rename progress sheet (mirrors RemovalState).
    private AlertDialog progressDialog;
    private TextView progressPhase;
    private TextView progressCount;
    private TextView progressFreed;
    private ProgressBar progressBar;
    private TextView progressCancel;
    private long lastSheetUpdateAt;
    /** The user pressed Back on the removal/rename sheet:
     *  the sheet stays down (the job keeps going under
     *  its notification) until the job ends or a new one
     *  starts. Explicit showProgressSheet calls clear it. */
    private boolean progressSheetDismissed;
    /** When Back was last pressed at the root (Scan tab,
     *  nothing running): a second press inside BackNav's
     *  window exits; one press only shows the hint. */
    private long lastRootBackMs;

    // ------------------------------------------------------------ setup

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("dupe", MODE_PRIVATE);
        UiAnim.userEnabled =
                prefs.getBoolean("animations", true);
        applyTheme();
        super.onCreate(savedInstanceState);
        buildShell();
        syncFromState();
        showTab(0);
        // First-run guide once (dismissible, re-openable from
        // Settings > Help). A tile/share launch goes straight
        // to its scan; the guide waits for a normal launch,
        // and what's-new waits until the guide has been seen
        // so dialogs never stack.
        boolean guideSeen = prefs.getBoolean("guideSeen", false);
        if (GuideLogic.shouldShowGuide(guideSeen,
                isDirectScanLaunch(getIntent()))) {
            showGuide(true);
        } else {
            maybeShowWhatsNew();
        }
        handleLaunchIntent(getIntent());
        // Family update pattern: a quiet daily check, then the
        // one-popup-per-version offer.
        UpdateChecker.maybeCheck(this, () -> runOnUiThread(() -> {
            Catalogue.Entry e = UpdateChecker.pendingUpdate(this);
            if (e != null && !UpdateChecker.popupShown(this, e.versionCode)) {
                UpdateChecker.markPopupShown(this, e.versionCode);
                showUpdateDialog(e);
            }
        }));
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleLaunchIntent(intent);
    }

    /**
     * Back walks back inside the app first (v0.16): on
     * the Scan tab a running scan asks before stopping
     * (never a silent stop, never an exit under it); a
     * Clean-names folder filter clears; Duplicates /
     * Clean names / Settings return to Scan. Only at
     * the root does Back exit, and only on a second
     * press inside BackNav's window. Dialogs dismiss
     * themselves (the system routes Back to them before
     * here), including the removal sheet — dismissing
     * it never cancels the job. Marked copies are
     * standing review state, not a mode: Back never
     * clears them.
     */
    @Override
    public void onBackPressed() {
        if (scanning && currentTab == 0) {
            cardBuilder()
                    .setTitle("Stop the scan?")
                    .setMessage("The scan is still running. "
                            + "Stopping ends this scan early; "
                            + "scanning itself never removes "
                            + "anything.")
                    .setNegativeButton("Keep scanning", null)
                    .setPositiveButton("Stop scan",
                            (d, w) -> onScanTapped())
                    .show();
            return;
        }
        if (currentTab == 2 && cleanFolderFilter != null) {
            cleanFolderFilter = null;
            showTab(2);
            return;
        }
        if (currentTab != 0) {
            showTab(0);
            return;
        }
        long now = System.currentTimeMillis();
        if (BackNav.isExitPress(now, lastRootBackMs)) {
            super.onBackPressed();
            return;
        }
        lastRootBackMs = now;
        Toast.makeText(this, BackNav.EXIT_HINT,
                Toast.LENGTH_SHORT).show();
    }

    /**
     * Share-to-Dupe and QS-tile entry points. Both work
     * fully offline and only start the normal
     * review-first scan; nothing is ever deleted here.
     */
    private void handleLaunchIntent(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (ACTION_QS_SCAN.equals(action)) {
            if (!scanning) startScan();
            return;
        }
        if (Intent.ACTION_SEND.equals(action)
                || Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            List<Uri> shared = extractSharedUris(intent);
            if (shared.isEmpty()) {
                Toast.makeText(this,
                        "Nothing readable was shared.",
                        Toast.LENGTH_LONG).show();
                return;
            }
            pendingShared.clear();
            pendingShared.addAll(shared);
            Toast.makeText(this,
                    "Scanning shared files with your library\u2026",
                    Toast.LENGTH_SHORT).show();
            if (!scanning) startScan();
        }
    }

    private List<Uri> extractSharedUris(Intent intent) {
        List<Uri> out = new ArrayList<>();
        try {
            if (Intent.ACTION_SEND_MULTIPLE.equals(
                    intent.getAction())) {
                ArrayList<Uri> list = intent
                        .getParcelableArrayListExtra(
                                Intent.EXTRA_STREAM);
                if (list != null) {
                    for (Uri u : list) {
                        if (u != null && !out.contains(u)) {
                            out.add(u);
                        }
                    }
                }
            } else {
                Uri u = intent.getParcelableExtra(
                        Intent.EXTRA_STREAM);
                if (u != null) out.add(u);
            }
            ClipData clip = intent.getClipData();
            if (clip != null) {
                for (int i = 0; i < clip.getItemCount(); i++) {
                    Uri u = clip.getItemAt(i).getUri();
                    if (u != null && !out.contains(u)) out.add(u);
                }
            }
        } catch (Exception ignored) {
            // A malformed share scans nothing, never crashes.
        }
        return out;
    }

    /** Tile tap or share: this launch is here to scan now. */
    private boolean isDirectScanLaunch(Intent intent) {
        if (intent == null) return false;
        String action = intent.getAction();
        return ACTION_QS_SCAN.equals(action)
                || Intent.ACTION_SEND.equals(action)
                || Intent.ACTION_SEND_MULTIPLE.equals(action);
    }

    /**
     * The simple guide. First run: shown once, any dismissal
     * counts as seen. Re-opened from Settings > Help or the
     * Scan tab whenever the user wants it again.
     */
    private void showGuide(boolean firstRun) {
        AlertDialog dialog = cardBuilder()
                .setTitle(firstRun ? "Welcome to Dupe by CJVFX"
                        : "How Dupe works")
                .setMessage(firstRun ? GuideLogic.FIRST_RUN_TEXT
                        : GuideLogic.HELP_TEXT)
                .setPositiveButton("Scan for duplicates",
                        (d, w) -> {
                            showTab(0);
                            if (!scanning) startScan();
                        })
                .setNegativeButton(firstRun ? "Not now" : "Got it",
                        null)
                .create();
        if (firstRun) {
            dialog.setOnDismissListener(d -> prefs.edit()
                    .putBoolean("guideSeen", true).apply());
        }
        dialog.show();
    }

    /** What's new, once after an update (never on install,
     *  and never stacked under the first-run guide). */
    private void maybeShowWhatsNew() {
        long current = UpdateChecker.ownVersionCode(this);
        long seen = prefs.getLong("whatsNewSeenCode", 0);
        boolean guideSeen = prefs.getBoolean("guideSeen", false);
        if (GuideLogic.shouldShowWhatsNew(seen, current,
                guideSeen)) {
            prefs.edit().putLong("whatsNewSeenCode", current)
                    .apply();
            showWhatsNew();
        } else if (seen == 0 && guideSeen) {
            prefs.edit().putLong("whatsNewSeenCode", current)
                    .apply();
        }
    }

    private void showWhatsNew() {
        cardBuilder()
                .setTitle(WhatsNew.TITLE + " "
                        + UpdateChecker.ownVersionName(this))
                .setMessage(WhatsNew.BODY)
                .setPositiveButton("Got it", null)
                .show();
    }

    private void showUpdateDialog(final Catalogue.Entry entry) {
        cardBuilder()
                .setTitle("Update found \u2014 Dupe by CJVFX "
                        + entry.versionName)
                .setMessage(entry.whatsNew == null
                        || entry.whatsNew.isEmpty()
                        ? "A newer Dupe by CJVFX is ready."
                        : entry.whatsNew)
                .setPositiveButton("Update now", (d, w) -> {
                    Toast.makeText(this, "Downloading\u2026",
                            Toast.LENGTH_SHORT).show();
                    UpdateChecker.downloadAndInstall(this, entry,
                            msg -> Toast.makeText(this, msg,
                                    Toast.LENGTH_LONG).show());
                })
                .setNegativeButton("Later", null)
                .setNeutralButton("Skip this version", (d, w) ->
                        UpdateChecker.skip(this, entry.versionCode))
                .show();
    }

    private void checkForUpdates() {
        Toast.makeText(this, "Checking\u2026",
                Toast.LENGTH_SHORT).show();
        UpdateChecker.checkNow(this, (result, entry) ->
                runOnUiThread(() -> {
                    if (result == 0 && entry != null) {
                        showUpdateDialog(entry);
                    } else if (result == 1) {
                        Toast.makeText(this,
                                "Dupe by CJVFX is up to date.",
                                Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(this,
                                "The check could not finish \u2014 "
                                        + "no connection, or the "
                                        + "catalogue could not be read.",
                                Toast.LENGTH_LONG).show();
                    }
                }));
    }

    /** Pull the latest scan state (the service owns the work). */
    private void syncFromState() {
        ScanState st = ScanState.get();
        scanning = st.scanning;
        if (st.groups != groups || st.scanned != scanned) {
            // New scan results: anything still computing from
            // the old ones must not land on top of these, and
            // the shown list/summary start from current groups.
            resultsGeneration++;
            shownGroups = st.groups;
        }
        scanned = st.scanned;
        groups = st.groups;
        hasScanned = st.hasScanned;
    }

    /** Write local results back so they survive recreation. */
    private void publishResults() {
        ScanState st = ScanState.get();
        st.scanned = scanned;
        st.groups = groups;
        st.hasScanned = hasScanned;
        cleanCache = null;
    }

    /** Regrouping thousands of files never runs on the UI thread. */
    private void regroupInBackground(Runnable after) {
        final List<DupeEngine.FileItem> items = scanned;
        final boolean showSameName =
                prefs.getBoolean("showSameName", false);
        final DupeEngine.KeeperRule rule = keeperRule();
        final int gen = resultsGeneration;
        bg.execute(() -> {
            List<DupeEngine.Group> regrouped =
                    DupeEngine.group(items, showSameName, rule);
            runOnUiThread(() -> {
                if (gen != resultsGeneration || items != scanned) {
                    return; // a newer scan already replaced these
                }
                groups = regrouped;
                shownGroups = regrouped;
                publishResults();
                if (after != null) after.run();
            });
        });
    }

    private PrivShell.Mode scanMode() {
        return PrivShell.Mode.fromPref(prefs.getInt("scanMode", 0));
    }

    private DupeEngine.KeeperRule keeperRule() {
        return DupeEngine.KeeperRule.fromPref(
                prefs.getInt("keeperRule", 0));
    }

    /**
     * Keeper-rule change: re-suggest keepers for the current
     * groups in the background, no rescan. Hand-picked keepers
     * and other marks are preserved by the engine.
     */
    private void resuggestKeepersInBackground() {
        if (!hasScanned || groups.isEmpty()) return;
        final List<DupeEngine.Group> current = groups;
        final DupeEngine.KeeperRule rule = keeperRule();
        bg.execute(() -> {
            DupeEngine.resuggestKeepers(current, rule);
            runOnUiThread(() -> {
                if (current != groups) return;
                publishResults();
                refreshGroups();
                updateActionBar();
            });
        });
    }

    private final ScanState.Listener scanListener =
            new ScanState.Listener() {
                @Override
                public void onScanProgress(String text) {
                    runOnUiThread(() -> {
                        if (scanStatus != null && scanning) {
                            scanStatus.setText(text);
                        }
                    });
                }

                @Override
                public void onScanFinished(boolean cancelled) {
                    runOnUiThread(() -> {
                        syncFromState();
                        cleanCache = null;
                        cleanSelected.clear();
                        if (mascot != null) {
                            mascot.setMood(groups.isEmpty()
                                    ? MiniMascotView.Mood.IDLE
                                    : MiniMascotView.Mood.DONE);
                        }
                        if (scanButton != null) {
                            scanButton.setText("Scan for duplicates");
                            syncScanBar();
                        }
                        if (scanStatus != null) {
                            scanStatus.setText(scanSummaryText());
                        }
                        updateActionBar();
                        if (!cancelled) Haptics.success(pageHost);
                        ScanState.get().finishUnconsumed = false;
                        if (!groups.isEmpty() && currentTab == 0) {
                            showTab(1);
                        } else if (currentTab == 1
                                || currentTab == 2) {
                            showTab(currentTab);
                        }
                    });
                }
            };

    @Override
    protected void onResume() {
        super.onResume();
        if (mascot != null) mascot.setLifecyclePaused(false);
        ScanState.get().setListener(scanListener);
        RemovalState.get().setListener(removalListener);
        if (RemovalState.get().running) {
            // Removal kept going in the service while we were
            // away: bring the progress sheet back.
            showProgressSheet();
            updateProgressSheet(true);
            updateActionBar();
            if (RemovalState.get().stageDoneUnconsumed) {
                RemovalState.get().stageDoneUnconsumed = false;
                handleRemovalStageDone(
                        RemovalState.get().stage
                                == RemovalState.Stage.RENAMING
                                ? RemovalState.Stage.RENAMING
                                : RemovalState.Stage.REMOVING);
            }
        }
        boolean wasScanning = scanning;
        syncFromState();
        if (ScanState.get().finishUnconsumed) {
            // Scan finished while we were in another app.
            scanListener.onScanFinished(false);
        } else if (scanning) {
            if (scanButton != null) scanButton.setText("Stop scan");
        syncScanBar();
        syncScanBar();
            syncScanBar();
            if (scanStatus != null) {
                scanStatus.setText(ScanState.get().progressText);
            }
            if (mascot != null) {
                mascot.setMood(MiniMascotView.Mood.WORKING);
            }
        } else if (wasScanning) {
            showTab(currentTab);
        }
        refreshBatteryCard();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (mascot != null) mascot.setLifecyclePaused(true);
        ScanState.get().setListener(null);
        RemovalState.get().setListener(null);
        dismissProgressSheet();
    }

    private void applyTheme() {
        int mode = prefs.getInt("themeMode", 0); // 0 auto 1 light 2 dark
        boolean dark;
        if (mode == 1) dark = false;
        else if (mode == 2) dark = true;
        else {
            int night = getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK;
            dark = night == Configuration.UI_MODE_NIGHT_YES;
        }
        isDark = dark;
        setTheme(dark ? R.style.Theme_ZiiJHayDupe_Dark
                : R.style.Theme_ZiiJHayDupe_Light);
        int[] accents = {R.style.AccentBlue,
                R.style.AccentViolet, R.style.AccentGreen,
                R.style.AccentOrange, R.style.AccentPink};
        int accent = AccentThemes.normalize(
                prefs.getInt("accentTheme", 0));
        getTheme().applyStyle(accents[accent], true);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private int color(int attr) {
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(attr, tv, true);
        return tv.data;
    }

    // ------------------------------------------------------------ shell

    private void buildShell() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(color(R.attr.appBg));

        pageHost = new FrameLayout(this);
        root.addView(pageHost, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        // Floating action bar (Duplicates tab, above the tab pill).
        actionBar = new LinearLayout(this);
        actionBar.setOrientation(LinearLayout.HORIZONTAL);
        actionBar.setGravity(Gravity.CENTER);
        actionBar.setBackgroundResource(R.drawable.frost_bg);
        actionBar.setPadding(dp(14), dp(10), dp(14), dp(10));
        actionBar.setVisibility(View.GONE);
        actionText = text("", 15, true, color(R.attr.appInk));
        actionBar.addView(actionText, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        removeButton = pillButton("Remove", 0xFFFFFFFF,
                color(R.attr.appError));
        removeButton.setOnClickListener(v -> confirmRemoval());
        actionBar.addView(removeButton);
        FrameLayout.LayoutParams abLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        abLp.gravity = Gravity.BOTTOM;
        abLp.setMargins(dp(16), 0, dp(16), dp(96));
        root.addView(actionBar, abLp);

        // Sticky Scan bar (Scan tab, above the tab pill):
        // the primary action is always one tap away, however
        // far the options below are scrolled.
        scanBar = new LinearLayout(this);
        scanBar.setOrientation(LinearLayout.HORIZONTAL);
        scanBar.setGravity(Gravity.CENTER);
        scanBar.setBackgroundResource(R.drawable.frost_bg);
        scanBar.setPadding(dp(14), dp(10), dp(14), dp(10));
        scanBarButton = pillButton("Scan for duplicates", 0xFFFFFFFF,
                color(R.attr.appAccent));
        scanBarButton.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        scanBarButton.setOnClickListener(v -> onScanTapped());
        scanBar.addView(scanBarButton);
        FrameLayout.LayoutParams sbLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        sbLp.gravity = Gravity.BOTTOM;
        sbLp.setMargins(dp(16), 0, dp(16), dp(96));
        root.addView(scanBar, sbLp);

        // Floating frosted pill tab bar.
        tabBar = new LinearLayout(this);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        tabBar.setBackgroundResource(R.drawable.frost_bg);
        tabBar.setPadding(dp(8), dp(8), dp(8), dp(8));
        String[] names = {"Scan", "Duplicates", "Clean names", "Settings"};
        int[] icons = {R.drawable.ic_tab_scan, R.drawable.ic_tab_groups,
                R.drawable.ic_tab_clean, R.drawable.ic_tab_settings};
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(0, dp(4), 0, dp(2));
            ImageView icon = new ImageView(this);
            icon.setImageResource(icons[i]);
            cell.addView(icon, new LinearLayout.LayoutParams(dp(26), dp(26)));
            TextView label = text(names[i], 11, false, color(R.attr.appInkSoft));
            label.setGravity(Gravity.CENTER);
            cell.addView(label);
            cell.setOnClickListener(v -> { Haptics.tick(v); showTab(idx); });
            tabIcons[i] = icon;
            tabLabels[i] = label;
            tabBar.addView(cell, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        FrameLayout.LayoutParams tbLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        tbLp.gravity = Gravity.BOTTOM;
        tbLp.setMargins(dp(16), 0, dp(16), dp(20));
        root.addView(tabBar, tbLp);

        setContentView(root);
    }

    private void showTab(int idx) {
        // Moving anywhere disarms a pending root exit.
        lastRootBackMs = 0;
        int previousTab = currentTab;
        currentTab = idx;
        for (int i = 0; i < 4; i++) {
            boolean sel = i == idx;
            int c = sel ? color(R.attr.appAccent) : color(R.attr.appInkSoft);
            tabIcons[i].setColorFilter(c);
            tabLabels[i].setTextColor(c);
            tabLabels[i].setTypeface(null,
                    sel ? Typeface.BOLD : Typeface.NORMAL);
        }
        pageHost.removeAllViews();
        View page;
        switch (idx) {
            case 1: page = buildGroupsPage(); break;
            case 2: page = buildCleanPage(); break;
            case 3: page = buildSettingsPage(); break;
            default: page = buildScanPage(); break;
        }
        pageHost.addView(page);
        if (idx != previousTab) {
            UiAnim.slideInPage(page, idx > previousTab);
        } else {
            UiAnim.fadeIn(page);
        }
        updateActionBar();
        syncScanBar();
    }

    private ScrollView scrollPage(LinearLayout content) {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(16), dp(16), dp(190));
        sv.addView(content, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        sv.getViewTreeObserver().addOnScrollChangedListener(() -> {
            if (mascot != null) mascot.setScrollPaused(true);
            sv.removeCallbacks(scrollIdle);
            sv.postDelayed(scrollIdle, 160);
        });
        return sv;
    }

    private final Runnable scrollIdle = () -> {
        if (mascot != null) mascot.setScrollPaused(false);
    };

    // ------------------------------------------------------------ widgets


    /** Card dialogs (v0.17): every AlertDialog in this
     *  activity goes through cardBuilder(), so a long body
     *  (the Help guide above all) can never push the title
     *  or buttons off-screen — the Hatch Help bug. The body
     *  sits in a ScrollView capped at 58% of the screen
     *  height; title and buttons stay pinned outside it.
     *  Back and a tap outside always dismiss. The removal
     *  progress sheet is the one deliberate exception (see
     *  showProgressSheet): Back dismisses it, an outside
     *  tap does not. */
    private ScrollView dialogScroll(View content) {
        ScrollView scroll = new ScrollView(this) {
            @Override
            protected void onMeasure(int widthSpec,
                                     int heightSpec) {
                int maxH = (int) (getResources()
                        .getDisplayMetrics().heightPixels
                        * 0.58f);
                int mode = MeasureSpec.getMode(heightSpec);
                if (mode != MeasureSpec.UNSPECIFIED) {
                    maxH = Math.min(maxH,
                            MeasureSpec.getSize(heightSpec));
                }
                super.onMeasure(widthSpec, MeasureSpec
                        .makeMeasureSpec(maxH,
                                MeasureSpec.AT_MOST));
            }
        };
        scroll.setFillViewport(false);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.addView(content, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    private AlertDialog.Builder cardBuilder() {
        return new AlertDialog.Builder(this) {
            @Override
            public AlertDialog.Builder setMessage(
                    CharSequence message) {
                TextView tv = text(message == null ? ""
                        : message.toString(), 15, false,
                        color(R.attr.appInkSoft));
                tv.setPadding(dp(24), dp(8), dp(24), dp(4));
                return setView(dialogScroll(tv));
            }

            @Override
            public AlertDialog.Builder setView(View view) {
                return super.setView(dialogScroll(view));
            }

            @Override
            public AlertDialog create() {
                AlertDialog d = super.create();
                d.setCancelable(true);
                d.setCanceledOnTouchOutside(true);
                return d;
            }

            @Override
            public AlertDialog show() {
                AlertDialog d = create();
                d.show();
                return d;
            }
        };
    }

    private TextView text(String s, float sp, boolean bold, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(null, Typeface.BOLD);
        return t;
    }

    private TextView pillButton(String s, int fg, int bgColor) {
        TextView t = text(s, 15, true, fg);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(18), dp(10), dp(18), dp(10));
        android.graphics.drawable.GradientDrawable d =
                new android.graphics.drawable.GradientDrawable();
        d.setCornerRadius(dp(20));
        d.setColor(bgColor);
        t.setBackground(d);
        UiAnim.pressable(t);
        return t;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackgroundResource(R.drawable.card_bg);
        c.setPadding(dp(14), dp(11), dp(14), dp(11));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        c.setLayoutParams(lp);
        return c;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(color(R.attr.appLine));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2));
        lp.topMargin = dp(6);
        lp.bottomMargin = dp(6);
        v.setLayoutParams(lp);
        return v;
    }


    /** Less scrolling (v0.15): tappable heading, secondary
     *  body starts collapsed. Nothing is removed. */
    private LinearLayout collapsible(LinearLayout parent,
            String title, boolean startExpanded) {
        TextView head = text(title + (startExpanded ? "  \u25be" : "  \u25b8"),
                17, true, color(R.attr.appInk));
        head.setPadding(0, dp(16), 0, dp(2));
        head.setClickable(true);
        UiAnim.pressable(head);
        parent.addView(head);
        LinearLayout bodyBox = new LinearLayout(this);
        bodyBox.setOrientation(LinearLayout.VERTICAL);
        bodyBox.setVisibility(startExpanded ? View.VISIBLE : View.GONE);
        parent.addView(bodyBox);
        final boolean[] open = {startExpanded};
        head.setOnClickListener(v -> {
            Haptics.tick(v);
            open[0] = !open[0];
            bodyBox.setVisibility(open[0] ? View.VISIBLE : View.GONE);
            head.setText(title + (open[0] ? "  \u25be" : "  \u25b8"));
        });
        return bodyBox;
    }

    private void onScanTapped() {
        if (scanning) {
            Intent cancel = new Intent(this, ScanService.class);
            cancel.setAction(ScanService.ACTION_CANCEL);
            startService(cancel);
            if (scanStatus != null) scanStatus.setText("Stopping\u2026");
        } else {
            startScan();
        }
    }

    private void syncScanBar() {
        if (scanBar == null) return;
        scanBar.setVisibility(currentTab == 0 ? View.VISIBLE : View.GONE);
        if (scanBarButton != null) {
            scanBarButton.setText(scanning ? "Stop scan" : "Scan for duplicates");
        }
    }

    private LinearLayout switchRow(String title, String sub,
                                   boolean initial,
                                   java.util.function.Consumer<Boolean> onChange) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(title, 16, false, color(R.attr.appInk)));
        if (sub != null) {
            texts.addView(text(sub, 13, false, color(R.attr.appInkSoft)));
        }
        row.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this);
        sw.setChecked(initial);
        sw.setOnCheckedChangeListener((b, checked) -> { Haptics.tick(b); onChange.accept(checked); });
        row.addView(sw);
        row.setOnClickListener(v -> sw.setChecked(!sw.isChecked()));
        return row;
    }

    private TextView chip(String s, int bgRes, int fgAttr) {
        TextView t = text(s, 11, true, color(fgAttr));
        t.setBackgroundResource(bgRes);
        t.setPadding(dp(9), dp(3), dp(9), dp(3));
        return t;
    }

    static String fmtSize(long bytes) {
        return Friendly.formatBytes(bytes);
    }

    static String fmtDate(long millis) {
        if (millis <= 0) return "date unknown";
        return new SimpleDateFormat("d MMM yyyy", Locale.US)
                .format(new Date(millis));
    }

    // ------------------------------------------------------------ Scan tab

    private View buildScanPage() {
        LinearLayout content = new LinearLayout(this);

        mascot = new MiniMascotView(this);
        mascot.setMood(scanning ? MiniMascotView.Mood.WORKING
                : hasScanned && !groups.isEmpty()
                ? MiniMascotView.Mood.DONE : MiniMascotView.Mood.IDLE);
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(72));
        content.addView(mascot, mLp);

        TextView title = text("Dupe by CJVFX", 26, true, color(R.attr.appInk));
        title.setGravity(Gravity.CENTER);
        content.addView(title);
        TextView sub = text("Finds extra copies of the same file. Works offline.",
                13, false, color(R.attr.appInkSoft));
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(dp(8), dp(4), dp(8), 0);
        content.addView(sub);


        scanButton = pillButton(scanning ? "Stop scan" : "Scan for duplicates",
                0xFFFFFFFF, color(R.attr.appAccent));
        scanButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        scanButton.setPadding(dp(18), dp(12), dp(18), dp(12));
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        sbLp.topMargin = dp(20);
        scanButton.setLayoutParams(sbLp);
        scanButton.setOnClickListener(v -> onScanTapped());
        content.addView(scanButton);

        scanStatus = text(scanSummaryText(), 14, false,
                color(R.attr.appInkSoft));
        scanStatus.setGravity(Gravity.CENTER);
        scanStatus.setPadding(dp(8), dp(12), dp(8), 0);
        content.addView(scanStatus);

        TextView guideLink = text("Help", 15, true,
                color(R.attr.appAccent));
        guideLink.setGravity(Gravity.CENTER);
        guideLink.setPadding(dp(8), dp(12), dp(8), dp(2));
        guideLink.setOnClickListener(v -> showGuide(false));
        UiAnim.pressable(guideLink);
        content.addView(guideLink);

        LinearLayout optionsBox = collapsible(content, "Scan options (optional)", false);

        LinearLayout optCard = card();
        optCard.addView(text("What to scan", 17, true, color(R.attr.appInk)));
        optCard.addView(switchRow("Music", null,
                prefs.getBoolean("scanMusic", true),
                v -> prefs.edit().putBoolean("scanMusic", v).apply()));
        optCard.addView(divider());
        optCard.addView(switchRow("Photos", null,
                prefs.getBoolean("scanPhotos", true),
                v -> prefs.edit().putBoolean("scanPhotos", v).apply()));
        optCard.addView(divider());
        optCard.addView(switchRow("Videos", null,
                prefs.getBoolean("scanVideos", true),
                v -> prefs.edit().putBoolean("scanVideos", v).apply()));
        optCard.addView(divider());
        optCard.addView(switchRow("Downloads", null,
                prefs.getBoolean("scanDownloads", true),
                v -> prefs.edit().putBoolean("scanDownloads", v).apply()));
        optCard.addView(divider());
        optCard.addView(switchRow("Whole storage",
                "Also look beyond media folders. Android may only "
                        + "share part of it without extra access.",
                prefs.getBoolean("scanWhole", false),
                v -> prefs.edit().putBoolean("scanWhole", v).apply()));
        optionsBox.addView(optCard);

        LinearLayout folderCard = card();
        folderCard.addView(text("Picked folders", 17, true,
                color(R.attr.appInk)));
        folderCard.addView(text(
                "Add any folder to include it in the scan \u2014 useful "
                        + "for documents and other file types.",
                13, false, color(R.attr.appInkSoft)));
        folderList = new LinearLayout(this);
        folderList.setOrientation(LinearLayout.VERTICAL);
        folderCard.addView(folderList);
        refreshFolderList();
        TextView addFolder = text("Add a folder", 16, true,
                color(R.attr.appAccent));
        addFolder.setPadding(0, dp(12), 0, dp(2));
        addFolder.setOnClickListener(v -> pickFolder());
        UiAnim.pressable(addFolder);
        folderCard.addView(addFolder);
        optionsBox.addView(folderCard);

        batteryCard = card();
        batteryCard.setVisibility(View.GONE);
        batteryCard.addView(text("Let scans finish in the background",
                16, true, color(R.attr.appInk)));
        batteryCard.addView(text(
                "Allow Dupe by CJVFX to ignore battery optimization "
                        + "so a long scan is not stopped while you "
                        + "use other apps.", 13, false,
                color(R.attr.appInkSoft)));
        LinearLayout batteryBtns = new LinearLayout(this);
        batteryBtns.setOrientation(LinearLayout.HORIZONTAL);
        batteryBtns.setGravity(Gravity.CENTER_VERTICAL);
        batteryBtns.setPadding(0, dp(10), 0, 0);
        TextView allowBtn = pillButton("Allow", 0xFFFFFFFF,
                color(R.attr.appAccent));
        allowBtn.setOnClickListener(v -> {
            try {
                Intent i = new Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                i.setData(Uri.parse("package:" + getPackageName()));
                startActivity(i);
            } catch (Exception ignored) {
            }
        });
        batteryBtns.addView(allowBtn);
        TextView dismissBtn = text("Not now", 14, true,
                color(R.attr.appInkSoft));
        dismissBtn.setPadding(dp(16), dp(8), dp(8), dp(8));
        dismissBtn.setOnClickListener(v -> {
            prefs.edit().putBoolean("batteryDismissed", true).apply();
            batteryCard.setVisibility(View.GONE);
        });
        UiAnim.pressable(dismissBtn);
        batteryBtns.addView(dismissBtn);
        batteryCard.addView(batteryBtns);
        optionsBox.addView(batteryCard);
        refreshBatteryCard();

        return scrollPage(content);
    }

    private void refreshBatteryCard() {
        if (batteryCard == null) return;
        if (prefs.getBoolean("batteryDismissed", false)) {
            batteryCard.setVisibility(View.GONE);
            return;
        }
        // isIgnoringBatteryOptimizations() talks to the system
        // power service; keep it off the UI thread.
        new Thread(() -> {
            PowerManager pm = (PowerManager)
                    getSystemService(POWER_SERVICE);
            boolean show = pm != null
                    && !pm.isIgnoringBatteryOptimizations(
                            getPackageName());
            runOnUiThread(() -> {
                if (batteryCard != null) {
                    batteryCard.setVisibility(
                            show ? View.VISIBLE : View.GONE);
                }
            });
        }).start();
    }

    private String scanSummaryText() {
        if (!hasScanned) {
            return "Ready when you are. Nothing is removed "
                    + "during a scan \u2014 you review everything "
                    + "first, and one copy always stays.";
        }
        String note = ScanState.get().modeNote;
        String noteSuffix = note == null || note.isEmpty()
                ? "" : "\n" + note;
        if (groups.isEmpty()) {
            return "Good news \u2014 no duplicates found. "
                    + "Last scan checked " + scanned.size()
                    + " files."
                    + noteSuffix;
        }
        long bytes = 0;
        int marked = 0;
        for (DupeEngine.Group g : groups) {
            bytes += g.markedBytes();
            marked += g.markedCount();
        }
        return "Last scan: " + scanned.size() + " files, "
                + groups.size() + " duplicate groups, " + marked
                + " extra copies (" + fmtSize(bytes)
                + "). Open the Duplicates tab to review."
                + noteSuffix;
    }

    private List<Uri> safTrees() {
        List<Uri> out = new ArrayList<>();
        String saved = prefs.getString("safTrees", "");
        if (saved != null && !saved.isEmpty()) {
            for (String s : saved.split("\n")) {
                if (!s.trim().isEmpty()) out.add(Uri.parse(s.trim()));
            }
        }
        return out;
    }

    private void refreshFolderList() {
        if (folderList == null) return;
        folderList.removeAllViews();
        List<Uri> trees = safTrees();
        if (trees.isEmpty()) {
            TextView none = text("No folders picked yet.", 14, false,
                    color(R.attr.appInkSoft));
            none.setPadding(0, dp(10), 0, 0);
            folderList.addView(none);
            return;
        }
        for (Uri tree : trees) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(10), 0, 0);
            String name = tree.getLastPathSegment();
            if (name == null) name = tree.toString();
            name = name.replace("primary:", "Internal storage/");
            TextView label = text(name, 15, false, color(R.attr.appInk));
            row.addView(label, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView remove = text("Remove folder", 14, true,
                    color(R.attr.appError));
            remove.setOnClickListener(v -> {
                List<Uri> cur = safTrees();
                cur.remove(tree);
                saveSafTrees(cur);
                try {
                    getContentResolver().releasePersistableUriPermission(
                            tree, Intent.FLAG_GRANT_READ_URI_PERMISSION
                                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                } catch (Exception ignored) {
                }
                refreshFolderList();
            });
            UiAnim.pressable(remove);
            row.addView(remove);
            folderList.addView(row);
        }
    }

    private void saveSafTrees(List<Uri> trees) {
        StringBuilder sb = new StringBuilder();
        for (Uri u : trees) sb.append(u.toString()).append('\n');
        prefs.edit().putString("safTrees", sb.toString()).apply();
    }

    private void pickFolder() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(i, REQ_FOLDER);
        } catch (Exception e) {
            Toast.makeText(this, "No folder picker on this phone.",
                    Toast.LENGTH_LONG).show();
        }
    }

    private String[] neededPermissions() {
        if (Build.VERSION.SDK_INT >= 33) {
            return new String[]{
                    Manifest.permission.READ_MEDIA_AUDIO,
                    Manifest.permission.READ_MEDIA_IMAGES,
                    Manifest.permission.READ_MEDIA_VIDEO};
        }
        if (Build.VERSION.SDK_INT >= 29) {
            return new String[]{Manifest.permission.READ_EXTERNAL_STORAGE};
        }
        return new String[]{
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE};
    }

    private boolean hasAnyPermission() {
        for (String p : neededPermissions()) {
            if (checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED) {
                return true;
            }
        }
        return !safTrees().isEmpty();
    }

    private void startScan() {
        // Shizuku/Root mode walks shared storage through the
        // shell; it does not need the media permissions. If it
        // turns out unavailable, the service falls back to a
        // Normal scan and says so.
        if (scanMode() != PrivShell.Mode.NORMAL) {
            askNotificationPermissionThenScan();
            return;
        }
        if (!pendingShared.isEmpty()) {
            // Shared files carry their own read grant; the
            // library part simply finds what it may see.
            askNotificationPermissionThenScan();
            return;
        }
        if (!hasAnyPermission()) {
            requestPermissions(neededPermissions(), REQ_PERMS);
            return;
        }
        askNotificationPermissionThenScan();
    }

    private void askNotificationPermissionThenScan() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(
                        Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{
                    Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
            return;
        }
        runScan();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,
                                           String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions,
                grantResults);
        if (requestCode == REQ_NOTIF) {
            if (notifForSchedule) {
                notifForSchedule = false;
                return;
            }
            // Scan either way; without the permission the
            // progress notification just stays hidden.
            runScan();
            return;
        }
        if (requestCode != REQ_PERMS) return;
        if (hasAnyPermission()) {
            askNotificationPermissionThenScan();
        } else {
            Toast.makeText(this,
                    "Dupe by CJVFX needs permission to see your files, "
                            + "or pick a folder to scan instead.",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void runScan() {
        Haptics.tap(pageHost);
        scanning = true;
        if (mascot != null) mascot.setMood(MiniMascotView.Mood.WORKING);
        if (scanButton != null) scanButton.setText("Stop scan");
        syncScanBar();
        syncScanBar();
            syncScanBar();
        if (scanStatus != null) scanStatus.setText("Scanning\u2026");

        Intent svc = new Intent(this, ScanService.class);
        svc.putExtra(ScanService.EXTRA_MUSIC,
                prefs.getBoolean("scanMusic", true));
        svc.putExtra(ScanService.EXTRA_PHOTOS,
                prefs.getBoolean("scanPhotos", true));
        svc.putExtra(ScanService.EXTRA_VIDEOS,
                prefs.getBoolean("scanVideos", true));
        svc.putExtra(ScanService.EXTRA_DOWNLOADS,
                prefs.getBoolean("scanDownloads", true));
        svc.putExtra(ScanService.EXTRA_WHOLE,
                prefs.getBoolean("scanWhole", false));
        svc.putExtra(ScanService.EXTRA_SHOW_SAME_NAME,
                prefs.getBoolean("showSameName", false));
        svc.putExtra(ScanService.EXTRA_KEEPER_RULE,
                prefs.getInt("keeperRule", 0));
        svc.putExtra(ScanService.EXTRA_SCAN_MODE,
                prefs.getInt("scanMode", 0));
        svc.putExtra(ScanService.EXTRA_INCLUDE_APP_DATA,
                prefs.getBoolean("includeAppData", false));
        svc.putExtra(ScanService.EXTRA_INCLUDE_HIDDEN,
                prefs.getBoolean("includeHidden", false));
        List<Uri> trees = safTrees();
        String[] treeStrings = new String[trees.size()];
        for (int i = 0; i < trees.size(); i++) {
            treeStrings[i] = trees.get(i).toString();
        }
        svc.putExtra(ScanService.EXTRA_SAF_TREES, treeStrings);
        svc.putExtra(ScanService.EXTRA_SIMILAR_PHOTOS,
                prefs.getBoolean("similarPhotos", false));
        if (!pendingShared.isEmpty()) {
            String[] sharedStrings =
                    new String[pendingShared.size()];
            for (int i = 0; i < pendingShared.size(); i++) {
                sharedStrings[i] =
                        pendingShared.get(i).toString();
            }
            svc.putExtra(ScanService.EXTRA_SHARED_URIS,
                    sharedStrings);
            pendingShared.clear();
        }
        // The service owns the scan from here: it keeps working
        // in a foreground notification while other apps are used.
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(svc);
            } else {
                startService(svc);
            }
        } catch (Exception e) {
            scanning = false;
            if (scanButton != null) {
                scanButton.setText("Scan for duplicates");
                            syncScanBar();
            }
            Toast.makeText(this,
                    "The scan could not start. Try again.",
                    Toast.LENGTH_LONG).show();
        }
    }

    /** One-tap way out of an empty state: go to Scan and start. */
    private TextView scanCtaButton(String label) {
        TextView b = pillButton(label, 0xFFFFFFFF,
                color(R.attr.appAccent));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(14);
        b.setLayoutParams(lp);
        b.setPadding(dp(18), dp(13), dp(18), dp(13));
        b.setOnClickListener(v -> {
            showTab(0);
            if (!scanning) startScan();
        });
        return b;
    }

    // ------------------------------------------------------------ Duplicates tab

    private View buildGroupsPage() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(16), dp(16), 0);
        TextView title = text("Duplicates", 26, true,
                color(R.attr.appInk));
        content.addView(title);
        groupsSummary = text("", 14, false, color(R.attr.appInkSoft));
        groupsSummary.setPadding(0, dp(4), 0, 0);
        content.addView(groupsSummary);

        int empty = GuideLogic.emptyState(hasScanned,
                groups.size());
        if (empty != GuideLogic.HAS_RESULTS) {
            boolean noScan = empty == GuideLogic.NO_SCAN_YET;
            LinearLayout c = card();
            c.addView(text(noScan ? "No scan yet"
                            : "Good news \u2014 no duplicates",
                    17, true, color(R.attr.appInk)));
            c.addView(text(noScan
                            ? "Tap Scan for duplicates and any "
                            + "extra copies will appear here "
                            + "for your review. Nothing is "
                            + "removed during a scan."
                            : "Checked " + scanned.size()
                            + " files and found no identical "
                            + "copies. Your storage is already "
                            + "tidy. Same-name files with "
                            + "different contents stay hidden "
                            + "unless \u201CShow more "
                            + "matches\u201D is on in Settings.",
                    14, false, color(R.attr.appInkSoft)));
            c.addView(scanCtaButton(noScan
                    ? "Scan for duplicates" : "Scan again"));
            if (!noScan) {
                TextView cleanLink = text(
                        "Clean names instead", 15, true,
                        color(R.attr.appAccent));
                cleanLink.setGravity(Gravity.CENTER);
                cleanLink.setPadding(dp(8), dp(12), dp(8), dp(2));
                cleanLink.setOnClickListener(v -> showTab(2));
                UiAnim.pressable(cleanLink);
                c.addView(cleanLink);
            }
            content.addView(c);
            groupsAdapter = null;
            return content;
        }

        // Filter chips (All / Music / Photos / ...) with counts,
        // plus a sort choice — with thousands of groups, nobody
        // should have to scroll through everything.
        android.widget.HorizontalScrollView chipScroll =
                new android.widget.HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        filterChips = new LinearLayout(this);
        filterChips.setOrientation(LinearLayout.HORIZONTAL);
        filterChips.setPadding(0, dp(12), 0, dp(2));
        chipScroll.addView(filterChips);
        content.addView(chipScroll);
        rebuildFilterChips();

        LinearLayout sortRow = new LinearLayout(this);
        sortRow.setOrientation(LinearLayout.HORIZONTAL);
        sortRow.setGravity(Gravity.CENTER_VERTICAL);
        sortRow.setPadding(0, dp(6), 0, dp(2));
        sortLabel = text("", 14, true, color(R.attr.appAccent));
        sortRow.addView(sortLabel);
        sortRow.setOnClickListener(v -> pickGroupSort());
        UiAnim.pressable(sortRow);
        content.addView(sortRow);
        updateSortLabel();

        applyGroupFilter();

        // Recycled list: only the visible group cards exist as
        // views, however many thousands of groups there are.
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setCacheColorHint(0);
        list.setClipToPadding(false);
        list.setPadding(0, 0, 0, dp(190));
        list.setVerticalScrollBarEnabled(false);
        groupsAdapter = new BaseAdapter() {
            @Override public int getCount() {
                return shownGroups.size();
            }
            @Override public Object getItem(int pos) {
                return shownGroups.get(pos);
            }
            @Override public long getItemId(int pos) { return pos; }
            @Override
            public View getView(int pos, View convertView,
                                ViewGroup parent) {
                LinearLayout c;
                if (convertView instanceof LinearLayout) {
                    c = (LinearLayout) convertView;
                    c.removeAllViews();
                } else {
                    c = card();
                }
                fillGroupCard(c, shownGroups.get(pos));
                return c;
            }
        };
        list.setAdapter(groupsAdapter);
        content.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return content;
    }

    private static final String[] GROUP_SORTS = {
            "Biggest space first", "Most copies", "Name A\u2013Z"};

    private void updateSortLabel() {
        if (sortLabel == null) return;
        int sort = prefs.getInt("groupSort", 0);
        sortLabel.setText("Sort: " + GROUP_SORTS[
                Math.max(0, Math.min(GROUP_SORTS.length - 1, sort))]
                + "  \u25BE");
    }

    private void pickGroupSort() {
        cardBuilder()
                .setTitle("Sort duplicates")
                .setItems(GROUP_SORTS, (d, which) -> {
                    prefs.edit().putInt("groupSort", which).apply();
                    updateSortLabel();
                    applyGroupFilter();
                })
                .setNegativeButton("Close", null)
                .show();
    }

    /** Kind of a group = kind of its keeper file. */
    private static FileKind.Kind groupKind(DupeEngine.Group g) {
        return FileKind.of(g.keeper().name);
    }

    private void rebuildFilterChips() {
        if (filterChips == null) return;
        filterChips.removeAllViews();
        FileKind.Filter[] filters = FileKind.Filter.values();
        int[] counts = new int[filters.length];
        for (DupeEngine.Group g : groups) {
            FileKind.Kind k = groupKind(g);
            for (int i = 0; i < filters.length; i++) {
                if (filters[i].matches(k)) counts[i]++;
            }
        }
        int cur = Math.max(0, Math.min(filters.length - 1,
                prefs.getInt("groupFilter", 0)));
        for (int i = 0; i < filters.length; i++) {
            final int idx = i;
            boolean selected = i == cur;
            TextView c = text(filters[i].label + " " + counts[i],
                    13, selected,
                    selected ? 0xFFFFFFFF
                            : color(R.attr.appInkSoft));
            c.setBackgroundResource(selected
                    ? R.drawable.btn_primary
                    : R.drawable.chip_same);
            c.setPadding(dp(13), dp(7), dp(13), dp(7));
            LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            c.setLayoutParams(lp);
            c.setOnClickListener(v -> {
                prefs.edit().putInt("groupFilter", idx).apply();
                rebuildFilterChips();
                applyGroupFilter();
            });
            UiAnim.pressable(c);
            filterChips.addView(c);
        }
    }

    /**
     * Apply filter chip + sort. Filtering/sorting a few
     * thousand group headers is trivial work, so it runs
     * synchronously: the highlighted chip, the shown list and
     * the summary can never disagree because a stale
     * background result landed late. The recycled list still
     * only redraws visible cards.
     */
    private void applyGroupFilter() {
        final FileKind.Filter filter = FileKind.Filter.values()[
                Math.max(0, Math.min(
                        FileKind.Filter.values().length - 1,
                        prefs.getInt("groupFilter", 0)))];
        final int sort = prefs.getInt("groupSort", 0);
        List<DupeEngine.Group> out = new ArrayList<>();
        for (DupeEngine.Group g : groups) {
            if (filter.matches(groupKind(g))) out.add(g);
        }
        java.util.Collections.sort(out, (a, b) -> {
            if (sort == 1) {
                int c = Integer.compare(
                        b.files.size(), a.files.size());
                if (c != 0) return c;
                return Long.compare(
                        b.markedBytes(), a.markedBytes());
            }
            if (sort == 2) {
                return a.keeper().name.toLowerCase(Locale.ROOT)
                        .compareTo(b.keeper().name
                                .toLowerCase(Locale.ROOT));
            }
            return Long.compare(
                    b.markedBytes(), a.markedBytes());
        });
        shownGroups = out;
        if (groupsAdapter != null) {
            groupsAdapter.notifyDataSetChanged();
        }
        updateGroupsSummary();
    }

    private int kindIconRes(FileKind.Kind k) {
        switch (k) {
            case MUSIC: return R.drawable.ic_kind_music;
            case PHOTO: return R.drawable.ic_kind_photo;
            case VIDEO: return R.drawable.ic_kind_video;
            case DOCUMENT: return R.drawable.ic_kind_document;
            case ARCHIVE: return R.drawable.ic_kind_archive;
            case APP: return R.drawable.ic_kind_app;
            default: return R.drawable.ic_kind_other;
        }
    }

    /** Drawn icon + "Music \u00B7 MP3" badge. */
    private View kindBadge(String fileName) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.chip_same);
        row.setPadding(dp(8), dp(3), dp(9), dp(3));
        ImageView icon = new ImageView(this);
        icon.setImageResource(kindIconRes(FileKind.of(fileName)));
        icon.setColorFilter(color(R.attr.appAccent));
        row.addView(icon, new LinearLayout.LayoutParams(
                dp(15), dp(15)));
        TextView label = text(FileKind.badge(fileName), 11, true,
                color(R.attr.appAccent));
        label.setPadding(dp(5), 0, 0, 0);
        row.addView(label);
        return row;
    }

    private void updateGroupsSummary() {
        if (groupsSummary == null) return;
        long bytes = 0;
        int marked = 0;
        for (DupeEngine.Group g : groups) {
            bytes += g.markedBytes();
            marked += g.markedCount();
        }
        String shownNote = shownGroups.size() != groups.size()
                ? "Showing " + shownGroups.size() + " of "
                + groups.size() + " duplicate groups \u00B7 "
                : groups.size() + " duplicate groups \u00B7 ";
        groupsSummary.setText(shownNote
                + marked + " extra copies marked \u00B7 "
                + fmtSize(bytes) + " to free. "
                + "One copy in every group always stays.");
    }

    /** After a mark/keeper change: redraw visible rows only. */
    private void refreshGroups() {
        updateGroupsSummary();
        if (groupsAdapter != null) {
            groupsAdapter.notifyDataSetChanged();
        }
    }

    private void fillGroupCard(LinearLayout c, DupeEngine.Group g) {

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = text(g.keeper().name, 16, true,
                color(R.attr.appInk));
        head.addView(name, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        View kindBadge = kindBadge(g.keeper().name);
        LinearLayout.LayoutParams kbLp =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
        kbLp.rightMargin = dp(6);
        kindBadge.setLayoutParams(kbLp);
        head.addView(kindBadge);
        TextView badge;
        if (g.kind == DupeEngine.Kind.EXACT) {
            badge = chip("Exact copy", R.drawable.chip_exact,
                    R.attr.appGood);
        } else if (g.kind == DupeEngine.Kind.SAME_NAME) {
            badge = chip("Same name, different file",
                    R.drawable.chip_same, R.attr.appAccent);
        } else if (g.kind == DupeEngine.Kind.SAME_CONTENT) {
            badge = chip("Same content, different name",
                    R.drawable.chip_same, R.attr.appAccent);
        } else if (g.kind == DupeEngine.Kind.SIMILAR_PHOTO) {
            badge = chip("Similar photos \u2014 review only",
                    R.drawable.chip_weak, R.attr.appWarnInk);
        } else {
            badge = chip("Same name, different type",
                    R.drawable.chip_weak, R.attr.appWarnInk);
        }
        head.addView(badge);
        c.addView(head);

        if (g.kind != DupeEngine.Kind.EXACT) {
            TextView note = text("Nothing marked \u2014 review yourself. See Help.",
                    12, false, color(R.attr.appInkSoft));
            note.setPadding(0, dp(4), 0, 0);
            c.addView(note);
        }

        for (int i = 0; i < g.files.size(); i++) {
            final int idx = i;
            DupeEngine.FileItem f = g.files.get(i);
            boolean isKeeper = i == g.keeperIndex;
            c.addView(divider());

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);

            TextView circle = text(f.marked ? "\u2713" : "", 15, true,
                    0xFFFFFFFF);
            circle.setGravity(Gravity.CENTER);
            android.graphics.drawable.GradientDrawable cd =
                    new android.graphics.drawable.GradientDrawable();
            cd.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            cd.setColor(f.marked ? color(R.attr.appError)
                    : color(R.attr.appSegTrack));
            if (!f.marked) {
                cd.setStroke(dp(1), color(R.attr.appLine));
            }
            circle.setBackground(cd);
            row.addView(circle, new LinearLayout.LayoutParams(dp(24), dp(24)));

            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(dp(12), 0, dp(8), 0);
            TextView fname = text(f.name, 15, isKeeper,
                    color(R.attr.appInk));
            texts.addView(fname);
            String meta = f.folder + " \u00B7 " + fmtSize(f.size)
                    + " \u00B7 " + fmtDate(f.modified);
            if (!isKeeper && g.fileIsExact(f)) {
                meta += " \u00B7 identical content";
            }
            texts.addView(text(meta, 12, false, color(R.attr.appInkSoft)));
            row.addView(texts, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            if (isKeeper) {
                row.addView(chip("Keep", R.drawable.chip_exact,
                        R.attr.appGood));
            } else {
                TextView keepBtn = text("Keep this", 13, true,
                        color(R.attr.appAccent));
                keepBtn.setPadding(dp(8), dp(6), dp(2), dp(6));
                keepBtn.setOnClickListener(v -> {
                    Haptics.tick(v);
                    DupeEngine.setKeeper(g, idx);
                    refreshGroups();
                    updateActionBar();
                });
                UiAnim.pressable(keepBtn);
                row.addView(keepBtn);
            }

            row.setOnClickListener(v -> {
                if (!DupeEngine.toggleMarked(g, f)) {
                    Haptics.reject(v);
                    Toast.makeText(this,
                            "One copy always stays — unmark another "
                                    + "file first.",
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                Haptics.tap(v);
                refreshGroups();
                updateActionBar();
            });
            UiAnim.pressable(row);
            c.addView(row);
        }
    }

    private void updateActionBar() {
        if (actionBar == null) return;
        int marked = 0;
        long bytes = 0;
        for (DupeEngine.Group g : groups) {
            marked += g.markedCount();
            bytes += g.markedBytes();
        }
        boolean show = currentTab == 1 && marked > 0;
        actionBar.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            actionText.setText(marked
                    + (marked == 1 ? " extra copy" : " extra copies")
                    + " marked \u00B7 " + fmtSize(bytes));
        }
        if (removeButton != null) {
            boolean busy = RemovalState.get().running;
            removeButton.setEnabled(!busy);
            removeButton.setAlpha(busy ? 0.45f : 1f);
        }
    }

    // ------------------------------------------------------------ removal

    private void confirmRemoval() {
        if (RemovalState.get().running) return;
        List<DupeEngine.FileItem> marked = new ArrayList<>();
        java.util.Map<String, DupeEngine.FileItem> survivors =
                new java.util.HashMap<>();
        long bytes = 0;
        int exact = 0;
        for (DupeEngine.Group g : groups) {
            DupeEngine.FileItem survivor = null;
            for (DupeEngine.FileItem f : g.files) {
                if (!f.marked) { survivor = f; break; }
            }
            // Defensive: a group with every copy marked must
            // never reach removal (the engine prevents it).
            if (survivor == null) continue;
            for (DupeEngine.FileItem f : g.files) {
                if (f.marked) {
                    marked.add(f);
                    survivors.put(f.uriString, survivor);
                    bytes += f.size;
                    if (g.kind == DupeEngine.Kind.EXACT
                            && g.fileIsExact(f)) exact++;
                }
            }
        }
        if (marked.isEmpty()) return;

        StringBuilder msg = new StringBuilder();
        msg.append(marked.size())
                .append(marked.size() == 1 ? " file" : " files")
                .append(" will be removed, freeing ")
                .append(fmtSize(bytes)).append(".\n\n");
        msg.append(exact).append(" verified identical to the copy "
                + "that stays");
        if (exact < marked.size()) {
            msg.append(", ").append(marked.size() - exact)
                    .append(" you marked yourself outside the "
                            + "exact-copy groups \u2014 check "
                            + "those if unsure");
        }
        msg.append(".\n\nOne copy in every group stays. ");
        if (prefs.getBoolean("renameKeeperClean", true)) {
            msg.append("Kept copies are renamed to their clean "
                    + "name (\u201CExample(2).mp3\u201D becomes "
                    + "\u201CExample.mp3\u201D) when that name "
                    + "is free. ");
        }
        boolean anyPath = false;
        for (DupeEngine.FileItem f : marked) {
            if (f.fromPath) anyPath = true;
        }
        if (anyPath) {
            msg.append("Shizuku/Root mode deletes permanently "
                    + "\u2014 there is no trash in this mode, and "
                    + "removed files cannot be restored.");
        } else if (Build.VERSION.SDK_INT >= 30) {
            msg.append("Files go to the system trash first, so "
                    + "you can restore them from your gallery or "
                    + "files app for a while.");
        } else {
            msg.append("On this Android version removal is "
                    + "permanent.");
        }

        cardBuilder()
                .setTitle("Remove extra copies?")
                .setMessage(msg.toString())
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove", (d, w) -> doRemoval(marked, survivors))
                .show();
    }

    /**
     * Mode for deleting/renaming these files: path-based
     * files need the mode that scanned them, whatever mode
     * is selected in Settings now.
     */
    private PrivShell.Mode removalMode(
            List<DupeEngine.FileItem> items) {
        for (DupeEngine.FileItem f : items) {
            if (f.fromPath) {
                PrivShell.Mode scannedMode = ScanState.get().scanMode;
                return scannedMode != PrivShell.Mode.NORMAL
                        ? scannedMode : scanMode();
            }
        }
        return scanMode();
    }

    private void doRemoval(List<DupeEngine.FileItem> marked,
            java.util.Map<String, DupeEngine.FileItem> survivors) {
        RemovalState state = RemovalState.get();
        if (state.running || marked.isEmpty()) return;
        state.beginRemoval(marked, removalMode(marked), survivors);
        showProgressSheet();
        updateProgressSheet(true);
        updateActionBar();
        startRemovalService(RemovalService.ACTION_REMOVE);
    }

    private void startRemovalService(String action) {
        Intent i = new Intent(this, RemovalService.class);
        i.setAction(action);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(i);
            } else {
                startService(i);
            }
        } catch (Exception e) {
            Toast.makeText(this,
                    "Could not start. Try again.",
                    Toast.LENGTH_LONG).show();
        }
    }

    private final RemovalState.Listener removalListener =
            new RemovalState.Listener() {
                @Override
                public void onRemovalProgress() {
                    runOnUiThread(() -> updateProgressSheet(false));
                }

                @Override
                public void onRemovalStageDone(
                        RemovalState.Stage stage) {
                    runOnUiThread(
                            () -> handleRemovalStageDone(stage));
                }
            };

    /** A service stage ended; drive the next step. */
    private void handleRemovalStageDone(RemovalState.Stage stage) {
        RemovalState state = RemovalState.get();
        if (!state.running) return;
        if (stage == RemovalState.Stage.RENAMING) {
            finishRenames();
            return;
        }
        // Removal stage done. Android 11+ media still needs the
        // one system trash/delete consent, unless cancelled.
        List<Uri> media = new ArrayList<>();
        for (DupeEngine.FileItem f : state.marked) {
            if (!f.fromPath && !f.fromSaf
                    && state.verifiedMedia.contains(f.uriString)) {
                media.add(Uri.parse(f.uriString));
            }
        }
        if (Build.VERSION.SDK_INT >= 30 && !media.isEmpty()) {
            if (state.cancelRequested) {
                state.cancelledCount += media.size();
                state.done = state.total;
                finishRemoval(false);
            } else {
                launchMediaConsent(media);
            }
        } else {
            finishRemoval(false);
        }
    }

    private void launchMediaConsent(List<Uri> media) {
        RemovalState state = RemovalState.get();
        state.stage = RemovalState.Stage.WAITING_MEDIA_CONSENT;
        state.phase = "Waiting for your approval\u2026";
        state.indeterminate = true;
        showProgressSheet();
        updateProgressSheet(true);
        startRemovalService(RemovalService.ACTION_WAITING);
        try {
            PendingIntent pi = MediaStore.createTrashRequest(
                    getContentResolver(), media, true);
            startIntentSenderForResult(pi.getIntentSender(),
                    REQ_TRASH, null, 0, 0, 0);
            return;
        } catch (Exception ignored) {
            // Fall through to the delete request below.
        }
        try {
            PendingIntent pi = MediaStore.createDeleteRequest(
                    getContentResolver(), media);
            startIntentSenderForResult(pi.getIntentSender(),
                    REQ_DELETE, null, 0, 0, 0);
        } catch (Exception e) {
            int n = media.size();
            state.failedCount += n;
            state.done = state.total;
            finishRemoval(false);
        }
    }

    // -------------------------------------------------- progress sheet

    private void showProgressSheet() {
        progressSheetDismissed = false;
        if (progressDialog != null && progressDialog.isShowing()) {
            return;
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(20), dp(22), dp(16));
        // v0.17: the counts scroll inside a capped area and
        // Cancel stays pinned under it, always visible and
        // tappable even on a short screen or large fonts.
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        progressPhase = text("Removing\u2026", 19, true,
                color(R.attr.appInk));
        content.addView(progressPhase);
        progressCount = text("", 15, false,
                color(R.attr.appInkSoft));
        progressCount.setPadding(0, dp(6), 0, 0);
        content.addView(progressCount);
        progressFreed = text("", 15, true, color(R.attr.appGood));
        progressFreed.setPadding(0, dp(2), 0, dp(14));
        content.addView(progressFreed);
        progressBar = new ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(1000);
        progressBar.setProgressTintList(
                android.content.res.ColorStateList.valueOf(
                        color(R.attr.appAccent)));
        content.addView(progressBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(8)));
        TextView hint = text("You can switch to other apps \u2014 "
                + "progress stays in the notification.",
                13, false, color(R.attr.appInkSoft));
        hint.setPadding(0, dp(12), 0, dp(14));
        content.addView(hint);
        box.addView(dialogScroll(content));
        progressCancel = pillButton("Cancel", color(R.attr.appError),
                color(R.attr.appSegTrack));
        progressCancel.setGravity(Gravity.CENTER);
        progressCancel.setOnClickListener(v -> {
            RemovalState state = RemovalState.get();
            if (state.stage == RemovalState.Stage.REMOVING
                    || state.stage == RemovalState.Stage.RENAMING) {
                state.cancelRequested = true;
                state.phase = "Stopping\u2026";
                updateProgressSheet(true);
            }
        });
        box.addView(progressCancel);
        progressDialog = new AlertDialog.Builder(this)
                .setView(box)
                // Back dismisses the sheet (v0.16) — the
                // job itself keeps going in the service,
                // progress in the notification, exactly as
                // the hint line says. Touching outside does
                // not dismiss: that is too easy to do by
                // accident while reading the counts.
                .setCancelable(true)
                .setOnCancelListener(d -> {
                    progressSheetDismissed = true;
                    Toast.makeText(this,
                            "Still working \u2014 progress "
                                    + "stays in the notification.",
                            Toast.LENGTH_SHORT).show();
                })
                .create();
        progressDialog.setCanceledOnTouchOutside(false);
        progressDialog.show();
    }

    private void updateProgressSheet(boolean force) {
        RemovalState state = RemovalState.get();
        if (!state.running) return;
        long now = System.currentTimeMillis();
        if (!force && now - lastSheetUpdateAt < 120
                && state.done < state.total) {
            return;
        }
        lastSheetUpdateAt = now;
        if (!progressSheetDismissed
                && (progressDialog == null
                        || !progressDialog.isShowing())) {
            showProgressSheet();
        }
        if (progressSheetDismissed) return;
        if (progressPhase == null) return;
        progressPhase.setText(state.phase);
        boolean renaming = state.stage == RemovalState.Stage.RENAMING
                || state.stage
                == RemovalState.Stage.WAITING_RENAME_CONSENT;
        progressCount.setText((renaming ? "Renaming " : "Removing ")
                + state.done + " of " + state.total
                + (state.total == 1 ? " file" : " files"));
        if (state.stage == RemovalState.Stage.REMOVING
                || state.renameFromRemoval) {
            progressFreed.setVisibility(View.VISIBLE);
            progressFreed.setText(fmtSize(state.freedBytes)
                    + " freed so far");
        } else {
            progressFreed.setVisibility(View.GONE);
        }
        progressBar.setIndeterminate(state.indeterminate
                || state.total <= 0);
        if (state.total > 0) {
            progressBar.setProgress((int) (1000L
                    * Math.min(state.done, state.total)
                    / state.total));
        }
        boolean cancellable =
                (state.stage == RemovalState.Stage.REMOVING
                        || state.stage == RemovalState.Stage.RENAMING)
                        && !state.cancelRequested;
        progressCancel.setVisibility(
                cancellable ? View.VISIBLE : View.GONE);
    }

    private void dismissProgressSheet() {
        progressSheetDismissed = false;
        if (progressDialog != null) {
            try {
                progressDialog.dismiss();
            } catch (Exception ignored) {
            }
            progressDialog = null;
        }
    }

    /** End the whole job: summary notification + sheet down. */
    private void completeRemovalJob(String title, String summary) {
        dismissProgressSheet();
        Intent i = new Intent(this, RemovalService.class);
        i.setAction(RemovalService.ACTION_FINISH);
        i.putExtra(RemovalService.EXTRA_TITLE, title);
        i.putExtra(RemovalService.EXTRA_TEXT, summary);
        try {
            startService(i);
        } catch (Exception ignored) {
            RemovalState state = RemovalState.get();
            state.running = false;
            state.stage = RemovalState.Stage.DONE;
        }
        updateActionBar();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode,
                                    Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_FOLDER && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            Uri tree = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(tree,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (Exception ignored) {
            }
            List<Uri> trees = safTrees();
            if (!trees.contains(tree)) {
                trees.add(tree);
                saveSafTrees(trees);
            }
            refreshFolderList();
            Toast.makeText(this, "Folder added to the scan.",
                    Toast.LENGTH_SHORT).show();
        } else if (requestCode == REQ_WRITE) {
            RemovalState state = RemovalState.get();
            if (resultCode == RESULT_OK) {
                applyRenames();
            } else {
                int n = state.renameItems.size();
                boolean fromRemoval = state.renameFromRemoval;
                String summary = fromRemoval
                        ? state.removalMsg
                        + " Kept copies left with their "
                        + "numbered names (renaming cancelled)."
                        : "Renaming cancelled \u2014 " + n
                        + " files left as they are.";
                Toast.makeText(this, summary,
                        Toast.LENGTH_LONG).show();
                completeRemovalJob(fromRemoval
                        ? "Removal done" : "Renaming cancelled",
                        summary);
                regroupInBackground(() -> {
                    if (currentTab == 1 || currentTab == 2) {
                        showTab(currentTab);
                    }
                    updateActionBar();
                });
            }
        } else if (requestCode == REQ_TRASH
                || requestCode == REQ_DELETE) {
            RemovalState state = RemovalState.get();
            int mediaCount = state.verifiedMedia.size();
            if (resultCode == RESULT_OK) {
                // The system removed/trashed the whole batch.
                for (DupeEngine.FileItem f : state.marked) {
                    if (!f.fromSaf && !f.fromPath
                            && state.verifiedMedia.contains(f.uriString)
                            && state.removedUris.add(f.uriString)) {
                        state.removedCount++;
                        state.freedBytes += f.size;
                    }
                }
                state.done = state.total;
                finishRemoval(requestCode == REQ_TRASH);
            } else {
                state.failedCount += mediaCount;
                state.done = state.total;
                finishRemoval(false);
            }
        }
    }

    /**
     * Removal stage(s) are done; counts and freed bytes in
     * RemovalState are the truth, including partial results
     * after a cancel. Removed files always leave the results
     * and the rest regroups — never stale copies on screen.
     */
    private void finishRemoval(boolean trashed) {
        RemovalState state = RemovalState.get();
        state.trashed = trashed;
        state.phase = "Finishing\u2026";
        state.indeterminate = true;
        updateProgressSheet(true);
        int removed = state.removedCount;
        int failed = state.failedCount;
        int cancelled = state.cancelledCount;
        long freed = state.freedBytes;
        boolean renameKeepers =
                prefs.getBoolean("renameKeeperClean", true);

        if (removed > 0) {
            long lifetime = prefs.getLong("lifetimeFreed", 0) + freed;
            String entry = System.currentTimeMillis() + "|" + removed
                    + "|" + freed
                    + "|" + (trashed ? "trash" : "deleted");
            String hist = prefs.getString("history", "");
            prefs.edit()
                    .putLong("lifetimeFreed", lifetime)
                    .putString("history", entry + "\n"
                            + (hist == null ? "" : hist))
                    .apply();
        }

        StringBuilder msg = new StringBuilder();
        if (removed == 0 && failed > 0 && cancelled == 0) {
            msg.append("Nothing was removed. The system did not "
                    + "allow it, or the request was cancelled.");
        } else {
            msg.append(removed)
                    .append(removed == 1 ? " file" : " files")
                    .append(trashed ? " moved to trash" : " removed")
                    .append(", ").append(fmtSize(freed))
                    .append(" freed.");
            if (failed > 0) {
                msg.append(" ").append(failed)
                        .append(" could not be removed.");
            }
            if (cancelled > 0) {
                msg.append(" Stopped early: ").append(cancelled)
                        .append(cancelled == 1
                                ? " file was" : " files were")
                        .append(" not attempted.");
            }
        }

        // Plan kept-copy renames while groups/scanned still
        // describe the pre-removal state. Only a fully
        // successful removal earns renames (existing safety).
        java.util.Set<String> gone =
                new java.util.HashSet<>(state.removedUris);
        DupeEngine.RenamePlan plan = new DupeEngine.RenamePlan();
        if (removed > 0 && failed == 0 && cancelled == 0
                && renameKeepers) {
            plan = DupeEngine.planKeeperRenames(groups, gone, scanned);
        }
        if (removed > 0) {
            List<DupeEngine.FileItem> left = new ArrayList<>();
            for (DupeEngine.FileItem f : scanned) {
                if (!gone.contains(f.uriString)) left.add(f);
            }
            scanned = left;
            publishResults();
        }

        if (!plan.toRename.isEmpty()) {
            java.util.Map<String, String> targets =
                    new java.util.HashMap<>();
            for (DupeEngine.FileItem f : plan.toRename) {
                targets.put(f.uriString,
                        NameNormalizer.fullCleanName(f.name));
            }
            state.beginRenames(plan.toRename, targets,
                    plan.skippedCollision, true, msg.toString());
            showProgressSheet();
            updateProgressSheet(true);
            startRenames();
            return;
        }
        if (plan.skippedCollision > 0) {
            msg.append(" ").append(plan.skippedCollision)
                    .append(plan.skippedCollision == 1
                            ? " kept copy kept its numbered name"
                            : " kept copies kept their numbered names")
                    .append(" because the clean name is still taken.");
        }
        if (renameKeepers && removed > 0
                && (failed > 0 || cancelled > 0)) {
            msg.append(" Kept copies were not renamed because "
                    + "the removal did not finish cleanly.");
        }
        String summary = msg.toString();
        Toast.makeText(this, summary, Toast.LENGTH_LONG).show();
        completeRemovalJob(cancelled > 0
                ? "Removal stopped" : "Removal done", summary);
        regroupInBackground(() -> {
            if (currentTab == 1) showTab(1);
            updateActionBar();
        });
    }

    // ------------------------------------------------------------ history (in Settings)

    private void refreshHistory() {
        if (historyHost == null) return;
        historyHost.removeAllViews();
        String hist = prefs.getString("history", "");
        if (hist == null || hist.trim().isEmpty()) {
            LinearLayout c = card();
            c.addView(text("Nothing removed yet", 17, true,
                    color(R.attr.appInk)));
            c.addView(text("Clean-ups you finish will be listed "
                    + "here.", 14, false, color(R.attr.appInkSoft)));
            historyHost.addView(c);
            return;
        }
        LinearLayout c = card();
        boolean first = true;
        for (String line : hist.split("\n")) {
            String[] p = line.split("\\|");
            if (p.length < 4) continue;
            if (!first) c.addView(divider());
            first = false;
            long when = 0, freed = 0;
            int count = 0;
            try {
                when = Long.parseLong(p[0]);
                count = Integer.parseInt(p[1]);
                freed = Long.parseLong(p[2]);
            } catch (NumberFormatException ignored) {
            }
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.addView(text(count + (count == 1 ? " file" : " files")
                            + ("trash".equals(p[3])
                            ? " moved to trash" : " removed"),
                    15, false, color(R.attr.appInk)));
            texts.addView(text(fmtDate(when), 12, false,
                    color(R.attr.appInkSoft)));
            row.addView(texts, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (freed > 0) {
                row.addView(text(fmtSize(freed), 15, true,
                        color(R.attr.appGood)));
            }
            c.addView(row);
        }
        historyHost.addView(c);
    }

    // ------------------------------------------------------------ Settings tab

    /**
     * Scan mode card: Normal (default) / Shizuku / Root, with
     * live status, honest copy about what privileged mode does
     * and does not speed up, and short setup guides.
     */
    private View buildScanModeCard() {
        LinearLayout card = card();
        card.addView(text("Scan mode", 17, true, color(R.attr.appInk)));
        card.addView(text(
                "Normal mode is already fast for music, photos, "
                        + "videos and downloads. Shizuku or Root "
                        + "mode scans all of shared storage "
                        + "directly \u2014 documents and other files "
                        + "outside Downloads are found without "
                        + "picking folders \u2014 and deletes or "
                        + "renames without consent dialogs. It does "
                        + "not make checking file contents faster, "
                        + "and deletion in these modes is permanent "
                        + "(no trash).",
                13, false, color(R.attr.appInkSoft)));

        String[] titles = {"Normal", "Shizuku", "Root"};
        String[] subs = {
                "Recommended for most phones. No extra setup.",
                "Needs the Shizuku app running. No root needed.",
                "Needs a rooted phone."};
        int cur = prefs.getInt("scanMode", 0);
        for (int i = 0; i < titles.length; i++) {
            final int modeIdx = i;
            card.addView(divider());
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView circle = text(i == cur ? "\u2713" : "",
                    15, true, 0xFFFFFFFF);
            circle.setGravity(Gravity.CENTER);
            android.graphics.drawable.GradientDrawable cd =
                    new android.graphics.drawable.GradientDrawable();
            cd.setShape(
                    android.graphics.drawable.GradientDrawable.OVAL);
            cd.setColor(i == cur ? color(R.attr.appAccent)
                    : color(R.attr.appSegTrack));
            if (i != cur) cd.setStroke(dp(1), color(R.attr.appLine));
            circle.setBackground(cd);
            row.addView(circle, new LinearLayout.LayoutParams(
                    dp(28), dp(28)));
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(dp(12), 0, 0, 0);
            texts.addView(text(titles[i], 16, i == cur,
                    color(R.attr.appInk)));
            texts.addView(text(subs[i], 13, false,
                    color(R.attr.appInkSoft)));
            if (i == 1) {
                shizukuStatusText = text("Checking\u2026", 13,
                        true, color(R.attr.appAccent));
                texts.addView(shizukuStatusText);
            }
            if (i == 2) {
                rootStatusText = text("Checking\u2026", 13,
                        true, color(R.attr.appAccent));
                texts.addView(rootStatusText);
            }
            row.addView(texts, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.setOnClickListener(v -> {
                if (prefs.getInt("scanMode", 0) == modeIdx) return;
                // Changing scan mode must never clear existing
                // results — it only affects the next scan.
                prefs.edit().putInt("scanMode", modeIdx).apply();
                showTab(3);
            });
            UiAnim.pressable(row);
            card.addView(row);
        }

        card.addView(divider());
        card.addView(switchRow(
                "Include app data folders",
                "Shizuku/Root only: also scan Android/data and "
                        + "Android/obb. Off by default \u2014 those "
                        + "folders belong to other apps.",
                prefs.getBoolean("includeAppData", false),
                v -> prefs.edit()
                        .putBoolean("includeAppData", v).apply()));

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setPadding(0, dp(12), 0, 0);
        shizukuActionText = text("", 14, true,
                color(R.attr.appAccent));
        shizukuActionText.setPadding(0, dp(6), dp(18), dp(6));
        shizukuActionText.setOnClickListener(
                v -> onShizukuAction());
        UiAnim.pressable(shizukuActionText);
        btns.addView(shizukuActionText);
        TextView rootCheck = text("Check root", 14, true,
                color(R.attr.appAccent));
        rootCheck.setPadding(0, dp(6), dp(18), dp(6));
        rootCheck.setOnClickListener(v -> {
            if (rootStatusText != null) {
                rootStatusText.setText("Checking\u2026");
            }
            bg.execute(() -> {
                PrivShell.detectRoot(prefs);
                runOnUiThread(this::refreshScanModeStatus);
            });
        });
        UiAnim.pressable(rootCheck);
        btns.addView(rootCheck);
        card.addView(btns);

        LinearLayout guides = new LinearLayout(this);
        guides.setOrientation(LinearLayout.HORIZONTAL);
        TextView g1 = text("Shizuku guide", 14, true,
                color(R.attr.appAccent));
        g1.setPadding(0, dp(6), dp(18), dp(6));
        g1.setOnClickListener(v -> showModeGuide(true));
        UiAnim.pressable(g1);
        guides.addView(g1);
        TextView g2 = text("Root guide", 14, true,
                color(R.attr.appAccent));
        g2.setPadding(0, dp(6), dp(18), dp(6));
        g2.setOnClickListener(v -> showModeGuide(false));
        UiAnim.pressable(g2);
        guides.addView(g2);
        card.addView(guides);

        // Diagnostics: last privileged probe/walk result, so a
        // failed Root/Shizuku scan can be screenshotted instead
        // of guessed at.
        card.addView(divider());
        card.addView(text("Last Root/Shizuku check", 13, true,
                color(R.attr.appInk)));
        privDiagText = text("", 12, false,
                color(R.attr.appInkSoft));
        privDiagText.setTextIsSelectable(true);
        card.addView(privDiagText);

        refreshScanModeStatus();
        return card;
    }

    private void refreshScanModeStatus() {
        bg.execute(() -> {
            PrivShell.ShizukuStatus st =
                    PrivShell.shizukuStatus(this);
            Boolean root = PrivShell.rootKnown(prefs);
            runOnUiThread(() -> {
                if (shizukuStatusText != null) {
                    String t;
                    switch (st) {
                        case NOT_INSTALLED:
                            t = "Shizuku app is not installed";
                            break;
                        case NOT_RUNNING:
                            t = "Shizuku is installed but not running";
                            break;
                        case NEEDS_PERMISSION:
                            t = "Shizuku needs your permission";
                            break;
                        default:
                            t = "Ready";
                    }
                    shizukuStatusText.setText(t);
                }
                if (shizukuActionText != null) {
                    shizukuActionText.setVisibility(
                            st == PrivShell.ShizukuStatus.READY
                                    || st == PrivShell.ShizukuStatus
                                            .NOT_INSTALLED
                                    ? View.GONE : View.VISIBLE);
                    shizukuActionText.setText(
                            st == PrivShell.ShizukuStatus.READY
                                    ? ""
                                    : st == PrivShell.ShizukuStatus
                                            .NEEDS_PERMISSION
                                    ? "Allow Shizuku"
                                    : st == PrivShell.ShizukuStatus
                                            .NOT_RUNNING
                                    ? "Open Shizuku" : "");
                }
                if (rootStatusText != null) {
                    rootStatusText.setText(root == null
                            ? "Not checked yet"
                            : root ? "Ready" : "Not available");
                }
                if (privDiagText != null) {
                    String d = prefs.getString("privDiag", "");
                    privDiagText.setText(d == null || d.isEmpty()
                            ? "No Root/Shizuku scan yet."
                            : d);
                }
            });
        });
    }

    private void onShizukuAction() {
        bg.execute(() -> {
            PrivShell.ShizukuStatus st =
                    PrivShell.shizukuStatus(this);
            runOnUiThread(() -> {
                if (st == PrivShell.ShizukuStatus.NEEDS_PERMISSION) {
                    try {
                        rikka.shizuku.Shizuku.requestPermission(47);
                    } catch (Exception ignored) {
                    }
                    // The permission dialog is Shizuku's own;
                    // re-check shortly after.
                    new android.os.Handler(
                            android.os.Looper.getMainLooper())
                            .postDelayed(
                                    this::refreshScanModeStatus, 1500);
                } else if (st
                        == PrivShell.ShizukuStatus.NOT_RUNNING) {
                    try {
                        Intent i = getPackageManager()
                                .getLaunchIntentForPackage(
                                        PrivShell.SHIZUKU_PACKAGE);
                        if (i != null) startActivity(i);
                    } catch (Exception ignored) {
                    }
                }
            });
        });
    }

    private void showModeGuide(boolean shizuku) {
        String title = shizuku ? "Using Shizuku mode" : "Using Root mode";
        String msg = shizuku
                ? "1. Install the free Shizuku app.\n\n"
                + "2. Open Shizuku and start it. On Android 11+ "
                + "it can start through Wireless debugging "
                + "without a computer; follow the steps inside "
                + "the Shizuku app.\n\n"
                + "3. Come back here, choose Shizuku mode, and "
                + "tap \u201CAllow Shizuku\u201D when it appears.\n\n"
                + "Shizuku must be started again after every "
                + "phone restart. If it is not running when you "
                + "scan, Dupe by CJVFX falls back to a Normal scan "
                + "and tells you."
                : "Root mode works only on a rooted phone "
                + "(for example with Magisk).\n\n"
                + "1. Choose Root mode here.\n\n"
                + "2. Tap \u201CCheck root\u201D and allow the "
                + "root prompt from your root app.\n\n"
                + "If root is not granted when you scan, "
                + "Dupe by CJVFX falls back to a Normal scan and "
                + "tells you. Deletion in Root mode is "
                + "permanent \u2014 there is no trash.";
        cardBuilder()
                .setTitle(title)
                .setMessage(msg)
                .setPositiveButton("Got it", null)
                .show();
    }

    private View buildSettingsPage() {
        LinearLayout content = new LinearLayout(this);
        content.addView(text("Settings", 26, true, color(R.attr.appInk)));
        content.addView(text("Help first. The rest is optional.", 13, false, color(R.attr.appInkSoft)));

        TextView helpBtn = pillButton("Help", 0xFFFFFFFF,
                color(R.attr.appAccent));
        LinearLayout.LayoutParams hbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        hbLp.topMargin = dp(14);
        helpBtn.setLayoutParams(hbLp);
        helpBtn.setPadding(dp(18), dp(12), dp(18), dp(12));
        helpBtn.setOnClickListener(v -> showGuide(false));
        content.addView(helpBtn);

        TextView reportBtn = pillButton("Report a problem",
                color(R.attr.appAccent),
                color(R.attr.appAccentSoft));
        LinearLayout.LayoutParams rbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        rbLp.topMargin = dp(10);
        reportBtn.setLayoutParams(rbLp);
        reportBtn.setPadding(dp(18), dp(12), dp(18), dp(12));
        reportBtn.setOnClickListener(v -> startActivity(
                new Intent(this, ReportActivity.class)));
        content.addView(reportBtn);
        TextView reportNote = text("Found a bug, or have a "
                + "suggestion? Write it here and send it by "
                + "email \u2014 nothing leaves your phone "
                + "until you press Send in your email app.",
                13, false, color(R.attr.appInkSoft));
        reportNote.setPadding(dp(4), dp(8), dp(4), 0);
        content.addView(reportNote);

        LinearLayout appearance = card();
        appearance.addView(text("Appearance", 17, true,
                color(R.attr.appInk)));
        LinearLayout seg = new LinearLayout(this);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        seg.setBackgroundResource(R.drawable.seg_track);
        seg.setPadding(dp(3), dp(3), dp(3), dp(3));
        LinearLayout.LayoutParams segLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        segLp.topMargin = dp(12);
        seg.setLayoutParams(segLp);
        String[] modes = {"Automatic", "Light", "Dark"};
        int cur = prefs.getInt("themeMode", 0);
        for (int i = 0; i < 3; i++) {
            final int mode = i;
            TextView cell = text(modes[i], 14, i == cur,
                    i == cur ? color(R.attr.appInk)
                            : color(R.attr.appInkSoft));
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(0, dp(8), 0, dp(8));
            if (i == cur) {
                cell.setBackgroundResource(R.drawable.seg_selected);
            }
            cell.setOnClickListener(v -> {
                prefs.edit().putInt("themeMode", mode).apply();
                recreate();
            });
            UiAnim.pressable(cell);
            seg.addView(cell, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        appearance.addView(seg);
        appearance.addView(divider());
        appearance.addView(text("Accent colour", 16, false,
                color(R.attr.appInk)));
        LinearLayout swatches = new LinearLayout(this);
        swatches.setOrientation(LinearLayout.HORIZONTAL);
        swatches.setPadding(0, dp(10), 0, dp(4));
        int curAccent = AccentThemes.normalize(
                prefs.getInt("accentTheme", 0));
        for (int i = 0; i < AccentThemes.NAMES.length; i++) {
            final int accentIdx = i;
            TextView dot = text(i == curAccent ? "\u2713" : "",
                    16, true, 0xFFFFFFFF);
            dot.setGravity(Gravity.CENTER);
            dot.setContentDescription(
                    AccentThemes.NAMES[i] + " accent");
            android.graphics.drawable.GradientDrawable gd =
                    new android.graphics.drawable
                            .GradientDrawable();
            gd.setShape(android.graphics.drawable
                    .GradientDrawable.OVAL);
            gd.setColor(AccentThemes.SWATCH[i]);
            if (i == curAccent) {
                gd.setStroke(dp(3), color(R.attr.appInk));
            }
            dot.setBackground(gd);
            LinearLayout.LayoutParams dotLp =
                    new LinearLayout.LayoutParams(dp(40), dp(40));
            dotLp.rightMargin = dp(12);
            dot.setLayoutParams(dotLp);
            dot.setOnClickListener(v -> {
                if (prefs.getInt("accentTheme", 0)
                        == accentIdx) return;
                prefs.edit().putInt("accentTheme", accentIdx)
                        .apply();
                recreate();
            });
            UiAnim.pressable(dot);
            swatches.addView(dot);
        }
        appearance.addView(swatches);
        appearance.addView(divider());
        appearance.addView(switchRow("Haptics",
                "Gentle taps when you mark files, change tabs "
                        + "or finish a scan.",
                prefs.getBoolean("haptics", true),
                v -> prefs.edit().putBoolean("haptics", v)
                        .apply()));
        appearance.addView(divider());
        appearance.addView(switchRow("Animations",
                "Smooth tab slides and button presses. Off "
                        + "makes everything instant.",
                prefs.getBoolean("animations", true),
                v -> {
                    prefs.edit().putBoolean("animations", v)
                            .apply();
                    UiAnim.userEnabled = v;
                }));
        collapsible(content, "Appearance", false).addView(appearance);

        collapsible(content, "Scan mode", false).addView(buildScanModeCard());

        LinearLayout matching = card();
        matching.addView(text("Matching", 17, true, color(R.attr.appInk)));
        matching.addView(switchRow(
                "Show more matches",
                "By default only identical files with the "
                        + "same name count as duplicates. Turn "
                        + "this on to also review same-name "
                        + "files with different contents and "
                        + "identical contents under different "
                        + "names. They are never marked for "
                        + "removal automatically.",
                prefs.getBoolean("showSameName", false),
                v -> {
                    prefs.edit().putBoolean("showSameName", v).apply();
                    if (hasScanned) {
                        if (v && !ScanState.get()
                                .hashedDifferentNames) {
                            Toast.makeText(this,
                                    "Same-name matches are shown "
                                            + "now. Scan again to "
                                            + "also include identical "
                                            + "contents under "
                                            + "different names.",
                                    Toast.LENGTH_LONG).show();
                        }
                        regroupInBackground(this::updateActionBar);
                    }
                }));
        matching.addView(divider());
        matching.addView(switchRow(
                "Similar photos (review only)",
                "Also group photos that look alike \u2014 "
                        + "burst shots and resized copies. "
                        + "Similar is not the same file, so "
                        + "nothing there is ever marked for "
                        + "you. Applies on the next scan, "
                        + "fully offline.",
                prefs.getBoolean("similarPhotos", false),
                v -> prefs.edit()
                        .putBoolean("similarPhotos", v)
                        .apply()));
        matching.addView(divider());
        matching.addView(switchRow(
                "Include hidden folders",
                "Folders whose name starts with a dot (like "
                        + "\u201C.aceself\u201D) hold app "
                        + "backups and are skipped by default. "
                        + "Turn this on to scan them too. "
                        + "Applies on the next scan.",
                prefs.getBoolean("includeHidden", false),
                v -> prefs.edit()
                        .putBoolean("includeHidden", v)
                        .apply()));
        collapsible(content, "Matching", false).addView(matching);

        LinearLayout auto = card();
        auto.addView(text("Scheduled scan", 17, true,
                color(R.attr.appInk)));
        auto.addView(text(
                "Dupe can scan on its own and notify you when "
                        + "duplicates are found. It only "
                        + "notifies \u2014 it never deletes or "
                        + "renames anything, and it works "
                        + "offline. You review everything in "
                        + "the app, as always.",
                13, false, color(R.attr.appInkSoft)));
        String[] schedLabels = {"Off", "Daily", "Weekly"};
        int curSched = ScheduleManager.currentPref(this);
        for (int i = 0; i < schedLabels.length; i++) {
            final int schedIdx = i;
            auto.addView(divider());
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView circle = text(i == curSched ? "\u2713" : "",
                    15, true, 0xFFFFFFFF);
            circle.setGravity(Gravity.CENTER);
            android.graphics.drawable.GradientDrawable cd =
                    new android.graphics.drawable
                            .GradientDrawable();
            cd.setShape(android.graphics.drawable
                    .GradientDrawable.OVAL);
            cd.setColor(i == curSched
                    ? color(R.attr.appAccent)
                    : color(R.attr.appSegTrack));
            if (i != curSched) {
                cd.setStroke(dp(1), color(R.attr.appLine));
            }
            circle.setBackground(cd);
            row.addView(circle, new LinearLayout.LayoutParams(
                    dp(28), dp(28)));
            TextView label = text(schedLabels[i], 16,
                    i == curSched, color(R.attr.appInk));
            label.setPadding(dp(12), 0, 0, 0);
            row.addView(label);
            row.setOnClickListener(v -> {
                Haptics.tick(v);
                prefs.edit().putInt("scheduleScan", schedIdx)
                        .apply();
                ScheduleManager.apply(this, schedIdx);
                if (schedIdx != SchedulePolicy.OFF
                        && Build.VERSION.SDK_INT >= 33
                        && checkSelfPermission(
                                Manifest.permission
                                        .POST_NOTIFICATIONS)
                                != PackageManager
                                        .PERMISSION_GRANTED) {
                    notifForSchedule = true;
                    requestPermissions(new String[]{
                            Manifest.permission
                                    .POST_NOTIFICATIONS},
                            REQ_NOTIF);
                }
                showTab(3);
            });
            UiAnim.pressable(row);
            auto.addView(row);
        }
        long lastSched = prefs.getLong("lastScheduledScanAt", 0);
        if (lastSched > 0) {
            TextView last = text("Last scheduled scan: "
                    + fmtDate(lastSched), 13, false,
                    color(R.attr.appInkSoft));
            last.setPadding(0, dp(10), 0, 0);
            auto.addView(last);
        }
        auto.addView(divider());
        auto.addView(text("Quick Settings tile", 16, false,
                color(R.attr.appInk)));
        auto.addView(text(
                "Add the \u201CScan duplicates\u201D tile to "
                        + "your pull-down panel to start a scan "
                        + "in one tap.",
                13, false, color(R.attr.appInkSoft)));
        if (Build.VERSION.SDK_INT >= 33) {
            TextView addTile = text("Add tile", 15, true,
                    color(R.attr.appAccent));
            addTile.setPadding(0, dp(10), 0, dp(2));
            addTile.setOnClickListener(v -> {
                try {
                    android.app.StatusBarManager sbm =
                            (android.app.StatusBarManager)
                                    getSystemService(
                                            STATUS_BAR_SERVICE);
                    if (sbm != null) {
                        sbm.requestAddTileService(
                                new android.content.ComponentName(
                                        this,
                                        ScanTileService.class),
                                "Scan duplicates",
                                android.graphics.drawable.Icon
                                        .createWithResource(this,
                                                R.drawable
                                                        .ic_tab_scan),
                                getMainExecutor(),
                                result -> { });
                    }
                } catch (Exception e) {
                    Toast.makeText(this,
                            "Add it from the pull-down "
                                    + "panel's edit button.",
                            Toast.LENGTH_LONG).show();
                }
            });
            UiAnim.pressable(addTile);
            auto.addView(addTile);
        }
        collapsible(content, "Scheduled scan", false).addView(auto);

        LinearLayout keeper = card();
        keeper.addView(text("Keep which copy?", 17, true,
                color(R.attr.appInk)));
        keeper.addView(text(
                "The copy suggested as \u201CKeep\u201D in every "
                        + "group. You can always tap \u201CKeep "
                        + "this\u201D on another file — groups you "
                        + "picked by hand are not changed here.",
                13, false, color(R.attr.appInkSoft)));
        String[] ruleTitles = {
                "Latest copy", "Cleanest name",
                "Newest file", "Largest file"};
        String[] ruleSubs = {
                "\u201CExample(2).mp3\u201D beats "
                        + "\u201CExample(1).mp3\u201D and "
                        + "\u201CExample.mp3\u201D.",
                "The plain name with no number or copy mark.",
                "The most recently modified file.",
                "The biggest file in the group."};
        int curRule = prefs.getInt("keeperRule", 0);
        for (int i = 0; i < ruleTitles.length; i++) {
            final int ruleIdx = i;
            keeper.addView(divider());
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView circle = text(i == curRule ? "\u2713" : "",
                    15, true, 0xFFFFFFFF);
            circle.setGravity(Gravity.CENTER);
            android.graphics.drawable.GradientDrawable cd =
                    new android.graphics.drawable.GradientDrawable();
            cd.setShape(
                    android.graphics.drawable.GradientDrawable.OVAL);
            cd.setColor(i == curRule ? color(R.attr.appAccent)
                    : color(R.attr.appSegTrack));
            if (i != curRule) {
                cd.setStroke(dp(1), color(R.attr.appLine));
            }
            circle.setBackground(cd);
            row.addView(circle, new LinearLayout.LayoutParams(
                    dp(28), dp(28)));
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(dp(12), 0, 0, 0);
            texts.addView(text(ruleTitles[i], 16, i == curRule,
                    color(R.attr.appInk)));
            texts.addView(text(ruleSubs[i], 13, false,
                    color(R.attr.appInkSoft)));
            row.addView(texts, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.setOnClickListener(v -> {
                if (prefs.getInt("keeperRule", 0) == ruleIdx) return;
                prefs.edit().putInt("keeperRule", ruleIdx).apply();
                resuggestKeepersInBackground();
                showTab(3);
            });
            UiAnim.pressable(row);
            keeper.addView(row);
        }
        keeper.addView(divider());
        keeper.addView(switchRow(
                "Rename kept copy to clean name",
                "After extra copies are removed, the kept file "
                        + "is renamed without its number: "
                        + "\u201CExample(2).mp3\u201D becomes "
                        + "\u201CExample.mp3\u201D, when that name "
                        + "is free.",
                prefs.getBoolean("renameKeeperClean", true),
                v -> prefs.edit()
                        .putBoolean("renameKeeperClean", v).apply()));
        collapsible(content, "Keep which copy?", false).addView(keeper);


        LinearLayout about = card();
        about.addView(text("About", 17, true, color(R.attr.appInk)));
        about.addView(text("Dupe by CJVFX "
                        + UpdateChecker.ownVersionName(this) + "\n"
                        + "Made by Carl Justine Dagohoy / CJVFX\n\n"
                        + "Free and lightweight, made for every phone. "
                        + "No account, no tracking \u2014 "
                        + "scanning happens on your phone only.\n\n"
                        + WhatsNew.OFFLINE_LINE + ". "
                        + WhatsNew.OFFLINE_DETAIL,
                14, false, color(R.attr.appInkSoft)));
        TextView whatsNew = text("What's new", 15, true,
                color(R.attr.appAccent));
        whatsNew.setPadding(0, dp(14), 0, dp(2));
        whatsNew.setOnClickListener(v -> showWhatsNew());
        UiAnim.pressable(whatsNew);
        about.addView(whatsNew);
        if (CrashReporter.hasReport(this)) {
            TextView copyCrash = text("Copy crash report",
                    15, true, color(R.attr.appAccent));
            copyCrash.setPadding(0, dp(12), 0, dp(2));
            copyCrash.setOnClickListener(v -> {
                if (CrashReporter.copyToClipboard(this)) {
                    Haptics.success(v);
                    Toast.makeText(this,
                            "Crash report copied. Paste it "
                                    + "into a message to share "
                                    + "it.",
                            Toast.LENGTH_LONG).show();
                }
            });
            UiAnim.pressable(copyCrash);
            about.addView(copyCrash);
            TextView clearCrash = text("Clear crash report",
                    15, true, color(R.attr.appError));
            clearCrash.setPadding(0, dp(8), 0, dp(2));
            clearCrash.setOnClickListener(v -> {
                CrashReporter.clear(this);
                showTab(3);
            });
            UiAnim.pressable(clearCrash);
            about.addView(clearCrash);
        }
        TextView checkUpdates = text("Check for updates", 15, true,
                color(R.attr.appAccent));
        checkUpdates.setPadding(0, dp(14), 0, dp(2));
        checkUpdates.setOnClickListener(v -> checkForUpdates());
        UiAnim.pressable(checkUpdates);
        about.addView(checkUpdates);
        collapsible(content, "About", false).addView(about);

        // Clean-up history lives here now that Clean names has
        // its own tab.
        TextView histTitle = text("History", 17, true,
                color(R.attr.appInk));
        histTitle.setPadding(0, dp(22), 0, 0);
        LinearLayout historyBox = collapsible(content, "History", false);
        LinearLayout total = card();
        total.addView(text("Space freed with Dupe by CJVFX", 14, false,
                color(R.attr.appInkSoft)));
        total.addView(text(fmtSize(prefs.getLong("lifetimeFreed", 0)),
                30, true, color(R.attr.appInk)));
        historyBox.addView(total);
        historyHost = new LinearLayout(this);
        historyHost.setOrientation(LinearLayout.VERTICAL);
        historyBox.addView(historyHost);
        refreshHistory();
        String hist = prefs.getString("history", "");
        if (hist != null && !hist.trim().isEmpty()) {
            TextView clear = text("Clear history", 15, true,
                    color(R.attr.appError));
            clear.setGravity(Gravity.CENTER);
            clear.setPadding(0, dp(18), 0, 0);
            clear.setOnClickListener(v -> {
                prefs.edit().remove("history").apply();
                showTab(3);
            });
            UiAnim.pressable(clear);
            historyBox.addView(clear);
        }

        return scrollPage(content);
    }

    // ------------------------------------------------------------ Clean tab

    /** A file whose name starts with a track/index number. */
    private static final class CleanCandidate {
        final DupeEngine.FileItem file;
        final String cleaned;
        final boolean collision;

        CleanCandidate(DupeEngine.FileItem f, String cleaned,
                       boolean collision) {
            this.file = f;
            this.cleaned = cleaned;
            this.collision = collision;
        }
    }

    private List<CleanCandidate> cleanCandidatesCached() {
        if (cleanCache == null || cleanCacheFor != scanned) {
            cleanCache = cleanCandidates();
            cleanCacheFor = scanned;
        }
        return cleanCache;
    }

    private List<CleanCandidate> cleanCandidates() {
        // Existing names per folder, for collision checks.
        java.util.Map<String, java.util.Set<String>> namesInFolder =
                new java.util.HashMap<>();
        for (DupeEngine.FileItem f : scanned) {
            java.util.Set<String> set = namesInFolder.get(f.folder);
            if (set == null) {
                set = new java.util.HashSet<>();
                namesInFolder.put(f.folder, set);
            }
            set.add(f.name.toLowerCase(Locale.ROOT));
        }
        List<CleanCandidate> out = new ArrayList<>();
        java.util.Set<String> claimedTargets = new java.util.HashSet<>();
        for (DupeEngine.FileItem f : scanned) {
            String cleaned = NameNormalizer.cleanedName(f.name);
            if (cleaned == null) continue;
            String targetKey = f.folder + "|"
                    + cleaned.toLowerCase(Locale.ROOT);
            boolean collision =
                    namesInFolder.get(f.folder).contains(
                            cleaned.toLowerCase(Locale.ROOT))
                            || claimedTargets.contains(targetKey);
            claimedTargets.add(targetKey);
            out.add(new CleanCandidate(f, cleaned, collision));
        }
        java.util.Collections.sort(out, (a, b) -> {
            int d = a.file.folder.compareToIgnoreCase(b.file.folder);
            return d != 0 ? d
                    : a.file.name.compareToIgnoreCase(b.file.name);
        });
        return out;
    }

    private View buildCleanPage() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(16), dp(16), 0);
        content.addView(text("Clean names", 26, true,
                color(R.attr.appInk)));
        content.addView(text("Removes the number at the start of a name.", 13, false, color(R.attr.appInkSoft)));

        if (!hasScanned) {
            LinearLayout c = card();
            c.addView(text("No scan yet", 17, true, color(R.attr.appInk)));
            c.addView(text("Tap Scan for duplicates first \u2014 "
                    + "files with numbers at the start of their "
                    + "names will be listed here for your review.",
                    14, false, color(R.attr.appInkSoft)));
            c.addView(scanCtaButton("Scan for duplicates"));
            content.addView(c);
            cleanAdapter = null;
            return content;
        }

        List<CleanCandidate> all = cleanCandidatesCached();
        if (all.isEmpty()) {
            LinearLayout c = card();
            c.addView(text("Good news \u2014 all names are clean",
                    17, true, color(R.attr.appInk)));
            c.addView(text("No scanned file starts with a track "
                    + "number, so there is nothing to rename.",
                    14, false, color(R.attr.appInkSoft)));
            c.addView(scanCtaButton("Scan again"));
            content.addView(c);
            cleanAdapter = null;
            return content;
        }

        // Default selection: everything without a collision.
        if (cleanSelected.isEmpty()) {
            for (CleanCandidate cc : all) {
                if (!cc.collision) cleanSelected.add(cc.file.uriString);
            }
        }

        // Folder filter chips, biggest folders first, capped so
        // hundreds of folders never slow the page down.
        java.util.Map<String, Integer> folderCounts =
                new java.util.HashMap<>();
        for (CleanCandidate cc : all) {
            Integer n = folderCounts.get(cc.file.folder);
            folderCounts.put(cc.file.folder, n == null ? 1 : n + 1);
        }
        List<String> folders = new ArrayList<>(folderCounts.keySet());
        java.util.Collections.sort(folders, (a, b) ->
                Integer.compare(folderCounts.get(b),
                        folderCounts.get(a)));
        if (folders.size() > 12) {
            folders = folders.subList(0, 12);
        }
        if (cleanFolderFilter != null
                && !folderCounts.containsKey(cleanFolderFilter)) {
            cleanFolderFilter = null;
        }
        if (folderCounts.size() > 1) {
            android.widget.HorizontalScrollView hsv =
                    new android.widget.HorizontalScrollView(this);
            hsv.setHorizontalScrollBarEnabled(false);
            LinearLayout chips = new LinearLayout(this);
            chips.setOrientation(LinearLayout.HORIZONTAL);
            chips.setPadding(0, dp(14), 0, dp(2));
            List<String> options = new ArrayList<>();
            options.add(null);
            options.addAll(folders);
            for (String folder : options) {
                boolean sel = folder == null
                        ? cleanFolderFilter == null
                        : folder.equals(cleanFolderFilter);
                TextView chipView = chip(
                        folder == null ? "All folders" : folder,
                        sel ? R.drawable.chip_same
                                : R.drawable.chip_weak,
                        sel ? R.attr.appAccent : R.attr.appInkSoft);
                LinearLayout.LayoutParams clp =
                        new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.rightMargin = dp(8);
                chipView.setLayoutParams(clp);
                chipView.setOnClickListener(v -> {
                    cleanFolderFilter = folder;
                    showTab(2);
                });
                UiAnim.pressable(chipView);
                chips.addView(chipView);
            }
            hsv.addView(chips);
            content.addView(hsv);
        }

        cleanShown = new ArrayList<>();
        for (CleanCandidate cc : all) {
            if (cleanFolderFilter == null
                    || cleanFolderFilter.equals(cc.file.folder)) {
                cleanShown.add(cc);
            }
        }

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.setPadding(0, dp(14), 0, 0);
        cleanCountText = text("", 14, false, color(R.attr.appInkSoft));
        controls.addView(cleanCountText, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView allBtn = text("Select all", 14, true,
                color(R.attr.appAccent));
        allBtn.setPadding(dp(8), dp(6), dp(8), dp(6));
        allBtn.setOnClickListener(v -> {
            for (CleanCandidate cc : cleanShown) {
                if (!cc.collision) cleanSelected.add(cc.file.uriString);
            }
            refreshCleanList();
        });
        UiAnim.pressable(allBtn);
        controls.addView(allBtn);
        TextView noneBtn = text("None", 14, true, color(R.attr.appAccent));
        noneBtn.setPadding(dp(8), dp(6), dp(2), dp(6));
        noneBtn.setOnClickListener(v -> {
            for (CleanCandidate cc : cleanShown) {
                cleanSelected.remove(cc.file.uriString);
            }
            refreshCleanList();
        });
        UiAnim.pressable(noneBtn);
        controls.addView(noneBtn);
        content.addView(controls);

        renameButton = pillButton("", 0xFFFFFFFF,
                color(R.attr.appAccent));
        renameButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        renameButton.setPadding(dp(18), dp(14), dp(18), dp(14));
        LinearLayout.LayoutParams rbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        rbLp.topMargin = dp(12);
        renameButton.setLayoutParams(rbLp);
        renameButton.setOnClickListener(
                v -> confirmRenames(cleanShown));
        content.addView(renameButton);

        // Recycled list: only visible rows exist as views.
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setCacheColorHint(0);
        list.setClipToPadding(false);
        list.setPadding(0, 0, 0, dp(190));
        list.setVerticalScrollBarEnabled(false);
        cleanAdapter = new BaseAdapter() {
            @Override public int getCount() {
                return cleanShown.size();
            }
            @Override public Object getItem(int pos) {
                return cleanShown.get(pos);
            }
            @Override public long getItemId(int pos) { return pos; }
            @Override
            public View getView(int pos, View convertView,
                                ViewGroup parent) {
                LinearLayout wrap;
                if (convertView instanceof LinearLayout) {
                    wrap = (LinearLayout) convertView;
                    wrap.removeAllViews();
                } else {
                    wrap = card();
                }
                wrap.addView(cleanRow(cleanShown.get(pos)));
                return wrap;
            }
        };
        list.setAdapter(cleanAdapter);
        content.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        updateCleanControls();
        return content;
    }

    private void updateCleanControls() {
        int selectedCount = 0;
        for (CleanCandidate cc : cleanShown) {
            if (cleanSelected.contains(cc.file.uriString)) {
                selectedCount++;
            }
        }
        if (cleanCountText != null) {
            cleanCountText.setText(selectedCount + " of "
                    + cleanShown.size() + " selected");
        }
        if (renameButton != null) {
            renameButton.setText("Rename " + selectedCount
                    + (selectedCount == 1 ? " file" : " files"));
            renameButton.setEnabled(selectedCount > 0);
            renameButton.setAlpha(selectedCount > 0 ? 1f : 0.45f);
        }
    }

    private void refreshCleanList() {
        updateCleanControls();
        if (cleanAdapter != null) {
            cleanAdapter.notifyDataSetChanged();
        }
    }

    private View cleanRow(CleanCandidate cc) {
        boolean selected = cleanSelected.contains(cc.file.uriString);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView circle = text(selected ? "\u2713" : "", 15, true,
                0xFFFFFFFF);
        circle.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable cd =
                new android.graphics.drawable.GradientDrawable();
        cd.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        cd.setColor(selected ? color(R.attr.appAccent)
                : color(R.attr.appSegTrack));
        if (!selected) cd.setStroke(dp(1), color(R.attr.appLine));
        circle.setBackground(cd);
        row.addView(circle, new LinearLayout.LayoutParams(dp(28), dp(28)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(12), 0, dp(4), 0);
        texts.addView(text(cc.file.name, 15, false,
                color(R.attr.appInkSoft)));
        texts.addView(text("\u2192 " + cc.cleaned, 15, true,
                color(R.attr.appInk)));
        String meta = FileKind.badge(cc.file.name) + " \u00B7 "
                + cc.file.folder + " \u00B7 "
                + fmtSize(cc.file.size);
        texts.addView(text(meta, 12, false, color(R.attr.appInkSoft)));
        if (cc.collision) {
            TextView warn = text(
                    "A file with the cleaned name already exists "
                            + "here — likely a duplicate. Skipped.",
                    12, true, color(R.attr.appWarnInk));
            warn.setPadding(0, dp(3), 0, 0);
            texts.addView(warn);
            TextView open = text("Open Duplicates", 13, true,
                    color(R.attr.appAccent));
            open.setPadding(0, dp(4), 0, dp(2));
            open.setOnClickListener(v -> showTab(1));
            UiAnim.pressable(open);
            texts.addView(open);
        }
        row.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        row.setAlpha(cc.collision ? 0.75f : 1f);
        row.setOnClickListener(v -> {
            if (cc.collision) {
                Toast.makeText(this,
                        "Skipped: the cleaned name already exists "
                                + "in this folder.",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            if (selected) cleanSelected.remove(cc.file.uriString);
            else cleanSelected.add(cc.file.uriString);
            refreshCleanList();
        });
        UiAnim.pressable(row);
        return row;
    }

    private void confirmRenames(List<CleanCandidate> shown) {
        List<DupeEngine.FileItem> toRename = new ArrayList<>();
        int skipped = 0;
        for (CleanCandidate cc : shown) {
            if (cc.collision) {
                skipped++;
            } else if (cleanSelected.contains(cc.file.uriString)) {
                toRename.add(cc.file);
            }
        }
        if (toRename.isEmpty() || RemovalState.get().running) return;
        final int skippedFinal = skipped;

        String msg = toRename.size()
                + (toRename.size() == 1 ? " file" : " files")
                + " will be renamed, removing only the number at "
                + "the start. Nothing is overwritten"
                + (skipped > 0
                ? "; " + skipped + " skipped because the cleaned "
                + "name already exists (likely duplicates)"
                : "")
                + ".";
        cardBuilder()
                .setTitle("Clean these names?")
                .setMessage(msg)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Rename", (d, w) -> {
                    RemovalState state = RemovalState.get();
                    if (state.running) return;
                    state.mode = removalMode(toRename);
                    state.beginRenames(toRename, null,
                            skippedFinal, false, null);
                    showProgressSheet();
                    updateProgressSheet(true);
                    startRenames();
                })
                .show();
    }

    private void startRenames() {
        RemovalState state = RemovalState.get();
        if (state.renameItems.isEmpty()) return;
        // Android 11+: one system consent for writing media files
        // that are not ours. SAF files rename under the folder
        // permission the user already granted.
        if (Build.VERSION.SDK_INT >= 30) {
            List<Uri> media = new ArrayList<>();
            for (DupeEngine.FileItem f : state.renameItems) {
                if (!f.fromSaf && !f.fromPath) {
                    media.add(Uri.parse(f.uriString));
                }
            }
            if (!media.isEmpty()) {
                state.stage =
                        RemovalState.Stage.WAITING_RENAME_CONSENT;
                state.phase = "Waiting for your approval\u2026";
                state.indeterminate = true;
                showProgressSheet();
                updateProgressSheet(true);
                startRemovalService(RemovalService.ACTION_WAITING);
                try {
                    PendingIntent pi = MediaStore.createWriteRequest(
                            getContentResolver(), media);
                    startIntentSenderForResult(pi.getIntentSender(),
                            REQ_WRITE, null, 0, 0, 0);
                    return;
                } catch (Exception ignored) {
                    // Fall through and try directly.
                }
            }
        }
        applyRenames();
    }

    /** Hand the rename stage to the service (progress + notif). */
    private void applyRenames() {
        RemovalState state = RemovalState.get();
        state.stage = RemovalState.Stage.RENAMING;
        state.phase = state.renameFromRemoval
                ? "Renaming kept copies\u2026" : "Renaming\u2026";
        state.indeterminate = false;
        state.done = 0;
        state.total = state.renameItems.size();
        showProgressSheet();
        updateProgressSheet(true);
        startRemovalService(RemovalService.ACTION_RENAME);
    }

    /** Rename stage ended in the service; reflect and report. */
    private void finishRenames() {
        RemovalState state = RemovalState.get();
        int r = state.renamedCount;
        int fl = state.renameFailedCount;
        int skipped = state.renameSkipped;
        boolean fromRemoval = state.renameFromRemoval;
        boolean cancelled = state.cancelRequested;
        // Reflect new names locally and regroup, so Groups and
        // Clean never show stale names.
        if (!state.newNames.isEmpty()) {
            List<DupeEngine.FileItem> updated = new ArrayList<>();
            for (DupeEngine.FileItem f : scanned) {
                String nn = state.newNames.get(f.uriString);
                if (nn == null) {
                    updated.add(f);
                } else {
                    String nu = state.newUris.get(f.uriString);
                    DupeEngine.FileItem nf =
                            new DupeEngine.FileItem(nn,
                                    nu != null ? nu : f.uriString,
                                    f.folder,
                                    f.size, f.modified,
                                    f.fromSaf, f.fromPath,
                                    f.identity != null
                                    && f.identity.startsWith("msid:")
                                    ? f.identity : null);
                    nf.quickHash = f.quickHash;
                    updated.add(nf);
                }
            }
            scanned = updated;
            publishResults();
            cleanSelected.clear();
        }
        String msg;
        if (fromRemoval) {
            msg = state.removalMsg + " " + r
                    + (r == 1 ? " kept copy" : " kept copies")
                    + " renamed to the clean name"
                    + (skipped > 0 ? ", " + skipped
                    + " kept the numbered name (clean "
                    + "name still taken)" : "")
                    + (fl > 0 ? ", " + fl
                    + (cancelled
                            ? " not renamed (stopped early)"
                            : " could not be renamed") : "")
                    + ".";
        } else {
            msg = r + (r == 1 ? " file" : " files")
                    + " renamed"
                    + (skipped > 0 ? ", " + skipped
                    + " skipped (name already exists)" : "")
                    + (fl > 0 ? ", " + fl
                    + (cancelled
                            ? " not renamed (stopped early)"
                            : " failed (permission)") : "")
                    + ".";
        }
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
        if (mascot != null && r > 0) {
            mascot.setMood(MiniMascotView.Mood.DONE);
        }
        completeRemovalJob(fromRemoval ? "Removal done"
                : cancelled ? "Renaming stopped" : "Renaming done",
                msg);
        regroupInBackground(() -> {
            if (currentTab == 1 || currentTab == 2) {
                showTab(currentTab);
            }
            updateActionBar();
        });
    }
}
