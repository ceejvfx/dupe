package com.cjd.ziijhaydupe;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Groups scanned files into duplicate sets. Only files with
 * identical content (same size + same content hash) AND the
 * same normalized name are real duplicates; same-name files
 * with different content, and identical content under
 * different names, are a separate, opt-in review list and
 * are never pre-marked.
 * Pure Java: the Android layer fills in FileItem rows from
 * MediaStore / SAF and supplies hashes for size-collision
 * candidates (see hashCandidates).
 */
public final class DupeEngine {

    private DupeEngine() {}

    /** One scanned file. uriString is a content:// URI. */
    public static final class FileItem {
        public final String name;
        public final String uriString;
        public final String folder;      // display path / bucket
        public final long size;
        public final long modified;      // epoch millis, 0 if unknown
        public final boolean fromSaf;    // picked-folder file
        /** Shizuku/Root mode: uriString is an absolute path. */
        public final boolean fromPath;
        /**
         * Canonical identity of the physical file, when the
         * scanner knows it (e.g. "msid:123" for a MediaStore
         * row). The same file reached through several
         * collections/folders must only ever count once.
         */
        public final String identity;
        public final String normBase;
        public final String ext;
        /** Quick hash, filled only for candidate-group members. */
        public String quickHash;
        /** Perceptual hash for similar-photo review (never
         *  used to pre-mark: similar is not the same file). */
        public long perceptualHash;
        public boolean hasPerceptualHash;
        /** User selection: true = marked for removal. */
        public boolean marked;

        public FileItem(String name, String uriString, String folder,
                        long size, long modified, boolean fromSaf) {
            this(name, uriString, folder, size, modified, fromSaf,
                    false);
        }

        public FileItem(String name, String uriString, String folder,
                        long size, long modified, boolean fromSaf,
                        boolean fromPath) {
            this(name, uriString, folder, size, modified, fromSaf,
                    fromPath, null);
        }

        public FileItem(String name, String uriString, String folder,
                        long size, long modified, boolean fromSaf,
                        boolean fromPath, String identity) {
            this.name = name == null ? "" : name;
            this.uriString = uriString;
            this.folder = folder == null ? "" : folder;
            this.size = size;
            this.modified = modified;
            this.fromSaf = fromSaf;
            this.fromPath = fromPath;
            this.identity = identity;
            this.normBase = NameNormalizer.normalizeBase(this.name);
            this.ext = NameNormalizer.extensionOf(this.name);
        }
    }

    /**
     * Which copy is suggested as the keeper. Ordinal order is
     * the Settings order and the persisted preference value.
     */
    public enum KeeperRule {
        /** Highest copy number: "(2)" beats "(1)" beats plain. */
        LATEST_COPY,
        /** Plainest name: no number or copy mark. */
        CLEANEST_NAME,
        /** Latest modified date. */
        NEWEST_FILE,
        /** Biggest file. */
        LARGEST_FILE;

        public static KeeperRule fromPref(int v) {
            KeeperRule[] all = values();
            return v >= 0 && v < all.length ? all[v] : LATEST_COPY;
        }
    }

    public enum Kind {
        /** Identical content AND same normalized name (name
         *  variants like "1. Example.mp3" / "Example(2).mp3"
         *  count). The only real, actionable duplicates. */
        EXACT,
        /** Same normalized name + extension, but different (or
         *  unverified) content. Review only, never pre-marked. */
        SAME_NAME,
        /** Identical content under genuinely different names.
         *  The name is often the identity (icon packs, app
         *  assets), so review only, never pre-marked. */
        SAME_CONTENT,
        /** Same normalized name, different extensions and
         *  different content. Review only, never pre-marked. */
        DIFF_TYPE,
        /** Photos that look alike (perceptual hash). Similar
         *  is NOT the same file: review only, never
         *  pre-marked, never auto-deleted. */
        SIMILAR_PHOTO
    }

    public static final class Group {
        public final String key;
        public final Kind kind;
        public final List<FileItem> files = new ArrayList<>();
        /** Index into files of the suggested keeper. */
        public int keeperIndex;
        /** True once the user picked the keeper by hand; the
         *  keeper-rule setting then leaves this group alone. */
        public boolean keeperManual;

