package br.com.toin.piratemaps;

/** Native, two-tone ground textures. Each 8x8 patch contains at most one mark.
 * The quiet areas are deliberate: the darker ink belongs to the landmarks. */
enum GroundTexture {
    MEADOW("  .  /+ . ./ + + ", "   . / . + /  +  ", " .  ./  + +", " . . /  +  "),
    FLOWERS(" . . /  +  ", "  .  / .+. /  .  ", " .  ./ + + ", "  . / . +"),
    LEAVES("  .. / ++  ", " . . /  +  ", " .  ./  ++ ", "  . / +  "),
    NEEDLES(" .   /  + .", "   . /  +  / .   ", " . . / +  +", "  . /.+  "),
    FERNS(" . . /  + ./ .+  ", ".   ./ + + /  +  ", "  .. / +  .", " . . /  +  "),
    MARSH(" . . / + + /..  .", "  .  / .+ .", " .  ./  ++ ", " .. ."),
    DRY("  .  /. +  / +  .", " . . /  +  ", ".  . / +   ", " .. ."),
    SAND(" .  ./   . ", "  .. / .   ", " .  .", " .   /   . "),
    SCREE("  .  / + . ", " ..  /    .", " .  ./  +  ", "  . /.+  "),
    SNOW("  . / .  ", " .  .", " .. ", " .   /    .");

    private final int[][] marks = new int[4][8 * 8];

    GroundTexture(String... motifs) {
        for (int variant = 0; variant < motifs.length; variant++) {
            String[] rows = motifs[variant].split("/");
            for (int y = 0; y < rows.length; y++) for (int x = 0; x < rows[y].length(); x++) {
                marks[variant][y * 8 + x] = switch (rows[y].charAt(x)) {
                    case '+' -> 0xFFC9956B;
                    case '.' -> 0xFFDCB587;
                    default -> 0;
                };
            }
        }
    }

    static GroundTexture of(MapDocument.Terrain cell) {
        String kind = cell.symbol(), path = cell.biome();
        if (kind.equals("water") || kind.equals("lava")) return null;
        if (path.contains("snow") || path.contains("frozen") || path.contains("ice_spikes")) return SNOW;
        if (kind.equals("sand")) return SAND;
        if (kind.equals("swamp") || path.contains("bayou")) return MARSH;
        if (kind.equals("jungle") || kind.equals("jungle_ridge") || path.contains("jungle")) return FERNS;
        if (kind.equals("mountain") || path.contains("stony")) return SCREE;
        if (kind.equals("taiga") || path.contains("taiga") || path.contains("spruce")) return NEEDLES;
        if (path.contains("flower") || path.contains("cherry") || path.contains("meadow")) return FLOWERS;
        if (path.contains("savanna") || path.contains("badlands") || path.contains("dry")) return DRY;
        return kind.equals("forest") ? LEAVES : MEADOW;
    }

    int sample(int x, int z, int pitch, int paper) {
        int seed = ChartInk.hash((x >> 3) + 137, (z >> 3) - 59);
        if ((seed & 7) < (pitch == 16 ? 2 : 4)) return paper;
        int u = (x & 7) - (seed >>> 3 & 3);
        int v = (z & 7) - (seed >>> 5 & 3) - 1;
        if (u < 0 || v < 0) return paper;
        int ink = marks[seed >>> 7 & 3][v * 8 + u];
        return ink == 0 ? paper : ink;
    }
}
