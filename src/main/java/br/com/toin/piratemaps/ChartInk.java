package br.com.toin.piratemaps;

/** Stamps are native texels. A tile's neighbourhood is a row-major 3x3 bit mask. */
final class ChartInk {
    private static final int NORTH = 2, WEST = 8, EAST = 32, SOUTH = 128;
    private static final int INK = 0xFF673A2A, LIGHT = 0xFFA56D4C;

    static void tile(Canvas out, MapDocument.Terrain cell, int x, int z, int left, int top, int pitch, int mask) {
        int seed = hash(x, z);
        int cx = left + pitch / 2, cy = top + pitch / 2;
        int sides = Integer.bitCount(mask & (NORTH | WEST | SOUTH | EAST));
        String kind = cell.symbol();
        boolean sea = kind.equals("water");
        boolean woods = kind.equals("forest") || kind.equals("taiga") || kind.equals("jungle");
        if (pitch <= 4) {
            if (pitch == 4 && (seed & 3) != 0) {
                cx += Math.floorMod(seed >>> 8, 3) - 1;
                cy += Math.floorMod(seed >>> 11, 3) - 1;
                if (woods) out.sprite("atlas/sapling", cx, cy);
                else if (sea && sides == 4 && (seed & 4) == 0) out.sprite("atlas/ripple", cx, cy);
            }
            return;
        }
        if (sea) {
            if (sides < 2) return;
            // Four staggered bands per 16-texel atlas repeat, even across negative coordinates.
            for (int v = 2; v < pitch; v += 4) {
                int row = Math.floorMod(z * pitch + v, 16) / 4;
                for (int u = 2 + (row & 1) * 4; u < pitch; u += 8) {
                    int wave = hash(x * pitch + u, z * pitch + v);
                    if ((wave & 7) != 0) out.sprite("atlas/wave" + ((wave >>> 5) & 1), left + u, top + v);
                }
            }
            return;
        }
        if (kind.equals("lava")) {
            out.fill(cx - 2, cy, cx + 2, cy + 1, INK);
            out.fill(cx, cy + 1, cx + 3, cy + 2, LIGHT);
            return;
        }
        String profile = ChartTrees.profile(cell);
        String[] species = ChartTrees.species(cell, profile);
        boolean observed = !cell.trees().isEmpty();
        boolean dense = profile.startsWith("dense.") || (observed && woods);
        if (species.length > 0 && dense) {
            vegetation(out, species, x, z, left, top, pitch, mask, seed);
        } else if (species.length > 0 && (observed || (seed & 7) == 0)) {
            out.sprite(ChartTrees.sprite(species[Math.floorMod(seed, species.length)]),
                    cx + Math.floorMod(seed >>> 6, 5) - 2, cy + Math.floorMod(seed >>> 14, 5) - 2);
        } else if (kind.equals("swamp")) {
            vegetation(out, new String[]{"reed"}, x, z, left, top, pitch, mask, seed);
        } else if (kind.equals("plain") && pitch == 16 && (seed & 15) == 4) {
            out.sprite("atlas/shrub", cx, cy);
        }
    }

    private static void vegetation(Canvas out, String[] species, int x, int z, int left, int top,
                                   int pitch, int mask, int seed) {
        String name = ChartTrees.sprite(species[0]);
        boolean reeds = species[0].equals("reed");
        var points = Canopy.pattern(name);
        int count = 0;
        for (int v = 0; v < pitch; v++) {
            int wz = z * pitch + v;
            for (int u = 0; u < pitch; u++) {
                int wx = x * pitch + u;
                if (!points.get(Canopy.index(wx, wz))) continue;
                int h = hash(wx, wz);
                if (reeds && (h & 3) == 0) continue;
                int corner = (v < pitch / 2 ? 0 : 6) + (u < pitch / 2 ? 0 : 2);
                if ((mask & (1 << corner)) == 0 && (h & 7) == 1) continue;
                if ((u < 3 && (mask & WEST) == 0) || (u >= pitch - 3 && (mask & EAST) == 0)
                        || (v < 3 && (mask & NORTH) == 0) || (v >= pitch - 3 && (mask & SOUTH) == 0)) continue;
                String tree = species.length == 1 || (h & 1) == 0 ? name
                        : ChartTrees.sprite(species[1 + Math.floorMod(h >>> 1, species.length - 1)]);
                out.sprite(tree, left + u, top + v);
                count++;
            }
        }
        if (count == 0 && (mask == 0 || (reeds && pitch == 16))) {
            int drift = pitch == 16 ? 5 : 3;
            out.sprite(name, left + pitch / 2 + Math.floorMod(seed, drift) - drift / 2,
                    top + pitch / 2 + Math.floorMod(seed >>> 9, drift) - drift / 2);
        }
    }