        Group(String key, Kind kind) {
            this.key = key;
            this.kind = kind;
        }

        public FileItem keeper() {
            return files.get(keeperIndex);
        }

        public long markedBytes() {
            long sum = 0;
            for (FileItem f : files) if (f.marked) sum += f.size;
            return sum;
        }

        public int markedCount() {
            int n = 0;
            for (FileItem f : files) if (f.marked) n++;
            return n;
        }

        /**
         * "Exact copy" is only claimed when every marked file has
         * the same size AND the same quick hash as the keeper.
         */
        public boolean allMarkedExact() {
            FileItem k = keeper();
            if (k.quickHash == null) return false;
            boolean any = false;
            for (FileItem f : files) {
                if (!f.marked) continue;
                any = true;
                if (f.size != k.size || !k.quickHash.equals(f.quickHash)) {
                    return false;
                }
            }
            return any;
        }

        public boolean fileIsExact(FileItem f) {
            FileItem k = keeper();
            return f != k && k.quickHash != null
                    && f.size == k.size
                    && k.quickHash.equals(f.quickHash);
        }
    }

    /**
     * Files worth hashing: every file whose size is shared by
     * at least one other file. Identical content requires an
     * identical size, so files with a unique size can never be
     * exact duplicates and are never read. Zero-byte files are
     * skipped (all empty files are "identical"; grouping them
     * would only invite deleting placeholders).
     */
    public static List<FileItem> hashCandidates(List<FileItem> items) {
        return hashCandidates(items, true);
    }

    /**
     * When different-name matches are not being shown, only
     * files that could be exact duplicates are worth reading:
     * same normalized name, same extension and same size.
     * Hashing every same-size file on the phone (large videos
     * included) just to hide the result is wasted work.
     */
    public static List<FileItem> hashCandidates(List<FileItem> items,
                                                boolean includeDifferentNames) {
        Map<String, Integer> counts = new HashMap<>();
        for (FileItem f : items) {
            if (f.size <= 0) continue;
            String key = includeDifferentNames
                    ? Long.toString(f.size)
                    : f.normBase + "|" + f.ext + "|" + f.size;
            Integer n = counts.get(key);
            counts.put(key, n == null ? 1 : n + 1);
        }
        List<FileItem> out = new ArrayList<>();
        for (FileItem f : items) {
            if (f.size <= 0) continue;
            String key = includeDifferentNames
                    ? Long.toString(f.size)
                    : f.normBase + "|" + f.ext + "|" + f.size;
            if (counts.get(key) > 1) out.add(f);
        }
        return out;
    }

    /**
     * Builds duplicate groups. Exact groups (same size + same
     * content hash + same normalized name) are the only real
     * duplicates and the only groups with pre-marked extras.
     * When showSameName is on, review groups are appended,
     * unmarked: identical content under different names, files
     * that merely share a normalized name with different
     * content, and same name across extensions. Requires
     * quickHash to be filled for hashCandidates(items) first;
     * files without a hash can never join an exact group.
     */
    public static List<Group> group(List<FileItem> items,
                                    boolean showSameName) {
        return group(items, showSameName, KeeperRule.LATEST_COPY);
    }

