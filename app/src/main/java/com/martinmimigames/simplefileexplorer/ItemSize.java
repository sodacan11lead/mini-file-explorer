package com.martinmimigames.simplefileexplorer;

/**
 * Presets for the file list density: icon box, thumbnail size and file name.
 */
public final class ItemSize {
    public static final int COMPACT = 0;
    public static final int NORMAL = 1;
    public static final int LARGE = 2;
    public static final int EXTRA_LARGE = 3;
    public static final int DEFAULT = NORMAL;

    private static final int[] ICON_DP = {32, 40, 52, 64};
    private static final int[] PADDING_DP = {6, 8, 12, 18};
    private static final int[] TEXT_SP = {13, 15, 17, 20};
    private static final String[] LABELS = {"Compact", "Normal", "Large", "Extra large"};

    private ItemSize() {
    }

    public static int clamp(int value) {
        return value < 0 ? 0 : Math.min(value, ICON_DP.length - 1);
    }

    public static int next(int value) {
        return (clamp(value) + 1) % ICON_DP.length;
    }

    public static String label(int value) {
        return LABELS[clamp(value)];
    }

    public static int iconDp(int value) {
        return ICON_DP[clamp(value)];
    }

    public static int paddingDp(int value) {
        return PADDING_DP[clamp(value)];
    }

    public static int textSp(int value) {
        return TEXT_SP[clamp(value)];
    }

    public static int rowMinHeightDp(int value) {
        return iconDp(value) + 12;
    }

    public static int indicatorHeightDp(int value) {
        return Math.max(24, iconDp(value) * 3 / 5);
    }

    public static int cornerRadiusDp(int value) {
        return Math.max(5, iconDp(value) / 6);
    }
}
