package com.cjd.ziijhaydupe;

import java.util.Locale;

/**
 * What kind of file something is, from its extension. Drives
 * the badge on duplicate group cards ("Music · MP3") and the
 * filter chips on the Groups tab. Pure Java.
 */
public final class FileKind {

    private FileKind() {}

    public enum Kind {
        MUSIC("Music"),
        PHOTO("Photo"),
        VIDEO("Video"),
        DOCUMENT("Document"),
        ARCHIVE("Archive"),
        APP("App"),
        OTHER("Other");

        public final String label;

        Kind(String label) {
            this.label = label;
        }
    }

    public static Kind of(String fileName) {
        String ext = extOf(fileName);
        switch (ext) {
            case "mp3": case "m4a": case "aac": case "flac":
            case "ogg": case "opus": case "wav": case "wma":
            case "amr": case "mid": case "midi": case "aiff":
            case "alac": case "ape": case "dsf":
                return Kind.MUSIC;
            case "jpg": case "jpeg": case "png": case "gif":
            case "webp": case "bmp": case "heic": case "heif":
            case "avif": case "tiff": case "tif": case "svg":
            case "ico": case "dng": case "raw":
                return Kind.PHOTO;
            case "mp4": case "mkv": case "avi": case "mov":
            case "webm": case "3gp": case "wmv": case "flv":
            case "mpg": case "mpeg": case "m4v": case "ts":
                return Kind.VIDEO;
            case "pdf": case "doc": case "docx": case "xls":
            case "xlsx": case "ppt": case "pptx": case "txt":
            case "md": case "rtf": case "odt": case "ods":
            case "odp": case "csv": case "epub": case "mobi":
                return Kind.DOCUMENT;
            case "zip": case "rar": case "7z": case "tar":
            case "gz": case "bz2": case "xz": case "zst":
            case "iso": case "img":
                return Kind.ARCHIVE;
            case "apk": case "apks": case "xapk": case "aab":
                return Kind.APP;
            default:
                return Kind.OTHER;
        }
    }

    /** Extension without the dot, lowercase ("" if none). */
    private static String extOf(String fileName) {
        String e = NameNormalizer.extensionOf(fileName);
        return e.startsWith(".") ? e.substring(1) : e;
    }

    /** "Music · MP3" for a file; just "Other" with no extension. */
    public static String badge(String fileName) {
        Kind k = of(fileName);
        String ext = extOf(fileName);
        if (ext.isEmpty()) return k.label;
        return k.label + " \u00B7 "
                + ext.toUpperCase(Locale.ROOT);
    }

    /**
     * Filter-chip buckets on the Groups tab. Archive, App and
     * Other all land in the "Other" chip so the chip row stays
     * short enough for a phone screen.
     */
    public enum Filter {
        ALL("All"),
        MUSIC("Music"),
        PHOTOS("Photos"),
        VIDEOS("Videos"),
        DOCUMENTS("Documents"),
        OTHER("Other");

        public final String label;

        Filter(String label) {
            this.label = label;
        }

        public boolean matches(Kind k) {
            switch (this) {
                case ALL: return true;
                case MUSIC: return k == Kind.MUSIC;
                case PHOTOS: return k == Kind.PHOTO;
                case VIDEOS: return k == Kind.VIDEO;
                case DOCUMENTS: return k == Kind.DOCUMENT;
                default:
                    return k == Kind.ARCHIVE || k == Kind.APP
                            || k == Kind.OTHER;
            }
        }
    }
}
