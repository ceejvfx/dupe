package com.cjd.ziijhaydupe;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import rikka.shizuku.Shizuku;

/**
 * Optional Shizuku / Root scan mode.
 *
 * Normal mode (MediaStore) is the default and is already fast
 * for music, photos, videos and downloads. This mode exists
 * for what Normal mode cannot do:
 *
 *   - walk all of shared storage directly, so documents and
 *     other files outside Downloads are found without picking
 *     folders one by one;
 *   - delete and rename without the per-batch system consent
 *     dialogs (deletion is permanent here — there is no trash);
 *   - bulk-stat thousands of files in a few shell calls during
 *     a full-storage scan.
 *
 * It does NOT make hashing or disk reads faster; checking copy
 * contents costs the same in every mode.
 *
 * Safety is unchanged from Normal mode, plus hard path rules:
 * only shared storage (/sdcard) is ever scanned or touched,
 * system partitions are never touched, and Android/data +
 * Android/obb are skipped unless the user explicitly turns on
 * "Include app data folders".
 *
 * Every method here blocks — call off the main thread.
 */
public final class PrivShell {

    private PrivShell() {}

    public enum Mode {
        NORMAL, SHIZUKU, ROOT;

        public static Mode fromPref(int v) {
            Mode[] all = values();
            return v >= 0 && v < all.length ? all[v] : NORMAL;
        }
    }

    public enum ShizukuStatus {
        NOT_INSTALLED, NOT_RUNNING, NEEDS_PERMISSION, READY
    }

    public static final String SHIZUKU_PACKAGE =
            "moe.shizuku.privileged.api";
    private static final int SERVICE_VERSION = 1;
    private static final String EXIT_MARK = "\u0001EXIT=";

    // ------------------------------------------------------------ status

