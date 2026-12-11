package com.cjd.ziijhaydupe;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Computes perceptual hashes for scanned photos and groups
 * the ones that look alike. REVIEW-ONLY: the groups come
 * from PhotoSimilarity, which never marks anything, and
 * photos already in an exact-copy group are left out so a
 * file is never listed twice. Fully offline — decoding
 * happens on the phone, thumbnails are never saved.
 */
final class SimilarPhotos {

    /** Cap so a huge library cannot stall a scan forever. */
    static final int MAX_PHOTOS = 3000;

    private SimilarPhotos() {}

    interface Progress {
        void onProgress(String text);
        boolean isCancelled();
    }

    static List<DupeEngine.Group> findSimilar(
            Context ctx, List<DupeEngine.FileItem> items,
            List<DupeEngine.Group> exactGroups,
            Progress progress) {
        Set<String> exclude = new HashSet<>();
        for (DupeEngine.Group g : exactGroups) {
            if (g.kind == DupeEngine.Kind.EXACT) {
                for (DupeEngine.FileItem f : g.files) {
                    exclude.add(f.uriString);
                }
            }
        }
        List<DupeEngine.FileItem> photos = new ArrayList<>();
        for (DupeEngine.FileItem f : items) {
            if (f.fromPath) continue; // shell files: no decode
            if (exclude.contains(f.uriString)) continue;
            if (FileKind.of(f.name) != FileKind.Kind.PHOTO) {
                continue;
            }
            String ext = f.ext;
            if (ext.equals(".svg") || ext.equals(".ico")
                    || ext.equals(".dng") || ext.equals(".raw")
                    || ext.equals(".tiff") || ext.equals(".tif")) {
                continue; // BitmapFactory cannot read these
            }
            photos.add(f);
            if (photos.size() >= MAX_PHOTOS) break;
        }
        ContentResolver cr = ctx.getContentResolver();
        int done = 0;
        for (DupeEngine.FileItem f : photos) {
            if (progress != null && progress.isCancelled()) {
                return new ArrayList<>();
            }
            Long hash = perceptualHash(cr, f);
            if (hash != null) {
                f.perceptualHash = hash;
                f.hasPerceptualHash = true;
            }
            done++;
            if (progress != null
                    && (done % 50 == 0 || done == photos.size())) {
                progress.onProgress(
                        "Checking similar photos\u2026 " + done
                                + " of " + photos.size());
            }
        }
        return PhotoSimilarity.groupSimilar(items, exclude);
    }

    /**
     * Difference hash of one photo: decode downsampled,
     * shrink to 9x8, compare neighbouring brightness.
     * Returns null when the photo cannot be decoded.
     */
    static Long perceptualHash(ContentResolver cr,
                               DupeEngine.FileItem f) {
        Bitmap bmp = null;
        Bitmap small = null;
        try {
            BitmapFactory.Options bounds =
                    new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream in = cr.openInputStream(
                    Uri.parse(f.uriString))) {
                if (in == null) return null;
                BitmapFactory.decodeStream(in, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null;
            }
            int sample = 1;
            while (bounds.outWidth / (sample * 2) >= 72
                    && bounds.outHeight / (sample * 2) >= 64) {
                sample *= 2;
            }
            BitmapFactory.Options opts =
                    new BitmapFactory.Options();
            opts.inSampleSize = sample;
            try (InputStream in = cr.openInputStream(
                    Uri.parse(f.uriString))) {
                if (in == null) return null;
                bmp = BitmapFactory.decodeStream(in, null, opts);
            }
            if (bmp == null) return null;
            small = Bitmap.createScaledBitmap(bmp, 9, 8, true);
            int[] gray = new int[72];
            for (int y = 0; y < 8; y++) {
                for (int x = 0; x < 9; x++) {
                    int px = small.getPixel(x, y);
                    int r = (px >> 16) & 0xFF;
                    int g = (px >> 8) & 0xFF;
                    int b = px & 0xFF;
                    gray[y * 9 + x] =
                            (r * 299 + g * 587 + b * 114) / 1000;
                }
            }
            return PhotoSimilarity.dHash(gray);
        } catch (Exception e) {
            return null;
        } finally {
            if (small != null && small != bmp) small.recycle();
            if (bmp != null) bmp.recycle();
        }
    }
}
