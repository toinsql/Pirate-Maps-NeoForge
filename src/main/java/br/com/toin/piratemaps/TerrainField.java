package br.com.toin.piratemaps;

import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;


/** Rasterize connected cell masks on the same integer lattice as the engraving. */
final class TerrainField {
    private static final int EMPTY = 0;
    private static final int WATER = 1;
    private static final int SAND = 2;
    private static final int PLAINS = 3;
    private static final int FOREST = 4;
    private static final int HIGHLAND = 5;
    private static final int LAVA = 6;
    private static final int PARCHMENT = 0xFFEFD19F;
    private static final int[] COLORS = {PARCHMENT, 0xFFDEB887, 0xFFE8C18B, PARCHMENT, 0xFFE2BC8C, 0xFFECC993, 0xFFAE6340};
    private static final int CELL = ChartArtwork.PIXELS_PER_CELL;
    static final int SAMPLE_MARGIN = 4;
    private final int[][] samples, heights;
    private final GroundTexture[][] ground;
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
        heights = new int[size][size];
        ground = step <= 2 ? new GroundTexture[size][size] : null;

        for (int z = 0; z < size; z++) {
            for (int x = 0; x < size; x++) {
                var cell = new MapDocument.Cell(minCellX + x, minCellZ + z, MapDocument.SURFACE);
                if (!map.covers(cell)) continue;
                if (paperGrid != null) paperGrid.append(new Rectangle2D.Double(cell.x(), cell.z(), 1, 1), false);
                var terrain = map.terrain.get(cell);
                if (terrain == null) continue;
                samples[z][x] = category(terrain);
                if (ground != null) ground[z][x] = GroundTexture.of(terrain);
                heights[z][x] = terrain.elevation();
            }
        }
        cutPaper = intact ? null : paperGrid != null ? PaperShape.painted(paperGrid)
                : localContour(map, sectionX, sectionZ, cells, margin);
    }

    PaperShape cutPaper() { return cutPaper; }

    // Quadratic B-spline weights blend nine observations. Drift is anchored to
    // world coordinates, so neighboring tiles and different zooms agree.
    private static double drift(double x) {
        return .112 * Math.sin(x * 1.19) + .048 * Math.sin(x * 2.73 + 1.74)
                + .022 * Math.sin(x * 5.16);
    }

    private int sample(int x, int y, int pitch, double bendX, double bendZ) {
        int col = Math.floorDiv(x, pitch), row = Math.floorDiv(y, pitch);
        int i = col - minCellX, j = row - minCellZ;
        if (i < 1 || j < 1 || i >= samples.length - 1 || j >= samples.length - 1) return EMPTY;
        int center = samples[j][i];
        if (pitch < 4 || !paper.contains(col, row) || (center == EMPTY && cutPaper != null)) return center;
        double u = (Math.floorMod(x, pitch) + .5) / pitch - .5 + bendX;
        double v = (Math.floorMod(y, pitch) + .5) / pitch - .5 + bendZ;
        int dx = (int)Math.floor(u + .5), dz = (int)Math.floor(v + .5);
        u -= dx;
        v -= dz;
        double known = 0, water = 0, best = -1;
        int land = PLAINS;
        for (int z = -1; z <= 1; z++) {
            int iz = j + dz + z;
            if (iz < 0 || iz >= samples.length) continue;
            double wz = weight(v, z);
            for (int a = -1; a <= 1; a++) {
                int ix = i + dx + a;
                if (ix < 0 || ix >= samples.length) continue;
                int kind = samples[iz][ix];
                if (kind == EMPTY) continue;
                double w = wz * weight(u, a);
                known += w;
                if (kind == WATER) water += w;
                else if (w > best) {
                    best = w;
                    land = kind;
                }
            }
        }
        if (known < .46) return EMPTY;
        if (water > known * .5) return WATER;
        return center > WATER ? center : land;
    }

    private static double weight(double f, int offset) {
        if (offset == 0) return .75 - f*f;
        double t = .5 + offset*f;
        return .5 * t*t;
    }

    // Interpolate surveyed heights only. The resulting contour and rock face
    // are painted in whole texels. Missing observations do not create cliffs.
    private int terrace(int x, int z, int pitch) {
        int u = x - pitch / 2, v = z - pitch / 2;
        int i = Math.floorDiv(u, pitch) - minCellX, j = Math.floorDiv(v, pitch) - minCellZ;
        if (i < 0 || j < 0 || i + 1 >= samples.length || j + 1 >= samples.length) return -1;
        int fx = Math.floorMod(u, pitch), fz = Math.floorMod(v, pitch);
        int sum = 0, weight = 0;
        for (int dz = 0; dz <= 1; dz++) for (int dx = 0; dx <= 1; dx++) {
            int kind = samples[j + dz][i + dx];
            if (kind <= WATER || kind == LAVA) continue;
            int w = (dx == 0 ? pitch - fx : fx) * (dz == 0 ? pitch - fz : fz);
            sum += w * heights[j + dz][i + dx];
            weight += w;
        }
        if (weight == 0) return -1;
        int h = sum / weight;
        return h < 88 ? 0 : 1 + (h - 88) / (pitch >= 8 ? 28 : 56);
    }

    private static int scarp(int[] levels, int k, int stride, int x, int z, int pitch) {
        int h = levels[k];
        if (h < 0) return 0;
        int above = levels[k - stride], below = levels[k + stride];
        if (below >= 0 && below < h) return 0xFF603324;
        if (levels[k - 1] > h || levels[k + 1] > h || below > h) return 0xFF976044;
        int grain = ChartInk.hash(x, h);
        int depth = pitch == 16 ? 4 + (grain & 1) : pitch == 8 ? 3 : 1;
        if (above > h || levels[k - depth * stride] > h) {
            if (pitch == 4) return 0xFFA56D4C;
            if (levels[k - (depth + 1) * stride] > h && levels[k - (depth - 1) * stride] <= h)
                return 0xFF976044;
            if (Math.floorMod(x, 3) == 0 && (grain & 6) != 0) return 0xFF845039;
            if (above > h || (grain & 8) == 0) return 0xFFA56D4C;
            return 0xFFD6AC7E;
        }
        return 0;
    }

    Path2D paint(BufferedImage result, int worldX, int worldZ, int margin) {
        return paint(result, worldX, worldZ, margin, 1);
    }

    Path2D paint(BufferedImage result, int worldX, int worldZ, int margin, int step) {
        int pitch = CELL / step, width = result.getWidth(), height = result.getHeight();
        int stride = width + 12;
        int[] grid = new int[stride * (height + 12)];
        int[] levels = new int[grid.length];
        double[] bendZ = new double[stride];
        for (int i = -6; i < width + 6; i++) bendZ[i+6] = drift((worldX / step + i + .5) / pitch + 23);
        double[] bendX = new double[height + 12];
        for (int j = -6; j < height + 6; j++) bendX[j+6] = drift((worldZ / step + j + .5) / pitch);
        for (int j = -6; j < height + 6; j++) for (int i = -6; i < width + 6; i++) {
            int k = (j + 6) * stride + i + 6;
            int x = worldX / step + i, z = worldZ / step + j;
            grid[k] = sample(x, z, pitch, bendX[j+6], bendZ[i+6]);
            levels[k] = pitch >= 4 && grid[k] > WATER ? terrace(x, z, pitch) : -1;
        }
        int[] pixels = ((DataBufferInt) result.getRaster().getDataBuffer()).getData();
        var mask = new Path2D.Double();
        for (int y = 0; y < height; y++) {
            int start = -1;
            for (int x = 0; x < width; x++) {
                int k = (y + 6) * stride + x + 6, kind = grid[k];
                int wx = worldX + x * step, wz = worldZ + y * step;
                int color = PARCHMENT;
                boolean inside = kind != EMPTY;
                if (inside) {
                    // Outline unexplored terrain inside the chart, never the rectangular paper bounds.
                    boolean edge = touches(grid, k, 1, stride, EMPTY) && (
                            (grid[k-1] == EMPTY && wx > paper.minX() * CELL)
                            || (grid[k+1] == EMPTY && wx + step < paper.maxX() * CELL)
                            || (grid[k-stride] == EMPTY && wz > paper.minZ() * CELL)
                            || (grid[k+stride] == EMPTY && wz + step < paper.maxZ() * CELL));
                    boolean water = kind == WATER;
                    boolean coast = !water && touches(grid, k, 1, stride, WATER);
                    if (edge) color = 0xFF805032;
                    else if (coast) color = 0xFF522D23;
                    else if (water && pitch >= 4 && land(grid, k, 1, stride)) color = 0xFFF4D69F;
                    else if (water && pitch >= 8 && land(grid, k, 2, stride)) color = 0xFFAF795A;
                    else if (water) color = 0xFFEDCC98;
                    else if (pitch <= 4 || kind == LAVA) color = COLORS[kind];
                    else {
                        var texture = ground[Math.floorDiv(wz, CELL) - minCellZ][Math.floorDiv(wx, CELL) - minCellX];
                        if (texture != null) color = texture.sample(wx / step, wz / step, pitch, color);
                    }
                    inside = !edge;
                    if (inside && !water && pitch >= 4) {
                        int cliff = scarp(levels, k, stride, wx / step, wz / step, pitch);
                        if (cliff != 0 && !coast) color = cliff;
                    }
                }
                if (inside && start < 0) start = x;
                if (start >= 0 && (!inside || x == width - 1)) {
                    mask.append(new Rectangle2D.Double(start - margin, y - margin, x - start + (inside ? 1 : 0), 1), false);
                    start = -1;
                }
                pixels[y * width + x] = color;
            }
        }
        return mask;
    }

    private static boolean touches(int[] grid, int k, int r, int stride, int kind) {
        return grid[k-r] == kind || grid[k+r] == kind || grid[k-stride*r] == kind || grid[k+stride*r] == kind;
    }

    private static boolean land(int[] grid, int k, int r, int stride) {
        return grid[k-r] > WATER || grid[k+r] > WATER || grid[k-stride*r] > WATER || grid[k+stride*r] > WATER;
    }

    static PaperShape localContour(MapDocument map, int x, int z, int cells, int margin) {
        var bounds = new MapDocument.Bounds(x - margin, z - margin, x + cells + margin, z + cells + margin);
        return map.sheet().intersect(PaperShape.rectangle(bounds));
    }

    /** A subpixel island still contributes ink when many chart cells share one texel. */
    static void paintOverview(BufferedImage result, MapDocument map, int x0, int z0, int step) {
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
                int color = PARCHMENT;
                int kind = dominant[i];
                if (kind != EMPTY) {
                    color = COLORS[kind];
                    int x = x0 + col * cellsPerPixel, z = z0 + row * cellsPerPixel;
                    if (col > 0 && col < width - 1 && row > 0 && row < height - 1
                            && ((x > map.paper.minX() && boundary(kind, dominant[i - 1]))
                            || (x + cellsPerPixel < map.paper.maxX() && boundary(kind, dominant[i + 1]))
                            || (z > map.paper.minZ() && boundary(kind, dominant[i - width]))
                            || (z + cellsPerPixel < map.paper.maxZ() && boundary(kind, dominant[i + width])))) {
                        color = 0xFF905D3C;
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

}