    /**
     * Every key that identifies the same physical file, however
     * it was reached: MediaStore row id (the same row appears
     * in the Music, Downloads and Files collections under
     * different URIs), canonical shared-storage path (Root walk
     * vs SAF document id vs MediaStore relative path), and the
     * raw URI/path itself.
     */
    public static List<String> identityKeys(FileItem f) {
        List<String> keys = new ArrayList<>();
        boolean hasPathIdentity = false;
        if (f.identity != null && !f.identity.isEmpty()) {
            // One item can carry several identities joined by
            // "|" (e.g. "msid:123|path:music/song.mp3").
            for (String part : f.identity.split("\\|")) {
                if (part.isEmpty()) continue;
                keys.add(part);
                if (part.startsWith("path:")) hasPathIdentity = true;
            }
        }
        String u = f.uriString == null ? "" : f.uriString;
        String rel = sharedRelativePath(u);
        if (rel != null) {
            keys.add("path:" + rel.toLowerCase(java.util.Locale.ROOT));
        } else if (u.startsWith("content://media/")) {
            int slash = u.lastIndexOf('/');
            String tail = slash >= 0 ? u.substring(slash + 1) : "";
            if (tail.matches("\\d+")) keys.add("msid:" + tail);
        } else if (u.contains("/document/")) {
            String docId = u.substring(
                    u.lastIndexOf("/document/") + "/document/".length());
            try {
                docId = java.net.URLDecoder.decode(docId, "UTF-8");
            } catch (Exception ignored) {
            }
            int colon = docId.indexOf(':');
            if (colon >= 0 && colon < docId.length() - 1) {
                // Keep the volume in the key for non-primary
                // storage: "Download/Song.mp3" on an SD card is
                // a different file from the same path internally.
                String volume = docId.substring(0, colon);
                String docRel = docId.substring(colon + 1)
                        .toLowerCase(java.util.Locale.ROOT);
                keys.add("path:" + ("primary".equalsIgnoreCase(volume)
                        ? docRel
                        : volume.toLowerCase(java.util.Locale.ROOT)
                                + ":" + docRel));
            }
        }
        // Folder+name bridges the same file seen through
        // MediaStore, SAF and a Root walk — but only when the
        // folder is a real relative path. Collection labels
        // ("Music", "Downloads", ...) are not folders: two
        // different files in different real folders would
        // collide and one would silently vanish from results.
        // Items with an explicit path identity do not need the
        // bridge (and it could collide across volumes).
        if (!hasPathIdentity && !f.folder.isEmpty()
                && !isCollectionLabel(f.folder)) {
            keys.add("path:" + (f.folder + "/" + f.name)
                    .toLowerCase(java.util.Locale.ROOT));
        }
        if (!u.isEmpty()) keys.add("uri:" + u);
        return keys;
    }

    private static boolean isCollectionLabel(String folder) {
        return folder.equals("Picked folder")
                || folder.equals("Music")
                || folder.equals("Photos")
                || folder.equals("Videos")
                || folder.equals("Downloads")
                || folder.equals("Storage");
    }

    /**
     * True when any folder segment is a hidden folder (name
     * starts with ".", e.g. ".aceself/app_icon_bk"). Hidden
     * folders hold app-internal backups whose filenames are
     * their identity, so scans skip them by default.
     */
    public static boolean isHiddenFolderPath(String folder) {
        if (folder == null || folder.isEmpty()) return false;
        for (String seg : folder.split("/")) {
            if (seg.length() > 1 && seg.startsWith(".")) {
                return true;
            }
        }
        return false;
    }

    /** "/sdcard/Download/a.mp3" -> "Download/a.mp3", else null. */
    private static String sharedRelativePath(String path) {
        if (path.startsWith("/storage/emulated/0/")) {
            return path.substring("/storage/emulated/0/".length());
        }
        if (path.startsWith("/sdcard/")) {
            return path.substring("/sdcard/".length());
        }
        return null;
    }

    /**
     * Drops entries that are the same physical file seen again
     * through another collection or folder, keeping the first.
     * Also clears every mark: a fresh scan/regroup starts from
     * the keeper suggestions, never from a previous scan's
     * marks.
     */
    public static List<FileItem> dedupeItems(List<FileItem> items) {
        List<FileItem> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (FileItem f : items) {
            List<String> keys = identityKeys(f);
            boolean dup = false;
            for (String k : keys) {
                if (seen.contains(k)) { dup = true; break; }
            }
            if (dup) continue;
            seen.addAll(keys);
            f.marked = false;
            out.add(f);
        }
        return out;
    }

