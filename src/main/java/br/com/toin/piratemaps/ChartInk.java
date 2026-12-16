package br.com.toin.piratemaps;

/** Selects and places engraved motifs in the same world cells at every scale. */
final class ChartInk {
    private static final String[] BROADLEAF = {"oak_round", "grove_oak", "oak_old"};
    private static final String[] EVERGREEN = {"pine_sparse", "grove_pine", "pine_copse"};
    private static final String[] PALMS = {"palm", "grove_palm", "palm_bent"};
    private static final String[] MOUNTAIN = {"ridge_high", "ridge_low", "peak_hook"};
    private static final String[] WATER = {"ripples", "sea_swell", "sea_foam"};

    static void tile(Canvas paper, MapNetwork.Tile tile, int left, int top, int neighbors, int exposed) {
        int code = hash(tile.x(), tile.z());
        int chance = code & 15;
        int jitter = exposed >= 2 ? 1 : 2;
        int x = left + 8 + Math.floorMod(code >>> 9, jitter * 2 + 1) - jitter;
        int y = top + 8 + Math.floorMod(code >>> 17, jitter * 2 + 1) - jitter;
        int variation = code >>> 21;
        switch (tile.symbol()) {
            case "water" -> {
                if (exposed == 4) draw(paper, "ripples", x, y, 14);
                else if (neighbors > 1 && chance < 3) draw(paper, "surf", x, y, 17);
                else if (neighbors > 0 && chance < 12) draw(paper, WATER, variation, x, y, 12 + Math.floorMod(variation, 5));
                if (neighbors >= 3) {
                    int offset = Math.floorMod(variation, 4);
                    paper.hLine(left + offset, left + 3 + offset, top + 3, 0x466C6350);
                    paper.hLine(left + 8 - offset, left + 13 - offset, top + 13, 0x416C6350);
                }
            }
            case "lava" -> {
                if (chance < 11) {
                    paper.hLine(x - 3, x, y - 1, 0xA1804B31);
                    paper.hLine(x, x + 2, y, 0x9A804B31);
                    if (neighbors > 2) paper.hLine(x - 1, x + 3, y + 3, 0x7A804B31);
                }
            }
            case "mountain" -> {
                if (exposed == 4) draw(paper, "ridge_low", x, y, 15);
                else if (chance < 10 + neighbors) draw(paper, MOUNTAIN, variation, x, y, 16 + Math.floorMod(variation, 9));
                if (chance < 5 && neighbors > 1) {
                    paper.hLine(x + 3, x + 5, y + 5, 0x756F512F);
                    paper.hLine(x + 6, x + 8, y + 4, 0x666F512F);
                }
            }
            case "jungle_ridge" -> {
                if (exposed == 4 || chance < 8) draw(paper, MOUNTAIN, variation, x, y, 16 + Math.floorMod(variation, 6));
                else draw(paper, PALMS, variation, x, y, 14 + Math.floorMod(variation, 7));
                if (neighbors >= 2 && chance < 5) draw(paper, PALMS, variation + 1, x + 5, y + 4, 10);
            }
            case "swamp" -> {
                if (exposed == 4 || chance < 7) draw(paper, "reeds", x, y, 13 + Math.floorMod(variation, 5));
                else if (chance < 15) draw(paper, BROADLEAF, variation, x, y, 14 + Math.floorMod(variation, 5));
            }
            case "forest", "taiga", "jungle" -> {
                String biome = tile.biome();
                boolean tropical = tile.symbol().equals("jungle") || biome.contains("jungle") || biome.contains("tropical");
                boolean boreal = tile.symbol().equals("taiga") || biome.contains("taiga") || biome.contains("pine") || biome.contains("spruce");
                String[] grove = tropical ? PALMS : boreal ? EVERGREEN : BROADLEAF;
                if (exposed == 4) draw(paper, grove, 0, x, y, 15);
                else if (chance < 9 + neighbors * 2) {
                    draw(paper, grove, variation, x, y, 15 + Math.floorMod(variation, neighbors >= 2 ? 9 : 5));
                }
                if (neighbors == 4 && chance < 4) draw(paper, grove, variation + 1, x - 5, y + 4, 10);
                else if (neighbors < 3 && chance < 8) speckle(paper, x + 5, y + 4, 0x7C78593A);
            }
            case "sand" -> {
                if (exposed == 4 || chance < (tile.biome().contains("desert") ? 10 : 6)) draw(paper, "sandbank", x, y, 14);
                else if (chance < 9) speckle(paper, x, y, 0x767D5D3C);
            }
            default -> {
                if (exposed == 4 || chance < 5) draw(paper, "meadow", x, y, 12);
                else if (chance < 10) speckle(paper, x, y, 0x6F8A6A47);
            }
        }
    }

    static void landmark(Canvas paper, String type, int x, int y) {
        String art = type.contains("village") || type.contains("settlement") || type.contains("hamlet") ? "village"
                : type.contains("dock") || type.contains("ship") || type.contains("harbor") || type.contains("port") ? "dock" : "fort";
        draw(paper, art, x, y - 3, 23);
    }

    private static void draw(Canvas paper, String[] variants, int choice, int x, int y, int size) {
        draw(paper, variants[Math.floorMod(choice, variants.length)], x, y, size);
    }

    private static void draw(Canvas paper, String art, int x, int y, int size) {
        paper.sprite(art, x - size / 2, y - size / 2, size);
    }

    private static void speckle(Canvas paper, int x, int y, int ink) {
        paper.fill(x - 1, y - 2, x, y - 1, ink);
        paper.fill(x + 1, y, x + 2, y + 1, ink);
        paper.fill(x - 2, y + 1, x - 1, y + 2, ink);
    }

    private static int hash(int x, int z) {
        int seed = x * 0x45d9f3b ^ Integer.rotateLeft(z * 0x27d4eb2d, 13);
        seed = (seed ^ (seed >>> 16)) * 0x45d9f3b;
        return seed ^ (seed >>> 16);
    }

    interface Canvas {
        void fill(int left, int top, int right, int bottom, int color);
        void sprite(String name, int x, int y, int size);

        default void hLine(int from, int to, int y, int color) { fill(from, y, to + 1, y + 1, color); }
        default void vLine(int x, int from, int to, int color) { fill(x, from, x + 1, to + 1, color); }
    }
}
