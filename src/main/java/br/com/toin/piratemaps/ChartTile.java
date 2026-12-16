package br.com.toin.piratemaps;

/** A world-aligned region at a power-of-two sampling interval. */
record ChartTile(int x, int z, int level) {
    private static final int WORLD_CELLS = 2_000_000;
    static final int MAX_LEVEL = 19;

    static Window fit(MapDocument.Bounds view, int limit) {
        for (int level = 0; ; level++) {
            var window = atLevel(view, level);
            if (window.count() <= limit || level == MAX_LEVEL) return window;
        }
    }

    static Window atLevel(MapDocument.Bounds view, int level) {
        int cells = cells(level);
        return new Window(Math.floorDiv(view.minX(), cells), Math.floorDiv(view.minZ(), cells),
                Math.floorDiv(view.maxX() - 1, cells), Math.floorDiv(view.maxZ() - 1, cells), level);
    }

    static int cells(int level) { return ChartArtwork.SECTION << level; }
    int cells() { return cells(level); }
    int minX() { return x * cells(); }
    int minZ() { return z * cells(); }

    boolean valid() {
        if (level < 0 || level > MAX_LEVEL) return false;
        int min = Math.floorDiv(-WORLD_CELLS, cells()), max = Math.floorDiv(WORLD_CELLS, cells());
        return min <= x && x <= max && min <= z && z <= max;
    }

    MapDocument.Bounds bounds() { return new MapDocument.Bounds(minX(), minZ(), minX() + cells(), minZ() + cells()); }

    record Window(int left, int top, int right, int bottom, int level) {
        long count() { return (right - left + 1L) * (bottom - top + 1L); }
    }
}
