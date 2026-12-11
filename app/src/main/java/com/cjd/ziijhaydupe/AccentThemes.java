package com.cjd.ziijhaydupe;

/**
 * Accent colour choices. The matching theme overlays live
 * in res/values/themes.xml (Accent.Blue, Accent.Violet,
 * ...); these values are for the Settings swatches and
 * must stay in step with the overlays. Pure Java.
 */
public final class AccentThemes {

    private AccentThemes() {}

    public static final String[] NAMES = {
            "Blue", "Violet", "Green", "Orange", "Pink"};

    /** Swatch colour per accent (light-theme value). */
    public static final int[] SWATCH = {
            0xFF007AFF, 0xFF7D4CFF, 0xFF1FA855,
            0xFFF26A00, 0xFFE5488C};

    public static int normalize(int pref) {
        return pref >= 0 && pref < NAMES.length ? pref : 0;
    }
}