    public static boolean shizukuInstalled(Context ctx) {
        try {
            ctx.getPackageManager().getPackageInfo(SHIZUKU_PACKAGE, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** Live Shizuku status. Blocking — call off the main thread. */
    public static ShizukuStatus shizukuStatus(Context ctx) {
        if (!shizukuInstalled(ctx)) return ShizukuStatus.NOT_INSTALLED;
        try {
            if (!Shizuku.pingBinder()) return ShizukuStatus.NOT_RUNNING;
            if (Shizuku.checkSelfPermission()
                    != PackageManager.PERMISSION_GRANTED) {
                return ShizukuStatus.NEEDS_PERMISSION;
            }
            return ShizukuStatus.READY;
        } catch (Exception e) {
            return ShizukuStatus.NOT_RUNNING;
        }
    }

    /** Last root detection, or null when never checked. */
    public static Boolean rootKnown(SharedPreferences prefs) {
        if (!prefs.contains("rootAvailable")) return null;
        return prefs.getBoolean("rootAvailable", false);
    }

    /**
     * Real root check; may pop the root app's Allow prompt.
     * Blocking — call off the main thread.
     */
    public static boolean detectRoot(SharedPreferences prefs) {
        boolean ok = false;
        try {
            final Exec e = execRoot("id");
            // An ignored root prompt must not hang forever.
            Thread watchdog = new Thread(() -> {
                try {
                    Thread.sleep(30000);
                } catch (InterruptedException ignored) {
                }
                e.close();
            });
            watchdog.setDaemon(true);
            watchdog.start();
            String line;
            while ((line = e.readLine()) != null) {
                if (line.contains("uid=0")) ok = true;
            }
            e.close();
        } catch (Exception ignored) {
            ok = false;
        }
        prefs.edit().putBoolean("rootAvailable", ok).apply();
        return ok;
    }

    /** True when the mode can run right now. Blocking. */
    public static boolean isReady(Context ctx, Mode mode,
                                  SharedPreferences prefs) {
        switch (mode) {
            case SHIZUKU:
                return shizukuStatus(ctx) == ShizukuStatus.READY;
            case ROOT:
                Boolean known = rootKnown(prefs);
                return known != null && known;
            default:
                return true;
        }
    }

    // ------------------------------------------------------------ exec

    /** One running shell command with streamed stdout. */
    public static final class Exec {
        public final BufferedReader reader;
        private final Process process;               // root only
        private final ParcelFileDescriptor pipe;     // shizuku only
        /** Exit code once the EXIT line was read, else -1. */
        public int exitCode = -1;

        Exec(InputStream in, Process process,
             ParcelFileDescriptor pipe) {
            this.reader = new BufferedReader(new InputStreamReader(
                    in, StandardCharsets.UTF_8));
            this.process = process;
            this.pipe = pipe;
        }

        /** Next output line, or null at end. Eats the EXIT line. */
        public String readLine() throws IOException {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith(EXIT_MARK)) {
                    try {
                        exitCode = Integer.parseInt(
                                line.substring(EXIT_MARK.length()).trim());
                    } catch (NumberFormatException ignored) {
                    }
                    continue;
                }
                return line;
            }
            return null;
        }

        /** Stop the command and release everything. */
        public void close() {
            try {
                reader.close();
            } catch (Exception ignored) {
            }
            if (process != null) process.destroy();
            if (pipe != null) {
                try {
                    pipe.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static Exec execRoot(String cmd) throws IOException {
        // stderr is merged into stdout on purpose: parsers skip
        // lines they do not recognise, and when a walk fails the
        // shell's own error text is the only honest reason we
        // can show the user. Discarding it hid real failures.
        Process p = new ProcessBuilder("su", "-c",
                cmd + "\nprintf '\\n\\001EXIT=%s\\n' \"$?\"")
                .redirectErrorStream(true)
                .start();
        return new Exec(p.getInputStream(), p, null);
    }

    // Shizuku user-service binding, cached across commands.
    private static IPrivShell shizukuService;
    private static Shizuku.UserServiceArgs shizukuArgs;
    private static ServiceConnection shizukuConn;

    private static synchronized IPrivShell shizuku(Context ctx)
            throws IOException {
        if (shizukuService != null) {
            try {
                if (shizukuService.asBinder().pingBinder()) {
                    return shizukuService;
                }
            } catch (Exception ignored) {
            }
            shizukuService = null;
        }
        if (!Shizuku.pingBinder()) {
            throw new IOException("Shizuku is not running.");
        }
        if (Shizuku.checkSelfPermission()
                != PackageManager.PERMISSION_GRANTED) {
            throw new IOException(
                    "Shizuku permission has not been granted.");
        }
        Context app = ctx.getApplicationContext();
        shizukuArgs = new Shizuku.UserServiceArgs(
                new ComponentName(app, PrivShizukuService.class))
                .daemon(false)
                .debuggable(false)
                .processNameSuffix("priv")
                .version(SERVICE_VERSION);
        final CountDownLatch latch = new CountDownLatch(1);
        final IBinder[] box = new IBinder[1];
        shizukuConn = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name,
                                           IBinder binder) {
                box[0] = binder;
                latch.countDown();
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
                shizukuService = null;
            }
        };
        Shizuku.bindUserService(shizukuArgs, shizukuConn);
        try {
            if (!latch.await(20, TimeUnit.SECONDS)) {
                throw new IOException(
                        "Shizuku did not answer in time.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Connecting to Shizuku was interrupted.");
        }
        shizukuService = IPrivShell.Stub.asInterface(box[0]);
        if (shizukuService == null) {
            throw new IOException("Shizuku could not start the helper.");
        }
        return shizukuService;
    }

    private static Exec execShizuku(Context ctx, String cmd)
            throws IOException {
        try {
            ParcelFileDescriptor fd = shizuku(ctx).exec(cmd);
            if (fd == null) {
                throw new IOException("Shizuku helper returned no pipe.");
            }
            return new Exec(new FileInputStream(fd.getFileDescriptor()),
                    null, fd);
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            shizukuService = null;
            throw new IOException("Shizuku helper failed: "
                    + e.getMessage(), e);
        }
    }

    /** Run one shell command in the given privileged mode. */
    public static Exec exec(Context ctx, Mode mode, String cmd)
            throws IOException {
        if (mode == Mode.ROOT) return execRoot(cmd);
        if (mode == Mode.SHIZUKU) return execShizuku(ctx, cmd);
        throw new IOException("Normal mode has no shell.");
    }

    // ------------------------------------------------------------ paths

    private static String joinQuoted(List<String> paths) {
        StringBuilder sb = new StringBuilder();
        for (String p : paths) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(PrivPaths.quote(p));
        }
        return sb.toString();
    }

    // ------------------------------------------------------------ scan

    /**
     * Last privileged-mode diagnostic (probe result, walk
     * counts, first error line). Shown in Settings so a failed
     * Root/Shizuku scan can be screenshotted and understood
     * instead of silently reporting "0 files".
     */
    private static volatile String lastDiagnostic = "";

    public static String lastDiagnostic() {
        return lastDiagnostic;
    }

    private static void diag(String s) {
        lastDiagnostic = s;
    }

    private static String modeName(Mode mode) {
        return mode == Mode.ROOT ? "Root" : "Shizuku";
    }

    /**
     * Prove the shell actually works before trusting a walk:
     * identity line, marker, and one stat line in the exact
     * format the scan parses (literal tab characters in the
     * format — some toybox stat builds do not expand \t).
     * Returns a short human-readable result; throws with the
     * real reason when the shell cannot do the job.
     */
    public static String probe(Context ctx, Mode mode)
            throws IOException {
        String cmd = "id; echo DUPE_PROBE_OK; "
                + "stat -c '%s\t%Y\t%n' /storage/emulated/0; "
                + "ls /storage/emulated/0 2>&1 | head -n 3";
        Exec e = exec(ctx, mode, cmd);
        // An ignored root prompt must not hang the scan forever.
        Thread watchdog = new Thread(() -> {
            try {
                Thread.sleep(30000);
            } catch (InterruptedException ignored) {
            }
            e.close();
        });
        watchdog.setDaemon(true);
        watchdog.start();
        String uid = null;
        boolean marker = false;
        boolean statOk = false;
        String sample = "";
        try {
            String line;
            while ((line = e.readLine()) != null) {
                if (line.contains("uid=")) uid = line.trim();
                else if (line.contains("DUPE_PROBE_OK")) marker = true;
                else if (line.indexOf('\t') > 0
                        || line.contains("\\t")) {
                    String norm = line.replace("\\t", "\t");
                    String[] parts = norm.split("\t", 3);
                    if (parts.length == 3) {
                        try {
                            Long.parseLong(parts[0].trim());
                            Long.parseLong(parts[1].trim());
                            statOk = true;
                        } catch (NumberFormatException ignored) {
                        }
                    }
                    if (!statOk && sample.isEmpty()) sample = line;
                } else if (!line.trim().isEmpty()
                        && sample.isEmpty()) {
                    sample = line.trim();
                }
            }
        } finally {
            e.close();
        }
        String result = modeName(mode) + " probe: "
                + (uid != null ? uid : "no id output")
                + ", marker " + (marker ? "ok" : "missing")
                + ", stat format " + (statOk ? "ok" : "BAD")
                + ", exit " + e.exitCode
                + (sample.isEmpty() ? "" : ", sample: " + sample);
        diag(result);
        if (!marker || !statOk) {
            throw new IOException(modeName(mode)
                    + " shell check failed (" + result + ")");
        }
        if (mode == Mode.ROOT && (uid == null
                || !uid.contains("uid=0"))) {
            throw new IOException(
                    "Root access was not granted (" + result + ")");
        }
        return result;
    }

    /**
     * Walk all of shared storage with find+stat, a few bulk
     * shell calls instead of one query per folder. Returns
     * path-based FileItems (uriString = absolute path).
     *
     * A walk that finds nothing is a FAILURE, never a result:
     * shared storage always has files, so 0 parsed files means
     * the shell, the paths, or the output format broke. This
     * throws so the caller falls back to a Normal scan and
     * tells the user — it must never wipe previous results
     * with an empty "no duplicates" scan.
     */
    public static List<DupeEngine.FileItem> scanSharedStorage(
            Context ctx, Mode mode, boolean includeAppData,
            boolean includeHidden,
            Scanner.Progress progress) throws IOException {
        String probeResult = probe(ctx, mode);
        // /storage/emulated/0 is the real path; /sdcard is a
        // symlink some find builds refuse to descend into.
        // Try the real path first, then the symlink.
        String[] roots = {"/storage/emulated/0", "/sdcard"};
        StringBuilder report = new StringBuilder(probeResult);
        for (String root : roots) {
            if (progress != null && progress.isCancelled()) {
                return new ArrayList<>();
            }
            Walk w = walk(ctx, mode, root, includeAppData,
                    includeHidden, progress);
            report.append(" | ").append(root)
                    .append(": raw ").append(w.raw)
                    .append(", parsed ").append(w.items.size())
                    .append(", exit ").append(w.exitCode);
            if (!w.sample.isEmpty()) {
                report.append(", first bad line: ").append(w.sample);
            }
            diag(report.toString());
            if (!w.items.isEmpty()) {
                return w.items;
            }
        }
        throw new IOException(modeName(mode)
                + " scan found 0 files (" + report + ")");
    }

    private static final class Walk {
        final List<DupeEngine.FileItem> items = new ArrayList<>();
        int raw;
        int exitCode = -1;
        String sample = "";
    }

    private static Walk walk(Context ctx, Mode mode, String root,
                             boolean includeAppData,
                             boolean includeHidden,
                             Scanner.Progress progress)
            throws IOException {
        StringBuilder prune = new StringBuilder();
        prune.append("\\( -name '.trash*' -o -name '.Trash*'");
        if (!includeHidden) {
            // Hidden folders (".aceself" etc.) hold app-internal
            // backups; skip them (and hidden files) unless the
            // user opted in.
            prune.append(" -o -name '.*'");
        }
        if (!includeAppData) {
            prune.append(" -o -path ").append(root)
                    .append("/Android/data")
                    .append(" -o -path ").append(root)
                    .append("/Android/obb");
        }
        prune.append(" \\) -prune -o ");
        // Literal tab characters in the stat format (the \t
        // below are real tabs in the Java string): toybox stat
        // does not reliably expand backslash escapes.
        String cmd = "find " + root + " " + prune
                + "-type f -exec stat -c '%s\t%Y\t%n' {} +";
        Walk w = new Walk();
        Exec e = exec(ctx, mode, cmd);
        try {
            String line;
            while ((line = e.readLine()) != null) {
                if (progress != null && progress.isCancelled()) {
                    break;
                }
                if (line.trim().isEmpty()) continue;
                w.raw++;
                DupeEngine.FileItem f = PrivPaths.parseStatLine(line);
                if (f != null) {
                    w.items.add(f);
                    if (w.items.size() % 500 == 0
                            && progress != null) {
                        progress.onProgress("Storage", w.items.size());
                    }
                } else if (w.sample.isEmpty()) {
                    w.sample = line.trim();
                    if (w.sample.length() > 160) {
                        w.sample = w.sample.substring(0, 160);
                    }
                }
            }
        } finally {
            e.close();
        }
        w.exitCode = e.exitCode;
        return w;
    }

    // ------------------------------------------------------------ hash

    /**
     * Content hashes for path-based files, batched through the
     * shell: SHA-256 of the WHOLE file at any size, same rule
     * as Normal mode. Sampling a large file could pre-mark
     * two same-name files that differ in the middle.
     * The "p:" prefix keeps these hashes from ever being
     * compared equal to a MediaStore hash by accident.
     * Fills f.quickHash only when the size on disk still
     * matches the scanned size; unreadable or changed files
     * stay null so "exact copy" is never claimed for them.
     */
    public static void hashPaths(Context ctx, Mode mode,
                                 List<DupeEngine.FileItem> files,
                                 Scanner.Progress progress) {
        final int CHUNK = 50;
        int done = 0;
        for (int i = 0; i < files.size(); i += CHUNK) {
            if (progress != null && progress.isCancelled()) return;
            List<DupeEngine.FileItem> batch = files.subList(
                    i, Math.min(files.size(), i + CHUNK));
            Map<String, DupeEngine.FileItem> byPath = new HashMap<>();
            List<String> paths = new ArrayList<>();
            for (DupeEngine.FileItem f : batch) {
                if (PrivPaths.isSafeSharedPath(f.uriString)) {
                    byPath.put(f.uriString, f);
                    paths.add(f.uriString);
                }
            }
            if (!paths.isEmpty()) {
                String script = "for f in \"$@\"; do "
                        + "s=$(stat -c %s -- \"$f\" 2>/dev/null) || continue; "
                        + "h=$(sha256sum -- \"$f\" 2>/dev/null | cut -d' ' -f1); "
                        + "printf '%s\\t%s\\t%s\\n' \"$h\" \"$s\" \"$f\"; "
                        + "done";
                String cmd = "sh -c " + PrivPaths.quote(script) + " sh "
                        + joinQuoted(paths);
                try {
                    Exec e = exec(ctx, mode, cmd);
                    try {
                        String line;
                        while ((line = e.readLine()) != null) {
                            int t = line.indexOf('\t');
                            if (t <= 0) continue;
                            int t2 = line.indexOf('\t', t + 1);
                            if (t2 <= t) continue;
                            String h = line.substring(0, t).trim();
                            long sz;
                            try {
                                sz = Long.parseLong(
                                        line.substring(t + 1, t2).trim());
                            } catch (NumberFormatException ex) {
                                continue;
                            }
                            String p = line.substring(t2 + 1);
                            DupeEngine.FileItem f = byPath.get(p);
                            if (f != null && h.length() == 64
                                    && sz == f.size) {
                                f.quickHash = "p:" + h;
                            }
                        }
                    } finally {
                        e.close();
                    }
                } catch (Exception ignored) {
                    // Hashing failure only loses the exact badge.
                }
            }
            done += batch.size();
            if (progress != null) {
                progress.onProgress("Checking copies", done);
            }
        }
    }

    /**
     * Current on-disk sizes for path-based files (path -> size;
     * missing entries are gone or unreadable). Used to
     * re-check files right before permanent deletion.
     */
    public static Map<String, Long> fileSizes(
            Context ctx, Mode mode, List<String> paths) {
        Map<String, Long> out = new HashMap<>();
        List<String> safe = new ArrayList<>();
        for (String p : paths) {
            if (PrivPaths.isSafeSharedPath(p)) safe.add(p);
        }
        final int CHUNK = 100;
        for (int i = 0; i < safe.size(); i += CHUNK) {
            List<String> batch = safe.subList(
                    i, Math.min(safe.size(), i + CHUNK));
            String script = "for f in \"$@\"; do "
                    + "s=$(stat -c %s -- \"$f\" 2>/dev/null) || continue; "
                    + "printf '%s\\t%s\\n' \"$s\" \"$f\"; done";
            String cmd = "sh -c " + PrivPaths.quote(script) + " sh "
                    + joinQuoted(batch);
            try {
                Exec e = exec(ctx, mode, cmd);
                try {
                    String line;
                    while ((line = e.readLine()) != null) {
                        int t = line.indexOf('\t');
                        if (t <= 0) continue;
                        try {
                            out.put(line.substring(t + 1),
                                    Long.parseLong(line
                                            .substring(0, t).trim()));
                        } catch (NumberFormatException ignored) {
                        }
                    }
                } finally {
                    e.close();
                }
            } catch (Exception ignored) {
                // Missing entries read as "not verified".
            }
        }
        return out;
    }

    // ------------------------------------------------------ delete/rename

    /** Result of a batch delete or rename: path -> success. */
    public static Map<String, Boolean> deletePaths(
            Context ctx, Mode mode, List<String> paths) {
        return deletePaths(ctx, mode, paths, null);
    }

    /**
     * Batch delete with progress: onProgress reports how many
     * paths have been processed after each chunk, and
     * cancellation is honoured between chunks (paths never
     * attempted stay absent from the result).
     */
    public static Map<String, Boolean> deletePaths(
            Context ctx, Mode mode, List<String> paths,
            Scanner.Progress progress) {
        Map<String, Boolean> result = new HashMap<>();
        List<String> safe = new ArrayList<>();
        for (String p : paths) {
            if (PrivPaths.isSafeSharedPath(p)) {
                safe.add(p);
            } else {
                result.put(p, false);
            }
        }
        int processed = paths.size() - safe.size();
        if (progress != null) {
            progress.onProgress("Removing", processed);
        }
        final int CHUNK = 100;
        for (int i = 0; i < safe.size(); i += CHUNK) {
            if (progress != null && progress.isCancelled()) break;
            List<String> batch = safe.subList(
                    i, Math.min(safe.size(), i + CHUNK));
            String script = "for f in \"$@\"; do "
                    + "if rm -f -- \"$f\" 2>/dev/null && [ ! -e \"$f\" ]; "
                    + "then printf 'OK\\t%s\\n' \"$f\"; "
                    + "else printf 'FAIL\\t%s\\n' \"$f\"; fi; done";
            runOkFail(ctx, mode, script, batch, result);
            processed += batch.size();
            if (progress != null) {
                progress.onProgress("Removing", processed);
            }
        }
        return result;
    }

    /**
     * Batch rename. pairs = alternating source, destination.
     * Never overwrites: an existing destination is a failure.
     * Result is keyed by source path.
     */
    public static Map<String, Boolean> renamePaths(
            Context ctx, Mode mode, List<String> pairs) {
        return renamePaths(ctx, mode, pairs, null);
    }

    /**
     * Batch rename with progress: onProgress reports how many
     * renames have been processed after each chunk, and
     * cancellation is honoured between chunks (renames never
     * attempted stay absent from the result).
     */
    public static Map<String, Boolean> renamePaths(
            Context ctx, Mode mode, List<String> pairs,
            Scanner.Progress progress) {
        Map<String, Boolean> result = new HashMap<>();
        List<String> safe = new ArrayList<>();
        for (int i = 0; i + 1 < pairs.size(); i += 2) {
            String src = pairs.get(i);
            String dst = pairs.get(i + 1);
            if (PrivPaths.isSafeSharedPath(src) && PrivPaths.isSafeSharedPath(dst)) {
                safe.add(src);
                safe.add(dst);
            } else {
                result.put(src, false);
            }
        }
        int processed = result.size();
        if (progress != null) {
            progress.onProgress("Renaming", processed);
        }
        final int CHUNK = 100; // 50 renames per call
        for (int i = 0; i < safe.size(); i += CHUNK) {
            if (progress != null && progress.isCancelled()) break;
            List<String> batch = safe.subList(
                    i, Math.min(safe.size(), i + CHUNK));
            String script = "while [ $# -ge 2 ]; do "
                    + "src=$1; dst=$2; shift 2; "
                    + "if [ -e \"$dst\" ]; then "
                    + "printf 'FAIL\\t%s\\n' \"$src\"; "
                    + "elif mv -- \"$src\" \"$dst\" 2>/dev/null; then "
                    + "printf 'OK\\t%s\\n' \"$src\"; "
                    + "else printf 'FAIL\\t%s\\n' \"$src\"; fi; done";
            runOkFail(ctx, mode, script, batch, result);
            processed += batch.size() / 2;
            if (progress != null) {
                progress.onProgress("Renaming", processed);
            }
        }
        return result;
    }

    private static void runOkFail(Context ctx, Mode mode,
                                  String script, List<String> args,
                                  Map<String, Boolean> result) {
        String cmd = "sh -c " + PrivPaths.quote(script) + " sh "
                + joinQuoted(args);
        try {
            Exec e = exec(ctx, mode, cmd);
            try {
                String line;
                while ((line = e.readLine()) != null) {
                    int t = line.indexOf('\t');
                    if (t <= 0) continue;
                    String status = line.substring(0, t);
                    String p = line.substring(t + 1);
                    result.put(p, "OK".equals(status));
                }
            } finally {
                e.close();
            }
        } catch (Exception ignored) {
            // Missing entries stay absent; callers count them
            // as failures, never as success.
        }
    }
}
