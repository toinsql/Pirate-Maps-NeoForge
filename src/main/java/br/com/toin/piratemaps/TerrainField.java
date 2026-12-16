package br.com.toin.piratemaps;

import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.Arrays;

/** Continuous, world-seeded terrain inks. Cells are samples at their centers, rather than independently painted squares. */
final class TerrainField {
    private static final int EMPTY = 0;
    private static final int WATER = 1;
    private static final int SAND = 2;
    private static final int PLAINS = 3;
    private static final int FOREST = 4;
    private static final int HIGHLAND = 5;
    private static final int LAVA = 6;
    private static final int[] COLORS = {0, 0x8C9B94, 0xD2A963, 0xBFB078, 0x8F9666, 0xAC7E58, 0xAD5A3E};
    private static final double[] STRENGTH = {0, 0.26, 0.23, 0.07, 0.24, 0.29, 0.46};
    private static final int CELL = ChartArtwork.PIXELS_PER_CELL;
    static final int SAMPLE_MARGIN = 3;
    private static final double DISCOVERY_EDGE = 0.56;

    private final int[][] samples;
    private final int[][] openEdges;
    private final int minCellX;
    private final int minCellZ;
    private final MapDocument.Bounds paper;
    private final PaperShape cutPaper;

    TerrainField(MapDocument map, int sectionX, int sectionZ) {
        this(map, sectionX, sectionZ, ChartArtwork.SECTION, 1);
    }

