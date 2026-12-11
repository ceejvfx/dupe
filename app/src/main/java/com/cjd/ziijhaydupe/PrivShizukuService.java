package com.cjd.ziijhaydupe;

import android.content.Context;
import android.os.ParcelFileDescriptor;

import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * The Shizuku helper: a small service Shizuku starts inside its
 * shell process (uid 2000, the same identity `adb shell` has).
 * That identity can walk all of shared storage and delete or
 * rename files without the per-batch consent dialogs Normal
 * mode needs — which is the whole point of Shizuku mode.
 *
 * Each exec() runs one `sh -c` command and streams its stdout
 * to the app through a pipe, finishing with an EXIT line so the
 * app learns the exit code. Closing the pipe early kills the
 * command. Loaded by Shizuku from this app's own APK; keep it
 * free of UI classes. Android-only.
 */
public class PrivShizukuService extends IPrivShell.Stub {

    public PrivShizukuService() {
    }

    /** Shizuku may pass a Context on newer versions; unused here. */
    public PrivShizukuService(Context context) {
    }

    @Override
    public ParcelFileDescriptor exec(String cmd) {
        try {
            ParcelFileDescriptor[] pipe =
                    ParcelFileDescriptor.createPipe();
            final ParcelFileDescriptor writeEnd = pipe[1];
            Thread worker = new Thread(() -> {
                int code = 1;
                Process p = null;
                try {
                    // stderr merged into stdout: parsers skip
                    // lines they do not recognise, and the
                    // shell's error text is what lets the app
                    // explain a failed walk honestly.
                    p = new ProcessBuilder("sh", "-c", cmd)
                            .redirectErrorStream(true)
                            .start();
                    try (InputStream in = p.getInputStream();
                         FileOutputStream out = new FileOutputStream(
                                 writeEnd.getFileDescriptor())) {
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            out.write(buf, 0, n);
                        }
                        code = p.waitFor();
                        out.write(("\n\u0001EXIT=" + code + "\n")
                                .getBytes("UTF-8"));
                        out.flush();
                    }
                } catch (Exception ignored) {
                    // App closed the pipe (cancel) or the command
                    // died; kill it and let the pipe close.
                    if (p != null) p.destroy();
                } finally {
                    try {
                        writeEnd.close();
                    } catch (Exception ignored) {
                    }
                }
            }, "ziijhaydupe-priv");
            worker.setDaemon(true);
            worker.start();
            return pipe[0];
        } catch (Exception e) {
            throw new IllegalStateException(
                    "The Shizuku helper could not start.", e);
        }
    }

    @Override
    public void destroy() {
        // Nothing persistent to release; exec workers are
        // daemon threads tied to their pipes.
    }
}