    public static List<Group> group(List<FileItem> items,
                                    boolean showSameName,
                                    KeeperRule rule) {
        items = dedupeItems(items);
        List<Group> out = new ArrayList<>();
        Map<String, Boolean> claimed = new HashMap<>();

        // 1. Exact duplicates: identical size + content hash
        //    AND the same normalized name. Name variants like
        //    "1. Example.mp3" / "Example(2).mp3" share a
        //    normalized name and group together; identical
        //    bytes under genuinely different names do NOT —
        //    the filename is often the identity (icon-pack
        //    backups like signalbar_g.png / wifibar_a.png),
        //    and deleting those breaks the pack.
        Map<String, List<FileItem>> byContent =
                new LinkedHashMap<>();
        for (FileItem f : items) {
            if (f.size <= 0 || f.quickHash == null) continue;
            String key = f.size + "|" + f.quickHash;
            List<FileItem> bucket = byContent.get(key);
            if (bucket == null) {
                bucket = new ArrayList<>();
                byContent.put(key, bucket);
            }
            bucket.add(f);
        }
        List<List<FileItem>> sameContentReview =
                new ArrayList<>();
        for (Map.Entry<String, List<FileItem>> e
                : byContent.entrySet()) {
            List<FileItem> bucket = e.getValue();
            if (bucket.size() < 2) continue;
            Map<String, List<FileItem>> byName =
                    new LinkedHashMap<>();
            for (FileItem f : bucket) {
                String nk = f.normBase + "|" + f.ext;
                List<FileItem> part = byName.get(nk);
                if (part == null) {
                    part = new ArrayList<>();
                    byName.put(nk, part);
                }
                part.add(f);
            }
            List<FileItem> leftovers = new ArrayList<>();
            for (Map.Entry<String, List<FileItem>> p
                    : byName.entrySet()) {
                if (p.getValue().size() >= 2
                        && !p.getKey().startsWith("|")) {
                    Group g = new Group(
                            e.getKey() + "|" + p.getKey(),
                            Kind.EXACT);
                    g.files.addAll(p.getValue());
                    finishGroup(g, rule);
                    out.add(g);
                    for (FileItem f : g.files) {
                        claimed.put(f.uriString, Boolean.TRUE);
                    }
                } else {
                    leftovers.addAll(p.getValue());
                }
            }
            // Identical content, different names: review only,
            // and only when at least two such files remain (a
            // lone leftover beside an exact group stays hidden).
            if (leftovers.size() >= 2) {
                sameContentReview.add(leftovers);
            }
        }
        if (showSameName) {
            for (List<FileItem> leftovers : sameContentReview) {
                Group g = new Group(
                        "content|" + leftovers.get(0).size + "|"
                                + leftovers.get(0).quickHash,
                        Kind.SAME_CONTENT);
                g.files.addAll(leftovers);
                finishGroup(g, rule);
                out.add(g);
                for (FileItem f : g.files) {
                    claimed.put(f.uriString, Boolean.TRUE);
                }
            }
        }

        if (showSameName) {
            // 2. Same normalized name + extension, different
            //    content (or content that could not be read).
            //    Review only: nothing is pre-marked.
            Map<String, Group> byKey = new LinkedHashMap<>();
            for (FileItem f : items) {
                if (f.normBase.isEmpty()
                        || claimed.containsKey(f.uriString)) {
                    continue;
                }
                String key = f.normBase + "|" + f.ext;
                Group g = byKey.get(key);
                if (g == null) {
                    g = new Group(key, Kind.SAME_NAME);
                    byKey.put(key, g);
                }
                g.files.add(f);
            }
            for (Group g : byKey.values()) {
                if (g.files.size() < 2) continue;
                finishGroup(g, rule);
                out.add(g);
                for (FileItem f : g.files) {
                    claimed.put(f.uriString, Boolean.TRUE);
                }
            }

            // 3. Same normalized name across extensions,
            //    different content. Also review only.
            Map<String, Group> byBase = new LinkedHashMap<>();
            for (FileItem f : items) {
                if (f.normBase.isEmpty()
                        || claimed.containsKey(f.uriString)) {
                    continue;
                }
                Group g = byBase.get(f.normBase);
                if (g == null) {
                    g = new Group(f.normBase, Kind.DIFF_TYPE);
                    byBase.put(f.normBase, g);
                }
                g.files.add(f);
            }
            for (Group g : byBase.values()) {
                if (g.files.size() < 2) continue;
                // Must really span at least two extensions.
                String first = g.files.get(0).ext;
                boolean mixed = false;
                for (FileItem f : g.files) {
                    if (!f.ext.equals(first)) { mixed = true; break; }
                }
                if (!mixed) continue;
                finishGroup(g, rule);
                out.add(g);
            }
        }

        // Exact groups first (biggest space win first), then
        // same-name review groups, then different-type.
        Collections.sort(out, new Comparator<Group>() {
            @Override public int compare(Group a, Group b) {
                if (a.kind != b.kind) {
                    return a.kind.ordinal() - b.kind.ordinal();
                }
                long d = Long.compare(
                        b.markedBytes(), a.markedBytes());
                if (d != 0) return (int) d;
                return Long.compare(totalBytes(b), totalBytes(a));
            }
        });
        return out;
    }

