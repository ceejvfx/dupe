package com.cjd.ziijhaydupe;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.DocumentsContract;
import android.provider.MediaStore;

import java.io.InputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Finds files without root: MediaStore collections (music,
 * photos, videos, downloads) plus folders the user picked with
 * the system folder picker (SAF, permission persisted).
 * Only names/sizes/dates are read during the scan; content is
 * hashed later, and only inside candidate duplicate groups.
 */
public final class Scanner {

    private Scanner() {}

    public interface Progress {
        void onProgress(String stage, int found);
        boolean isCancelled();
    }

    public static final class Options {
        public boolean music = true;
        public boolean photos = true;
        public boolean videos = true;
        public boolean downloads = true;
        /** MediaStore Files collection: best-effort on Android 11+. */
        public boolean wholeStorage = false;
        /** Hidden folders (".aceself" etc.): skipped by default. */
        public boolean includeHidden = false;
    }

    public static List<DupeEngine.FileItem> scan(
            Context ctx, Options opt, List<Uri> safTrees,
            Progress progress) {
        List<DupeEngine.FileItem> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        ContentResolver cr = ctx.getContentResolver();

        if (opt.music) {
            queryCollection(cr, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    "Music", opt.includeHidden, out, seen, progress);
            report(progress, "Music", out.size());
        }
        if (cancelled(progress)) return out;
        if (opt.photos) {
            queryCollection(cr, MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    "Photos", opt.includeHidden, out, seen, progress);
            report(progress, "Photos", out.size());
        }
        if (cancelled(progress)) return out;
        if (opt.videos) {
            queryCollection(cr, MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    "Videos", opt.includeHidden, out, seen, progress);
            report(progress, "Videos", out.size());
        }
        if (cancelled(progress)) return out;
        if (opt.downloads && Build.VERSION.SDK_INT >= 29) {
            queryCollection(cr, MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    "Downloads", opt.includeHidden, out, seen, progress);
            report(progress, "Downloads", out.size());
        }
        if (cancelled(progress)) return out;
        if (opt.wholeStorage) {
            // On Android 11+ this mostly returns media the app may
            // already see; it never sees other apps' private data.
            queryCollection(cr, MediaStore.Files.getContentUri("external"),
                    "Storage", opt.includeHidden, out, seen, progress);
            report(progress, "Storage", out.size());
        }
        for (Uri tree : safTrees) {
            if (cancelled(progress)) break;
            scanSafTree(cr, tree, opt.includeHidden, out, seen, progress);
            report(progress, "Picked folders", out.size());
        }
        return out;
    }

    /** True (and records the file) when not seen before. */
    private static boolean claim(Set<String> seen,
                                 DupeEngine.FileItem item) {
        java.util.List<String> keys =
                DupeEngine.identityKeys(item);
        for (String k : keys) {
            if (seen.contains(k)) return false;
        }
        seen.addAll(keys);
        return true;
    }

    private static boolean cancelled(Progress p) {
        return p != null && p.isCancelled();
    }

    private static void report(Progress p, String stage, int n) {
        if (p != null) p.onProgress(stage, n);
    }

