package com.cjd.ziijhaydupe;

/**
 * Pure path rules for Shizuku/Root mode: which paths may ever
 * be touched, how they are quoted for the shell, and how scan
 * output lines are parsed. No Android imports, so these are
 * desktop-tested (see desktop-test/).
 */
public final class PrivPaths {

    private PrivPaths() {}

/**
 * Hard safety rule: privileged mode only ever touches shared
 * storage. Anything else — system partitions, app private
 * data, relative paths, newline tricks — is refused.
 */
public static boolean isSafeSharedPath(String path) {
    if (path == null) return false;
    if (path.indexOf('\n') >= 0 || path.indexOf('\0') >= 0) {
        return false;
    }
    String p = path;
    if (p.startsWith("/storage/emulated/0/")) {
        p = "/sdcard/" + p.substring("/storage/emulated/0/".length());
    }
    if (!p.startsWith("/sdcard/")) return false;
    // No escaping back out of shared storage.
    for (String seg : p.split("/")) {
        if (seg.equals("..")) return false;
    }
    return p.length() > "/sdcard/".length();
}

/** Single-quote a path for safe use in a shell command. */
public static String quote(String s) {
    return "'" + s.replace("'", "'\\''") + "'";
}

    /** Parse one "size TAB mtime TAB /sdcard/path" stat line. */
    public static DupeEngine.FileItem parseStatLine(String line) {
        // Some toybox stat builds print the format's \t escape
        // literally instead of a real tab. Accept both, so a
        // whole scan is never silently discarded over that.
        if (line.indexOf('\t') < 0 && line.contains("\\t")) {
            line = line.replace("\\t", "\t");
        }
        int t1 = line.indexOf('\t');
        if (t1 <= 0) return null;
        int t2 = line.indexOf('\t', t1 + 1);
        if (t2 <= t1) return null;
        long size;
        long mod;
        try {
            size = Long.parseLong(line.substring(0, t1).trim());
            mod = Long.parseLong(
                    line.substring(t1 + 1, t2).trim()) * 1000L;
        } catch (NumberFormatException ex) {
            return null;
        }
        String path = line.substring(t2 + 1);
        if (!isSafeSharedPath(path)) return null;
        int slash = path.lastIndexOf('/');
        String name = path.substring(slash + 1);
        if (name.isEmpty()) return null;
        String folder = path.substring(0, slash);
        if (folder.startsWith("/sdcard/")) {
            folder = folder.substring("/sdcard/".length());
        } else if (folder.startsWith("/storage/emulated/0/")) {
            folder = folder.substring(
                    "/storage/emulated/0/".length());
        } else if (folder.equals("/sdcard")
                || folder.equals("/storage/emulated/0")) {
            folder = "Storage";
        }
        String rel = folder.equals("Storage")
                ? name : folder + "/" + name;
        return new DupeEngine.FileItem(name, path, folder, size,
                mod, false, true,
                "path:" + rel.toLowerCase(java.util.Locale.ROOT));
    }
}