    private static long totalBytes(Group g) {
        long sum = 0;
        for (FileItem f : g.files) sum += f.size;
        return sum;
    }

    /** Best keeper first, by the chosen rule. */
    static Comparator<FileItem> keeperComparator(final KeeperRule rule) {
        return new Comparator<FileItem>() {
            @Override public int compare(FileItem a, FileItem b) {
                int d;
                switch (rule) {
                    case LATEST_COPY:
                        // "Example(2)" beats "Example(1)" beats
                        // "Example"; then newest, then largest.
                        d = Long.compare(
                                NameNormalizer.copyNumber(b.name),
                                NameNormalizer.copyNumber(a.name));
                        if (d != 0) return d;
                        d = Long.compare(b.modified, a.modified);
                        if (d != 0) return d;
                        d = Long.compare(b.size, a.size);
                        if (d != 0) return d;
                        break;
                    case NEWEST_FILE:
                        d = Long.compare(b.modified, a.modified);
                        if (d != 0) return d;
                        d = Long.compare(b.size, a.size);
                        if (d != 0) return d;
                        d = Integer.compare(
                                NameNormalizer.decorationScore(a.name),
                                NameNormalizer.decorationScore(b.name));
                        if (d != 0) return d;
                        break;
                    case LARGEST_FILE:
                        d = Long.compare(b.size, a.size);
                        if (d != 0) return d;
                        d = Long.compare(b.modified, a.modified);
                        if (d != 0) return d;
                        d = Integer.compare(
                                NameNormalizer.decorationScore(a.name),
                                NameNormalizer.decorationScore(b.name));
                        if (d != 0) return d;
                        break;
                    case CLEANEST_NAME:
                    default:
                        d = Integer.compare(
                                NameNormalizer.decorationScore(a.name),
                                NameNormalizer.decorationScore(b.name));
                        if (d != 0) return d;
                        d = Long.compare(b.size, a.size);
                        if (d != 0) return d;
                        long am = a.modified == 0
                                ? Long.MAX_VALUE : a.modified;
                        long bm = b.modified == 0
                                ? Long.MAX_VALUE : b.modified;
                        d = Long.compare(am, bm);
                        if (d != 0) return d;
                        break;
                }
                return a.name.compareToIgnoreCase(b.name);
            }
        };
    }

    /**
     * Sorts a group best-keeper-first by the rule. Only EXACT
     * groups get pre-marked extras: same-name files with
     * different content are never marked for removal unless
     * the user marks them by hand.
     */
    static void finishGroup(Group g, KeeperRule rule) {
        Collections.sort(g.files, keeperComparator(rule));
        g.keeperIndex = 0;
        for (int i = 0; i < g.files.size(); i++) {
            g.files.get(i).marked =
                    g.kind == Kind.EXACT && i != g.keeperIndex;
        }
    }

