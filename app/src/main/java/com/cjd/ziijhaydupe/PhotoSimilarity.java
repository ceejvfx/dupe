package com.cjd.ziijhaydupe;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Perceptual (difference) hash grouping for photos that LOOK
 * alike — burst shots, resized or re-saved copies.
 *
 * SAFETY: this is review-only, forever. Similar is not the
 * same file, so groups built here are Kind.SIMILAR_PHOTO,
 * every file starts unmarked, and nothing in this class can
 * mark, pre-mark or delete anything. Only the exact
 * same-name + same-content rule in DupeEngine pre-marks.
 * Pure Java so the safety behaviour is desktop-tested.
 */
public final class PhotoSimilarity {

    /** Max differing bits (of 64) that still count as similar. */
    public static final int MAX_DISTANCE = 8;

    private PhotoSimilarity() {}

    /**
     * 64-bit difference hash from a 9x8 grayscale grid
     * (row-major, values 0..255): each bit says whether a
     * pixel is brighter than its right neighbour. Resizing,
     * mild recompression and small edits barely move it.
     */
    public static long dHash(int[] gray9x8) {
        if (gray9x8 == null || gray9x8.length < 72) return 0L;
        long hash = 0L;
        int bit = 0;
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                int left = gray9x8[y * 9 + x];
                int right = gray9x8[y * 9 + x + 1];
                if (left > right) hash |= (1L << bit);
                bit++;
            }
        }
        return hash;
    }

    public static int distance(long a, long b) {
        return Long.bitCount(a ^ b);
    }

    public static boolean similar(long a, long b) {
        return distance(a, b) <= MAX_DISTANCE;
    }

    /**
     * Groups photos whose perceptual hashes are within
     * MAX_DISTANCE of each other (union-find, so a chain of
     * near-identical burst shots lands in one group).
     * Files already in an exact group, files without a
     * perceptual hash, and non-photos are excluded by the
     * caller / here. Returned groups are review-only:
     * finishGroup only pre-marks Kind.EXACT, and marks are
     * cleared again defensively below.
     */
    public static List<DupeEngine.Group> groupSimilar(
            List<DupeEngine.FileItem> items,
            java.util.Set<String> excludeUris) {
        List<DupeEngine.FileItem> photos = new ArrayList<>();
        for (DupeEngine.FileItem f : items) {
            if (!f.hasPerceptualHash) continue;
            if (excludeUris != null
                    && excludeUris.contains(f.uriString)) continue;
            photos.add(f);
        }
        int n = photos.size();
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) parent[i] = i;
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                if (similar(photos.get(i).perceptualHash,
                        photos.get(j).perceptualHash)) {
                    union(parent, i, j);
                }
            }
        }
        Map<Integer, List<DupeEngine.FileItem>> byRoot =
                new HashMap<>();
        for (int i = 0; i < n; i++) {
            int root = find(parent, i);
            List<DupeEngine.FileItem> bucket = byRoot.get(root);
            if (bucket == null) {
                bucket = new ArrayList<>();
                byRoot.put(root, bucket);
            }
            bucket.add(photos.get(i));
        }
        List<DupeEngine.Group> out = new ArrayList<>();
        for (List<DupeEngine.FileItem> bucket : byRoot.values()) {
            if (bucket.size() < 2) continue;
            DupeEngine.Group g = new DupeEngine.Group(
                    "similar|" + bucket.get(0).uriString,
                    DupeEngine.Kind.SIMILAR_PHOTO);
            g.files.addAll(bucket);
            DupeEngine.finishGroup(g,
                    DupeEngine.KeeperRule.LARGEST_FILE);
            // Belt and braces: review-only means unmarked,
            // whatever any future edit does to finishGroup.
            for (DupeEngine.FileItem f : g.files) f.marked = false;
            out.add(g);
        }
        return out;
    }

    private static int find(int[] parent, int i) {
        while (parent[i] != i) {
            parent[i] = parent[parent[i]];
            i = parent[i];
        }
        return i;
    }

    private static void union(int[] parent, int a, int b) {
        int ra = find(parent, a);
        int rb = find(parent, b);
        if (ra != rb) parent[rb] = ra;
    }
}