    TerrainField(MapDocument map, int sectionX, int sectionZ, int cells, int step) {
        int margin = SAMPLE_MARGIN + step - 1;
        minCellX = sectionX - margin;
        minCellZ = sectionZ - margin;
        paper = map.paper;
        boolean intact = map.sheet().sameOutline(PaperShape.rectangle(paper));
        var paperGrid = intact || step > 1 ? null : new Path2D.Double();
        int size = cells + margin * 2;
        samples = new int[size][size];
        openEdges = new int[size][size];
        for (int z = 0; z < size; z++) {
            for (int x = 0; x < size; x++) {
                var cell = new MapDocument.Cell(minCellX + x, minCellZ + z, MapDocument.SURFACE);
                if (!map.covers(cell)) continue;
                if (paperGrid != null) paperGrid.append(new Rectangle2D.Double(cell.x(), cell.z(), 1, 1), false);
                var terrain = map.terrain.get(cell);
                if (terrain == null) continue;
                samples[z][x] = category(terrain);
            }
        }
        cutPaper = intact ? null : paperGrid != null ? PaperShape.painted(paperGrid)
                : localContour(map, sectionX, sectionZ, cells, margin);
        for (int z = 1; z < size - 1; z++) {
            for (int x = 1; x < size - 1; x++) {
                if (samples[z][x] == EMPTY) continue;
                int mask = 0;
                for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                    if (samples[z + dz][x + dx] == EMPTY) mask |= 1 << ((dz + 1) * 3 + dx + 1);
                }
                openEdges[z][x] = mask;
            }
        }
    }

    PaperShape cutPaper() { return cutPaper; }

    Path2D paint(BufferedImage result, BufferedImage grain, int worldX, int worldZ, int margin) {
        return paint(result, grain, worldX, worldZ, margin, 1);
    }

    Path2D paint(BufferedImage result, BufferedImage grain, int worldX, int worldZ, int margin, int step) {
        var pixels = ((DataBufferInt) result.getRaster().getDataBuffer()).getData();
        int width = result.getWidth(), height = result.getHeight();
        double contrast = step >= 8 ? 1.8 : step >= 4 ? 1.35 : 1;
        double[] weights = new double[COLORS.length];
        var discovered = new Path2D.Double();
        for (int z = 0; z < height; z++) {
            int start = -1;
            for (int x = 0; x < width; x++) {
                int sx = worldX + x * step + step / 2, sz = worldZ + z * step + step / 2;
                int base = paperColor(grain, paper, sx, sz);
                double coverage = 0, outline = 0;
                if (cutPaper == null || cutPaper.contains((sx + 0.5) / CELL, (sz + 0.5) / CELL)) {
                    outline = outlineAt(sx, sz);
                }
                if (outline > DISCOVERY_EDGE - 0.07) {
                    Arrays.fill(weights, 0);
                    sample(sx, sz, weights);
                    coverage = 1 - weights[EMPTY];
                }
                boolean visible = outline >= DISCOVERY_EDGE;
                if (visible && start < 0) start = x;
                if (!visible && start >= 0) {
                    addRun(discovered, start, x, z, margin, step);
                    start = -1;
                }
                pixels[z * width + x] = coverage == 0 ? base : shade(base, sx, sz, weights, coverage, outline, contrast);
            }
            if (start >= 0) addRun(discovered, start, width, z, margin, step);
        }
        return discovered;
    }

    private double outlineAt(int x, int z) {
        int col = Math.floorDiv(x, CELL) - minCellX, row = Math.floorDiv(z, CELL) - minCellZ;
        if (samples[row][col] == EMPTY) return 0;
        int edges = openEdges[row][col];
        if (edges == 0) return 1;
        double localX = Math.floorMod(x, CELL) + 0.5, localZ = Math.floorMod(z, CELL) + 0.5;
        double around = 4;
        while (edges != 0) {
            int edge = Integer.numberOfTrailingZeros(edges);
            edges &= edges - 1;
            int dx = edge % 3 - 1, dz = edge / 3 - 1;
            double xDistance = dx < 0 ? localX : dx > 0 ? CELL - localX : 0;
            double zDistance = dz < 0 ? localZ : dz > 0 ? CELL - localZ : 0;
            around = Math.min(around, Math.hypot(xDistance, zDistance));
        }
        if (around >= 4) return 1;
        return 0.42 + around * 0.115 + smoothNoise(x, z, 9) * 0.022;
    }

    private static void addRun(Path2D path, int start, int end, int row, int margin, int step) {
        path.append(new Rectangle2D.Double((start - margin) * step, (row - margin) * step, (end - start) * step, step), false);
    }

    private void sample(int x, int z, double[] weights) {
        double waveX = smoothNoise(x + 71, z - 91, 13) * 0.85 + smoothNoise(x, z, 37) * 0.45;
        double waveZ = smoothNoise(x - 129, z + 11, 15) * 0.85 + smoothNoise(x + 143, z, 33) * 0.45;
        double cx = (x + 0.5 + waveX) / CELL - 0.5;
        double cz = (z + 0.5 + waveZ) / CELL - 0.5;
        int baseX = (int) Math.floor(cx), baseZ = (int) Math.floor(cz);
        double fx = cx - baseX, fz = cz - baseZ;
        int i = baseX - minCellX, j = baseZ - minCellZ;
        weights[samples[j][i]] += (1 - fx) * (1 - fz);
        weights[samples[j][i + 1]] += fx * (1 - fz);
        weights[samples[j + 1][i + 1]] += fx * fz;
        weights[samples[j + 1][i]] += (1 - fx) * fz;
    }

    private int shade(int base, int x, int z, double[] weights, double coverage, double outline, double contrast) {
        if (outline < DISCOVERY_EDGE - 0.07) return base;
        double weather = smoothNoise(x - 29, z + 61, 23);
        double opacity = smooth(DISCOVERY_EDGE - 0.04, DISCOVERY_EDGE + 0.15, outline);
        int color = base;
        for (int ink = 1; ink < weights.length; ink++) {
            if (weights[ink] == 0) continue;
            color = mix(color, COLORS[ink], weights[ink] * STRENGTH[ink] * opacity * (1 + 0.18 * weather) * contrast);
        }
        double water = weights[WATER] / coverage;
        if (coverage > 0.65 && water > 0.22 && water < 0.8) {
            double edge = (1 - smooth(0.020, 0.075, Math.abs(water - 0.5))) * opacity;
            double residue = 1 - smooth(0.015, 0.046, Math.abs(water - 0.64 + weather * 0.012));
            color = mix(color, 0x59402D, edge * 0.80);
            color = mix(color, 0x825F40, residue * opacity * 0.32);
        }
        double contour = 1 - smooth(0.022, 0.075, Math.abs(outline - DISCOVERY_EDGE));
        double inner = 1 - smooth(0.017, 0.042, Math.abs(outline - (DISCOVERY_EDGE + 0.15)));
        color = mix(color, 0x6B4B30, contour * (0.81 + weather * 0.09));
        return mix(color, 0x8C6B48, inner * 0.27);
    }

    private static int paperColor(BufferedImage grain, MapDocument.Bounds paper, int x, int z) {
        int pixel = grain.getRGB(Math.floorMod(x, grain.getWidth()), Math.floorMod(z, grain.getHeight()));
        double broad = smoothNoise(x, z, 77) * 4 + smoothNoise(x + 129, z - 42, 28) * 2.5;
        double fiber = noise(x, z) * 2;
        int red = (int) (232 + (((pixel >> 16) & 255) - 238) * 0.22 + broad + fiber);
        int green = (int) (212 + (((pixel >> 8) & 255) - 203) * 0.26 + broad + fiber);
        int blue = (int) (173 + ((pixel & 255) - 124) * 0.29 + broad + fiber);
        int color = 0xFF000000 | red << 16 | green << 8 | blue;
        int edge = Math.min(Math.min(x - paper.minX() * CELL, paper.maxX() * CELL - x - 1),
                Math.min(z - paper.minZ() * CELL, paper.maxZ() * CELL - z - 1));
        if (edge >= 0 && edge < 15) {
            double distress = 1 - smooth(0, 15, edge + 1.5 * smoothNoise(x, z, 4));
            color = mix(color, 0x855A31, distress * 0.41);
        }
        return color;
    }

    static PaperShape localContour(MapDocument map, int x, int z, int cells, int margin) {
        var bounds = new MapDocument.Bounds(x - margin, z - margin, x + cells + margin, z + cells + margin);
        return map.sheet().intersect(PaperShape.rectangle(bounds));
    }

    /** A subpixel island still contributes ink when many chart cells share one texel. */
    static void paintOverview(BufferedImage result, BufferedImage grain, MapDocument map, int x0, int z0, int step) {
        int width = result.getWidth(), height = result.getHeight(), cellsPerPixel = step / CELL;
        int[] pixels = ((DataBufferInt) result.getRaster().getDataBuffer()).getData();
        int[][] counts = new int[COLORS.length][pixels.length];
        for (var entry : map.terrain.entrySet()) {
            var cell = entry.getKey();
            int x = Math.floorDiv(cell.x() - x0, cellsPerPixel), z = Math.floorDiv(cell.z() - z0, cellsPerPixel);
            if (cell.layer() == MapDocument.SURFACE && x >= 0 && x < width && z >= 0 && z < height && map.covers(cell)) {
                counts[category(entry.getValue())][z * width + x]++;
            }
        }
        int[] dominant = new int[pixels.length];
        for (int i = 0; i < dominant.length; i++) {
            for (int kind = 1; kind < COLORS.length; kind++) {
                if (counts[kind][i] > counts[dominant[i]][i]) dominant[i] = kind;
            }
        }
        for (int row = 0; row < height; row++) {
            for (int col = 0; col < width; col++) {
                int i = row * width + col;
                int color = paperColor(grain, map.paper, x0 * CELL + col * step + step / 2, z0 * CELL + row * step + step / 2);
                int kind = dominant[i];
                if (kind != EMPTY) {
                    color = mix(color, COLORS[kind], Math.min(0.73, STRENGTH[kind] * 2.5 + 0.35));
                    if (col > 0 && col < width - 1 && row > 0 && row < height - 1
                            && (boundary(kind, dominant[i - 1]) || boundary(kind, dominant[i + 1])
                            || boundary(kind, dominant[i - width]) || boundary(kind, dominant[i + width]))) {
                        color = mix(color, 0x6B4B30, 0.47);
                    }
                }
                pixels[i] = color;
            }
        }
    }

    private static boolean boundary(int kind, int adjacent) {
        return adjacent == EMPTY || (kind == WATER) != (adjacent == WATER);
    }

    private static int category(MapDocument.Terrain terrain) {
        return switch (terrain.symbol()) {
            case "water" -> WATER;
            case "sand" -> SAND;
            case "forest", "taiga", "jungle", "swamp" -> FOREST;
            case "mountain", "jungle_ridge" -> HIGHLAND;
            case "lava" -> LAVA;
            default -> PLAINS;
        };
    }

    private static int mix(int from, int to, double alpha) {
        int r = (int) Math.round(((from >> 16) & 255) * (1 - alpha) + ((to >> 16) & 255) * alpha);
        int g = (int) Math.round(((from >> 8) & 255) * (1 - alpha) + ((to >> 8) & 255) * alpha);
        int b = (int) Math.round((from & 255) * (1 - alpha) + (to & 255) * alpha);
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    private static double smoothNoise(int x, int z, int grid) {
        int px = Math.floorDiv(x, grid), pz = Math.floorDiv(z, grid);
        double u = smooth(0, 1, Math.floorMod(x, grid) / (double) grid);
        double v = smooth(0, 1, Math.floorMod(z, grid) / (double) grid);
        double top = noise(px, pz) * (1 - u) + noise(px + 1, pz) * u;
        double bottom = noise(px, pz + 1) * (1 - u) + noise(px + 1, pz + 1) * u;
        return top * (1 - v) + bottom * v;
    }

    private static double noise(int x, int z) {
        int hash = x * 0x35AE73AB ^ Integer.rotateLeft(z * 0xC8D7E71B, 11);
        hash = (hash ^ (hash >>> 16)) * 0x45D9F3B;
        return ((hash ^ (hash >>> 16)) & 65535) / 32767.5 - 1;
    }

    private static double smooth(double a, double b, double val) {
        double t = Math.clamp((val - a) / (b - a), 0, 1);
        return t * t * (3 - 2 * t);
    }
}