    /**
     * Re-suggests keepers for existing groups after the keeper
     * rule changes — no rescan needed. Groups where the user
     * already picked a keeper by hand are left untouched, and
     * the user's other mark/unmark choices are preserved: only
     * the old and new keeper swap their marks.
     */
    public static void resuggestKeepers(List<Group> groups,
                                        KeeperRule rule) {
        for (Group g : groups) {
            if (g.keeperManual || g.files.size() < 2) continue;
            FileItem oldKeeper = g.keeper();
            Collections.sort(g.files, keeperComparator(rule));
            g.keeperIndex = 0;
            FileItem newKeeper = g.keeper();
            if (newKeeper != oldKeeper) {
                newKeeper.marked = false;
                if (g.kind == Kind.EXACT && !oldKeeper.marked
                        && g.markedCount() < g.files.size() - 1) {
                    oldKeeper.marked = true;
                }
            }
        }
    }

    /** Keepers to rename to their clean name after a removal. */
    public static final class RenamePlan {
        public final List<FileItem> toRename = new ArrayList<>();
        /** Keepers skipped because the clean name is still taken. */
        public int skippedCollision;
    }

    /**
     * After copies were removed, which keepers should be renamed
     * to their clean name ("Example(2).mp3" -> "Example.mp3")?
     * Only groups where a copy was actually removed, only when
     * the keeper's name is not already clean, and only when the
     * clean name is free in that folder among the files that
     * remain — a name still held by another remaining file
     * (user kept two copies, partial failure) is never
     * overwritten; that keeper is counted as skipped.
     */
    public static RenamePlan planKeeperRenames(
            List<Group> groups,
            java.util.Set<String> removedUris,
            List<FileItem> scanned) {
        RenamePlan plan = new RenamePlan();
        java.util.Set<String> claimedTargets =
                new java.util.HashSet<>();
        for (Group g : groups) {
            boolean removedHere = false;
            for (FileItem f : g.files) {
                if (removedUris.contains(f.uriString)) {
                    removedHere = true;
                    break;
                }
            }
            if (!removedHere) continue;
            FileItem keeper = g.keeper();
            if (removedUris.contains(keeper.uriString)) continue;
            String target = NameNormalizer.fullCleanName(keeper.name);
            if (target == null) continue;
            String targetKey = keeper.folder + "|"
                    + target.toLowerCase(java.util.Locale.ROOT);
            boolean taken = claimedTargets.contains(targetKey);
            if (!taken) {
                for (FileItem f : scanned) {
                    if (removedUris.contains(f.uriString)) continue;
                    if (f.uriString.equals(keeper.uriString)) {
                        continue;
                    }
                    if (f.folder.equals(keeper.folder)
                            && f.name.equalsIgnoreCase(target)) {
                        taken = true;
                        break;
                    }
                }
            }
            if (taken) {
                plan.skippedCollision++;
            } else {
                claimedTargets.add(targetKey);
                plan.toRename.add(keeper);
            }
        }
        return plan;
    }

    /**
     * Makes a file the keeper: it is unmarked, and if that would
     * leave nothing marked the previous keeper becomes marked,
     * so a group always keeps at least one copy and the action
     * stays meaningful.
     */
    public static void setKeeper(Group g, int index) {
        if (index < 0 || index >= g.files.size()) return;
        int old = g.keeperIndex;
        g.keeperIndex = index;
        g.keeperManual = true;
        g.files.get(index).marked = false;
        // Only exact groups auto-mark the old keeper; in
        // same-name review groups nothing is ever marked
        // unless the user marks it by hand.
        if (g.kind == Kind.EXACT && g.markedCount() == 0
                && old != index) {
            g.files.get(old).marked = true;
        }
    }

    /**
     * Toggles one file's mark. Refuses (returns false) when the
     * toggle would mark every copy in the group — at least one
     * copy always stays.
     */
    public static boolean toggleMarked(Group g, FileItem f) {
        if (!f.marked && g.markedCount() >= g.files.size() - 1) {
            return false;
        }
        f.marked = !f.marked;
        if (f.marked && g.files.indexOf(f) == g.keeperIndex) {
            // Keeper got marked: hand the keeper role to the
            // first unmarked file.
            for (int i = 0; i < g.files.size(); i++) {
                if (!g.files.get(i).marked) {
                    g.keeperIndex = i;
                    g.keeperManual = true;
                    break;
                }
            }
        }
        return true;
    }
}