    private static void queryCollection(ContentResolver cr, Uri collection,
                                        String label,
                                        boolean includeHidden,
                                        List<DupeEngine.FileItem> out,
                                        Set<String> seen,
                                        Progress progress) {
        String[] cols = {
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_MODIFIED,
                MediaStore.MediaColumns.RELATIVE_PATH,
        };
        Cursor c = null;
        try {
            c = cr.query(collection, cols, null, null, null);
            if (c == null) return;
            int iId = c.getColumnIndexOrThrow(cols[0]);
            int iName = c.getColumnIndexOrThrow(cols[1]);
            int iSize = c.getColumnIndexOrThrow(cols[2]);
            int iMod = c.getColumnIndex(cols[3]);
            int iPath = c.getColumnIndex(cols[4]);
            int rows = 0;
            while (c.moveToNext()) {
                if (cancelled(progress)) break;
                // Keep the progress notification moving even
                // inside one huge collection.
                if (++rows % 500 == 0) {
                    report(progress, label, out.size());
                }
                String name = c.getString(iName);
                if (name == null || name.isEmpty()) continue;
                if (!includeHidden && name.length() > 1
                        && name.startsWith(".")) {
                    continue;
                }
                String path = iPath >= 0 ? c.getString(iPath) : null;
                if (path != null && isExcludedPath(path)) continue;
                if (!includeHidden && path != null
                        && DupeEngine.isHiddenFolderPath(path)) {
                    continue;
                }
                Uri uri = ContentUris.withAppendedId(
                        collection, c.getLong(iId));
                long size = c.isNull(iSize) ? 0 : c.getLong(iSize);
                long mod = (iMod >= 0 && !c.isNull(iMod))
                        ? c.getLong(iMod) * 1000L : 0;
                String folder = path != null && !path.isEmpty()
                        ? trimSlash(path) : label;
                // The same MediaStore row shows up in several
                // collections (Music, Downloads, Files) under
                // different URIs. Dedupe by row id + canonical
                // path, never by URI alone, or one file becomes
                // a fake duplicate group of itself.
                String identity = "msid:" + c.getLong(iId);
                if (path != null && !path.isEmpty()) {
                    identity += "|path:" + (trimSlash(path) + "/" + name)
                            .toLowerCase(java.util.Locale.ROOT);
                }
                DupeEngine.FileItem item = new DupeEngine.FileItem(
                        name, uri.toString(), folder, size, mod,
                        false, false, identity);
                if (!claim(seen, item)) continue;
                out.add(item);
            }
        } catch (Exception ignored) {
            // A collection the phone will not share is skipped,
            // never fatal: the rest of the scan still counts.
        } finally {
            if (c != null) c.close();
        }
    }

    private static boolean isExcludedPath(String relativePath) {
        String p = relativePath.toLowerCase(java.util.Locale.ROOT);
        return p.startsWith("android/data")
                || p.startsWith("android/obb")
                || p.contains("/.trash");
    }

    private static String trimSlash(String p) {
        return p.endsWith("/") ? p.substring(0, p.length() - 1) : p;
    }

    /** Recursive walk of a user-picked folder tree (SAF). */
    private static void scanSafTree(ContentResolver cr, Uri treeUri,
                                    boolean includeHidden,
                                    List<DupeEngine.FileItem> out,
                                    Set<String> seen, Progress progress) {
        String rootId = DocumentsContract.getTreeDocumentId(treeUri);
        String rootName = docName(cr, treeUri, rootId);
        // The picked root itself is always scanned, even if
        // hidden — the user chose it. Hidden subfolders are
        // skipped unless includeHidden is on.
        walkSaf(cr, treeUri, rootId, rootName, includeHidden,
                out, seen, progress, 0);
    }