    // Grow small stands on a wrapping sheet. The footprint includes the anchor
    // just like ChartArtwork.Coverage, so transparent corners can interlock.
    private static final class Canopy {
        private static final int SIDE = 512, MASK = SIDE - 1;
        private static final java.util.Map<String, java.util.BitSet> PATTERNS = new java.util.concurrent.ConcurrentHashMap<>();

        static int index(int x, int z) { return (z & MASK) * SIDE + (x & MASK); }
        static java.util.BitSet pattern(String name) { return PATTERNS.computeIfAbsent(name, Canopy::pack); }

        private static java.util.BitSet pack(String name) {
            var art = ChartArtwork.loadStamp(name);
            var random = new java.util.Random(0x75C9A31EL);
            var points = new java.util.BitSet(SIDE * SIDE);
            boolean[] blocked = new boolean[SIDE * SIDE];
            int w = art.getWidth(), h = art.getHeight();
            var pixels = new java.util.HashSet<Integer>();
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++)
                if ((art.getRGB(x, y) >>> 24) != 0) pixels.add(y * SIDE + x);
            pixels.add(h / 2 * SIDE + w / 2);
            var conflicts = new java.util.HashSet<Integer>();
            for (int p : pixels) for (int q : pixels) conflicts.add(p - q);
            var neighbours = new java.util.ArrayList<Integer>();
            for (int dz = -h; dz <= h; dz++) for (int dx = -w; dx <= w; dx++) {
                int offset = dz * SIDE + dx;
                if (conflicts.contains(offset)) continue;
                if (conflicts.contains(offset + 1) || conflicts.contains(offset - 1)
                        || conflicts.contains(offset + SIDE) || conflicts.contains(offset - SIDE))
                    neighbours.add(offset);
            }
            int[] excluded = conflicts.stream().mapToInt(Integer::intValue).toArray();
            // Reserve clearings before growing the stands, independent of cell borders.
            for (int row = 0; row < SIDE; row += 64) for (int col = 0; col < SIDE; col += 64) {
                int x = col + 10 + random.nextInt(44), z = row + 10 + random.nextInt(44);
                int rx = 12 + random.nextInt(7), rz = 12 + random.nextInt(7);
                for (int v = -rz; v <= rz; v++) for (int u = -rx; u <= rx; u++)
                    if (u * u * rz * rz + v * v * rx * rx <= rx * rx * rz * rz) blocked[index(x + u, z + v)] = true;
            }
            int[] order = new int[blocked.length];
            for (int i = 0; i < order.length; i++) {
                int j = random.nextInt(i + 1);
                order[i] = order[j];
                order[j] = i;
            }
            for (int pos : order) {
                if (blocked[pos]) continue;
                plant(pos, points, blocked, excluded);
                java.util.Collections.shuffle(neighbours, random);
                for (int offset : neighbours) {
                    int next = shift(pos, offset);
                    if (!blocked[next]) plant(next, points, blocked, excluded);
                }
            }
            return points;
        }

        private static int shift(int pos, int offset) {
            int dz = Math.floorDiv(offset + SIDE / 2, SIDE);
            return index(pos % SIDE + offset - dz * SIDE, pos / SIDE + dz);
        }

        private static void plant(int pos, java.util.BitSet points, boolean[] blocked, int[] excluded) {
            points.set(pos);
            for (int offset : excluded) blocked[shift(pos, offset)] = true;
        }
    }

    static void landmark(Canvas out, String type, int x, int y, int step) {
        if (step > 2) {
            out.sprite("atlas/house", x, y);
            return;
        }
        String art = type.contains("village") || type.contains("settlement") || type.contains("hamlet") ? (step == 1 ? "village" : "cottage")
                : type.contains("dock") || type.contains("ship") || type.contains("harbor") || type.contains("port") ? "dock" : "fort";
        out.sprite("atlas/" + art, x, y - 2);
    }

    static int hash(int x, int z) {
        int seed = x * 0x45d9f3b ^ Integer.rotateLeft(z * 0x27d4eb2d, 13);
        seed = (seed ^ (seed >>> 16)) * 0x45d9f3b;
        return seed ^ (seed >>> 16);
    }

    interface Canvas {
        void fill(int left, int top, int right, int bottom, int color);
        void sprite(String name, int x, int y);
        default void vLine(int x, int from, int to, int color) { fill(x, from, x + 1, to + 1, color); }
    }
}
