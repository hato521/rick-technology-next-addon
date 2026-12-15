package cn.zzydd.ricktechnology.addon.client;

/** Pure layout seam: beta7 halves the previous 2x glyphs/line spacing; anchor/padding stay fixed. */
public final class UniverseHudLayout {
    public static final int SCALE = 1, TOP = 12, LINE = 10, PADDING = 7;
    private UniverseHudLayout() {}
    public static int textY(int top) { return top + 1; }
    public static int wrapWidth(int screenWidth) { return Math.max(1, (screenWidth - 4 * PADDING) / SCALE); }
    public static int bottom(int top, int lines) { return textY(top) + lines * LINE + 2; }
    public static int rowsAvailable(int screenHeight, int top) {
        return Math.max(1, (screenHeight - 4 - textY(top) - 2) / LINE);
    }
    /** Very long aliases/descriptions page instead of escaping the minimum GUI viewport. */
    public static int pageStart(int age, int lineCount, int rows) {
        int pages = Math.max(1, (lineCount + rows - 1) / rows);
        return ((Math.max(0, age) / 80) % pages) * rows;
    }
    /** BTC's >=30M absolute boundary/far-land/code-limit branches are NOT our warning. */
    public static boolean suppressBtcBoundary(boolean showingOurBoundary, long magnitude) {
        return showingOurBoundary && magnitude < 30_000_000L;
    }
}