    private static void walkSaf(ContentResolver cr, Uri treeUri,
                                String docId, String folder,
                                boolean includeHidden,
                                List<DupeEngine.FileItem> out,
                                Set<String> seen, Progress progress,
                                int depth) {
        if (depth > 12 || cancelled(progress)) return;
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri, docId);
        String[] cols = {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        };
        Cursor c = null;
        try {
            c = cr.query(children, cols, null, null, null);
            if (c == null) return;
            while (c.moveToNext()) {
                String id = c.getString(0);
                String name = c.getString(1);
                String mime = c.getString(2);
                if (id == null || name == null) continue;
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    if (name.equalsIgnoreCase("Android")) continue;
                    if (!includeHidden && name.length() > 1
                            && name.startsWith(".")) {
                        continue;
                    }
                    walkSaf(cr, treeUri, id, folder + "/" + name,
                            includeHidden, out, seen, progress,
                            depth + 1);
                } else {
                    if (!includeHidden && name.length() > 1
                            && name.startsWith(".")) {
                        continue;
                    }
                    Uri docUri = DocumentsContract
                            .buildDocumentUriUsingTree(treeUri, id);
                    long size = c.isNull(3) ? 0 : c.getLong(3);
                    long mod = c.isNull(4) ? 0 : c.getLong(4);
                    DupeEngine.FileItem item = new DupeEngine.FileItem(
                            name, docUri.toString(), folder, size,
                            mod, true, false, safIdentity(id));
                    if (!claim(seen, item)) continue;
                    out.add(item);
                    if (out.size() % 500 == 0) {
                        report(progress, "Picked folders", out.size());
                    }
                }
            }
        } catch (Exception ignored) {
            // Permission lost or provider gone: skip this folder.
        } finally {
            if (c != null) c.close();
        }
    }

    private static String docName(ContentResolver cr, Uri treeUri,
                                  String docId) {
        Uri docUri = DocumentsContract.buildDocumentUriUsingTree(
                treeUri, docId);
        Cursor c = null;
        try {
            c = cr.query(docUri, new String[]{
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME},
                    null, null, null);
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null && !n.isEmpty()) return n;
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return "Picked folder";
    }


    /**
     * Files/folders shared TO Dupe from another app
     * (gallery, files app). Each URI is resolved to a
     * FileItem so the shared files are scanned together
     * with the library and grouped by the same exact
     * same-name + same-content rule. A shared folder
     * (document tree / directory) is walked like a picked
     * folder. Unreadable shares are skipped, never fatal.
     * Fully offline.
     */
    public static List<DupeEngine.FileItem> scanShared(
            Context ctx, List<Uri> shared,
            boolean includeHidden, Progress progress) {
        List<DupeEngine.FileItem> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        ContentResolver cr = ctx.getContentResolver();
        for (Uri uri : shared) {
            if (cancelled(progress)) break;
            if (uri == null) continue;
            try {
                if (DocumentsContract.isTreeUri(uri)) {
                    scanSafTree(cr, uri, includeHidden, out,
                            seen, progress);
                    continue;
                }
                String mime = null;
                try { mime = cr.getType(uri); }
                catch (Exception ignored) {}
                if (DocumentsContract.Document.MIME_TYPE_DIR
                        .equals(mime)
                        && DocumentsContract.isDocumentUri(
                                ctx, uri)) {
                    String docId = DocumentsContract
                            .getDocumentId(uri);
                    String rootName = docName(cr, uri, docId);
                    walkSharedDir(cr, uri, docId, rootName,
                            includeHidden, out, seen, progress,
                            0);
                    continue;
                }
                DupeEngine.FileItem item =
                        sharedItem(cr, uri, "Shared to Dupe");
                if (item != null && claim(seen, item)) {
                    out.add(item);
                }
            } catch (Exception ignored) {
                // One bad share never sinks the scan.
            }
            report(progress, "Shared files", out.size());
        }
        return out;
    }

    private static void walkSharedDir(ContentResolver cr,
            Uri dirUri, String docId, String folder,
            boolean includeHidden,
            List<DupeEngine.FileItem> out, Set<String> seen,
            Progress progress, int depth) {
        if (depth > 12 || cancelled(progress)) return;
        Uri children = DocumentsContract
                .buildChildDocumentsUri(dirUri.getAuthority(),
                        docId);
        String[] cols = {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        };
        Cursor c = null;
        try {
            c = cr.query(children, cols, null, null, null);
            if (c == null) return;
            while (c.moveToNext()) {
                String id = c.getString(0);
                String name = c.getString(1);
                String mime = c.getString(2);
                if (id == null || name == null) continue;
                if (DocumentsContract.Document.MIME_TYPE_DIR
                        .equals(mime)) {
                    if (!includeHidden && name.length() > 1
                            && name.startsWith(".")) continue;
                    walkSharedDir(cr, dirUri, id,
                            folder + "/" + name, includeHidden,
                            out, seen, progress, depth + 1);
                } else {
                    if (!includeHidden && name.length() > 1
                            && name.startsWith(".")) continue;
                    Uri docUri = DocumentsContract
                            .buildDocumentUri(
                                    dirUri.getAuthority(), id);
                    long size = c.isNull(3) ? 0 : c.getLong(3);
                    long mod = c.isNull(4) ? 0 : c.getLong(4);
                    DupeEngine.FileItem item =
                            new DupeEngine.FileItem(name,
                                    docUri.toString(), folder,
                                    size, mod, true, false,
                                    safIdentity(id));
                    if (claim(seen, item)) out.add(item);
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
    }

    /** One shared file URI -> FileItem (name/size/date). */
    private static DupeEngine.FileItem sharedItem(
            ContentResolver cr, Uri uri, String folder) {
        String name = null;
        long size = 0;
        long mod = 0;
        Cursor c = null;
        try {
            c = cr.query(uri, null, null, null, null);
            if (c != null && c.moveToFirst()) {
                int iName = c.getColumnIndex(
                        android.provider.OpenableColumns
                                .DISPLAY_NAME);
                if (iName < 0) {
                    iName = c.getColumnIndex(
                            MediaStore.MediaColumns.DISPLAY_NAME);
                }
                if (iName >= 0) name = c.getString(iName);
                int iSize = c.getColumnIndex(
                        android.provider.OpenableColumns.SIZE);
                if (iSize >= 0 && !c.isNull(iSize)) {
                    size = c.getLong(iSize);
                }
                int iMod = c.getColumnIndex(
                        DocumentsContract.Document
                                .COLUMN_LAST_MODIFIED);
                if (iMod >= 0 && !c.isNull(iMod)) {
                    mod = c.getLong(iMod);
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        if (name == null || name.isEmpty()) {
            String seg = uri.getLastPathSegment();
            name = seg == null ? "Shared file" : seg;
            int slash = name.lastIndexOf('/');
            if (slash >= 0 && slash < name.length() - 1) {
                name = name.substring(slash + 1);
            }
        }
        // Identity: the URI itself (dedupeItems adds uri:),
        // plus a MediaStore row id when the share points at
        // one, so a shared photo is not counted twice
        // beside its library copy.
        String identity = null;
        String u = uri.toString();
        if (u.startsWith("content://media/")) {
            int slash = u.lastIndexOf('/');
            String tail = slash >= 0
                    ? u.substring(slash + 1) : "";
            if (tail.matches("\\d+")) identity = "msid:" + tail;
        }
        return new DupeEngine.FileItem(name, u, folder, size,
                mod, true, false, identity);
    }

    /**
     * Content fingerprint: SHA-256 of the WHOLE file, whatever
     * its size. Sampling the start/end of a large file would
     * let two same-name files that differ in the middle be
     * pre-marked as exact copies — that must never happen, so
     * large candidates are read end to end (only files that
     * could actually be duplicates are ever hashed). Returns
     * null when the file cannot be read in full, or when the
     * bytes read do not match the scanned size (the file
     * changed under us) — callers must then not claim
     * "exact copy".
     */
    public static String quickHash(ContentResolver cr,
                                   DupeEngine.FileItem f) {
        final int CHUNK = 64 * 1024;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(longBytes(f.size));
            Uri uri = Uri.parse(f.uriString);
            long read = 0;
            try (InputStream in = cr.openInputStream(uri)) {
                if (in == null) return null;
                byte[] buf = new byte[CHUNK];
                int n;
                while ((n = in.read(buf)) > 0) {
                    md.update(buf, 0, n);
                    read += n;
                }
            }
            if (read != f.size) return null;
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Current size of a content:// file, or -1 when it cannot
     * be determined (gone, or the provider will not say).
     * Used to re-check a file right before removal.
     */
    public static long currentSize(ContentResolver cr,
                                   DupeEngine.FileItem f) {
        Cursor c = null;
        try {
            c = cr.query(Uri.parse(f.uriString), null, null, null, null);
            if (c == null || !c.moveToFirst()) return -1;
            String[] cols = {"_size", "size",
                    android.provider.OpenableColumns.SIZE};
            for (String col : cols) {
                int i = c.getColumnIndex(col);
                if (i >= 0 && !c.isNull(i)) return c.getLong(i);
            }
            return -1;
        } catch (Exception e) {
            return -1;
        } finally {
            if (c != null) c.close();
        }
    }

    /** True when the content:// file still exists. */
    public static boolean exists(ContentResolver cr,
                                 DupeEngine.FileItem f) {
        Cursor c = null;
        try {
            c = cr.query(Uri.parse(f.uriString), null, null, null, null);
            return c != null && c.moveToFirst();
        } catch (Exception e) {
            return false;
        } finally {
            if (c != null) c.close();
        }
    }

    /** Identity key for a SAF document id, volume-aware. */
    private static String safIdentity(String docId) {
        if (docId == null) return null;
        int colon = docId.indexOf(':');
        if (colon < 0 || colon >= docId.length() - 1) return null;
        String volume = docId.substring(0, colon);
        String rel = docId.substring(colon + 1)
                .toLowerCase(java.util.Locale.ROOT);
        return "path:" + ("primary".equalsIgnoreCase(volume)
                ? rel
                : volume.toLowerCase(java.util.Locale.ROOT)
                        + ":" + rel);
    }

    private static byte[] longBytes(long v) {
        byte[] b = new byte[8];
        for (int i = 7; i >= 0; i--) {
            b[i] = (byte) (v & 0xff);
            v >>= 8;
        }
        return b;
    }
}
