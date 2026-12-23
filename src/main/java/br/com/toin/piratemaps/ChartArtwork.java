package br.com.toin.piratemaps;


import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import net.minecraft.world.item.DyeColor;

/** Paints full-resolution sections of a chart in world-aligned paper coordinates. */
final class ChartArtwork implements ChartInk.Canvas, AutoCloseable {
    static final int SECTION = MapDocument.CELLS_PER_PAPER_BLOCK;
    static final int PIXELS_PER_CELL = 16;
    static final int CORE = SECTION * PIXELS_PER_CELL;
    static final int GUTTER = 2;
    static final int SIZE = CORE + 2 * GUTTER;

    static int textureSize(int level) { return SIZE; }
    private static final int PAINT_MARGIN = PIXELS_PER_CELL;
    private static final int INK = 0xFF493323;
    private static final Color LETTER_HALO = new Color(0xCCE9D3AB, true);
    private static final BasicStroke LETTER_EDGE = new BasicStroke(1.8F, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);

    private static final Map<String, BufferedImage> SPRITES = new HashMap<>();

    private final List<Stamp> candidates = new ArrayList<>();
    private final BufferedImage image;
    private final Graphics2D graphics;


    private ChartArtwork() {
        int side = CORE + PAINT_MARGIN * 2;
        image = new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB);
        graphics = image.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        graphics.translate(PAINT_MARGIN, PAINT_MARGIN);

    }

    static byte[] section(MapDocument document, int chunkX, int chunkZ) {
        return section(document, new ChartTile(chunkX, chunkZ, 0));
    }

    static byte[] section(MapDocument document, ChartTile tile) {
        int step = 1 << tile.level();
        try (var art = new ChartArtwork()) {
            art.draw(document, tile.minX(), tile.minZ(), tile.cells(), step);
            var buffer = new ByteArrayOutputStream();
            int size = textureSize(tile.level());
            int trim = (art.image.getWidth() - size) / 2;
            ImageIO.write(art.image.getSubimage(trim, trim, size, size), "png", buffer);
            return buffer.toByteArray();
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    /** Captures the inputs that can change the engraving of one section. */
    static Inputs inputs(MapDocument map, ChartTile tile) {
        int x0 = tile.minX(), z0 = tile.minZ(), cells = tile.cells(), step = 1 << tile.level();
        int margin = Math.max(TerrainField.SAMPLE_MARGIN + step - 1, halo(step) + 1), side = cells + margin * 2;
        var ground = new MapDocument.Terrain[side * side];
        for (int z = 0; z < side; z++) {
            for (int x = 0; x < side; x++) ground[z * side + x] = terrain(map, x0 + x - margin, z0 + z - margin);
        }
        var marks = map.landmarks.values().stream().filter(marker -> includesLandmark(marker, x0, z0, cells, step)).toList();
        var bounds = noteWindow(x0, z0, cells, step);
        var notes = map.notes.entries.values().stream().filter(note -> includesNote(note, bounds)).toList();
        return new Inputs(map.paper, map.sheet(), Arrays.asList(ground), marks, notes, List.copyOf(map.prints));
    }

    record Inputs(MapDocument.Bounds paper, PaperShape contour, List<MapDocument.Terrain> terrain,
                  List<MapDocument.Landmark> marks, List<ChartNotes.Note> notes, List<VanillaCharts.Print> prints) {}

    private void draw(MapDocument map, int x0, int z0, int cells, int step) {
        PaperShape cutPaper;
        Path2D discovered = null;
        if (step <= PIXELS_PER_CELL) {
            var field = new TerrainField(map, x0, z0, cells, step);
            discovered = field.paint(image, x0 * PIXELS_PER_CELL - PAINT_MARGIN * step,
                    z0 * PIXELS_PER_CELL - PAINT_MARGIN * step, PAINT_MARGIN, step);
            if (step <= 4) {
                graphics.clip(discovered);
                engraveTerrain(map, x0, z0, cells, step);
                graphics.setClip(null);
            }
            cutPaper = field.cutPaper();
        } else {
            TerrainField.paintOverview(image, map, x0 - step, z0 - step, step);
            cutPaper = map.sheet().sameOutline(PaperShape.rectangle(map.paper)) ? null
                    : TerrainField.localContour(map, x0, z0, cells, step);
        }
        for (var print : map.prints) {
            if (print.mask().isEmpty() || print.mask().bounds().intersection(noteWindow(x0, z0, cells, step)).isEmpty()) continue;
            var layer = (Graphics2D) graphics.create();
            try {
                layer.scale(1.0 / step, 1.0 / step);
                layer.clip(outline(print.mask(), x0, z0));
                int span = 128 << print.scale();
                layer.drawImage(print.image(), print.x() - x0 * PIXELS_PER_CELL,
                        print.z() - z0 * PIXELS_PER_CELL, span, span, null);
            } finally { layer.dispose(); }
        }
        for (var marker : map.landmarks.values()) {
            if (!includesLandmark(marker, x0, z0, cells, step)) continue;
            int x = Math.floorDiv(marker.x() - x0 * MapDocument.CELL_SIZE, step);
            int y = Math.floorDiv(marker.z() - z0 * MapDocument.CELL_SIZE, step);
            switch (marker.icon()) {
                case "treasure" -> sprite("stamp_treasure", x, y);
                case "destination" -> sprite("atlas/fort", x, y);
                case "portal", "banner" -> sprite(marker.icon(), x, y);
                default -> ChartInk.landmark(this, marker.type(), x, y, step);
            }
        }
        var winners = place(candidates);
        if (discovered != null) graphics.clip(discovered);
        for (var stamp : winners) if (stamp.layer != Layer.STRUCTURE) paint(stamp);
        graphics.setClip(null);
        graphics.scale(1.0 / step, 1.0 / step);
        if (cutPaper != null) {
            var paperOutline = outline(cutPaper, x0, z0);
            graphics.setColor(new Color(0xAC735535, true));
            graphics.setStroke(new BasicStroke(Math.max(1.1F, step * 0.5F), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
            graphics.draw(paperOutline);
            graphics.clip(paperOutline);
        }
        graphics.scale(step, step);
        for (var stamp : winners) if (stamp.layer == Layer.STRUCTURE) paint(stamp);
        graphics.scale(1.0 / step, 1.0 / step);
        var section = noteWindow(x0, z0, cells, step);
        for (var note : map.notes.entries.values()) {
            if (!includesNote(note, section)) continue;
            var ink = outline(note.ink(), x0, z0);
            boolean text = note.tool() == ChartNotes.QUILL;
            if (text) {
                graphics.setStroke(LETTER_EDGE);
                graphics.setColor(LETTER_HALO);
                graphics.draw(ink);
            }
            int color = switch (note.tool()) {
                case ChartNotes.QUILL -> INK;
                case ChartNotes.STAMP -> 0xD9855634;
                case ChartNotes.CLUE -> 0xFF923523;
                default -> pigment(note.color());
            };
            graphics.setColor(new Color(color, true));
            if (step >= 4 && (note.tool() == ChartNotes.BRUSH || note.tool() == ChartNotes.CLUE)) {
                graphics.setStroke(new BasicStroke(step * 1.7F, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                graphics.draw(ink);
            }
            graphics.fill(ink);
        }
    }

    private void engraveTerrain(MapDocument map, int x0, int z0, int cells, int step) {
        int pitch = PIXELS_PER_CELL / step;
        int margin = halo(step);
        for (int z = z0 - margin; z < z0 + cells + margin; z++) {
            for (int x = x0 - margin; x < x0 + cells + margin; x++) {
                var cell = terrain(map, x, z);
                if (cell == null) continue;
                int mask = 0;
                for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                    if (dx == 0 && dz == 0) continue;
                    var adjacent = terrain(map, x + dx, z + dz);
                    if (adjacent != null && adjacent.symbol().equals(cell.symbol()))
                        mask |= 1 << ((dz + 1) * 3 + dx + 1);
                }
                ChartInk.tile(this, cell, x, z, (x - x0) * pitch, (z - z0) * pitch, pitch, mask);
            }
        }
    }

    private static MapDocument.Bounds noteWindow(int x0, int z0, int cells, int step) {
        int margin = Math.ceilDiv((GUTTER + (step >= 4 ? 1 : 0)) * step, PIXELS_PER_CELL);
        return new MapDocument.Bounds(x0 - margin, z0 - margin, x0 + cells + margin, z0 + cells + margin);
    }

    private static boolean includesNote(ChartNotes.Note note, MapDocument.Bounds section) {
        return note.layer() == MapDocument.SURFACE && note.tool() != ChartNotes.PIN
                && !note.ink().isEmpty() && note.ink().bounds().intersection(section).isPresent();
    }

    private static boolean includesLandmark(MapDocument.Landmark marker, int x0, int z0, int cells, int step) {
        int x = marker.x() - x0 * MapDocument.CELL_SIZE, z = marker.z() - z0 * MapDocument.CELL_SIZE;
        int margin = 128 * step;
        int side = cells * PIXELS_PER_CELL + GUTTER * 2;
        return marker.layer() == MapDocument.SURFACE && !marker.icon().equals("death")
                && x >= -margin && z >= -margin && x < side + margin && z < side + margin;
    }

    private static Path2D outline(PaperShape paper, int x0, int z0) {
        var shape = new Path2D.Double(Path2D.WIND_EVEN_ODD);
        for (var contour : paper.contours()) {
            boolean first = true;
            for (var point : contour) {
                double x = (point.x() - x0) * PIXELS_PER_CELL, z = (point.z() - z0) * PIXELS_PER_CELL;
                if (first) shape.moveTo(x, z);
                else shape.lineTo(x, z);
                first = false;
            }
            shape.closePath();
        }
        return shape;
    }

    private static MapDocument.Terrain terrain(MapDocument map, int x, int z) {
        var cell = new MapDocument.Cell(x, z, MapDocument.SURFACE);
        return map.covers(cell) ? map.terrain.get(cell) : null;
    }

    static int pigment(int color) {
        return 0xFF000000 | DyeColor.byId(color).getTextureDiffuseColor();
    }

    @Override
    public void fill(int left, int top, int right, int bottom, int color) {
        graphics.setColor(new Color(color, true));
        graphics.fillRect(left, top, right - left, bottom - top);
    }

    // Include nearby anchors even if their own image lies outside the tile.
    // The collision solver has bounded reach, independent of the order of tile requests.
    private static int halo(int step) { return step <= 4 ? 5 * step : 0; }

    enum Layer { STRUCTURE, NATURE, GROUND }
    record Stamp(String name, Layer layer, int x, int y, BufferedImage art) {
        int left() { return x - art.getWidth() / 2; }
        int top() { return y - art.getHeight() / 2; }
    }

    @Override
    public void sprite(String name, int x, int y) {
        Layer layer = switch (name) {
            case "stamp_treasure", "portal", "banner", "atlas/house", "atlas/cottage", "atlas/village", "atlas/dock", "atlas/fort" -> Layer.STRUCTURE;
            case "atlas/wave0", "atlas/wave1", "atlas/ripple", "atlas/sand" -> Layer.GROUND;
            default -> Layer.NATURE;
        };
        candidates.add(new Stamp(name, layer, x, y, SPRITES.computeIfAbsent(name, ChartArtwork::loadStamp)));
    }

    static BufferedImage loadStamp(String name) {
        if (name.startsWith("atlas/") || name.equals("stamp_treasure")) return read("textures/gui/ink/" + name + ".png");
        var art = new BufferedImage(9, 14, BufferedImage.TYPE_INT_ARGB);
        var g = art.createGraphics();
        try {
            g.setColor(new Color(INK, true));
            if (name.equals("portal")) {
                g.fillRect(0, 0, 9, 12);
                g.setColor(new Color(0xA47B9B));
                g.fillRect(2, 2, 5, 9);
            } else {
                g.fillRect(1, 0, 1, 14);
                g.setColor(new Color(0x8C3B29));
                g.fillRect(2, 1, 7, 6);
            }
        } finally { g.dispose(); }
        return art;
    }

    private void paint(Stamp stamp) {
        graphics.drawImage(stamp.art, stamp.left(), stamp.top(), null);
    }

    // Higher priorities claim their opaque pixels and anchor first. Reject the
    // entire losing sprite, so a house can never leave a partial tree behind.
    static List<Stamp> place(List<Stamp> candidates) {
        var ordered = new ArrayList<>(candidates);
        ordered.sort(Comparator.comparing(Stamp::layer)
                .thenComparing(Comparator.comparingInt(Stamp::y).reversed())
                .thenComparingInt(Stamp::x).thenComparing(Stamp::name));
        var occupied = new Coverage();
        var winners = new ArrayList<Stamp>();
        for (var layer : Layer.values()) {
            var pending = new ArrayList<Stamp>();
            for (var s : ordered) if (s.layer == layer && !occupied.hits(s)) pending.add(s);
            // Resolve local maxima simultaneously. A second pass fills gaps
            // without letting long chains propagate decisions across sections.
            for (int pass = 0; pass < 2 && !pending.isEmpty(); pass++) {
                var claimed = new Coverage();
                var retry = new ArrayList<Stamp>();
                for (var s : pending) {
                    if (claimed.hits(s)) retry.add(s);
                    else {
                        winners.add(s);
                        occupied.add(s);
                    }
                    claimed.add(s);
                }
                retry.removeIf(occupied::hits);
                pending = retry;
            }
        }
        return winners;
    }

    private static final class Coverage {
        private static final int PAD = 144, WIDTH = CORE + 2 * PAD;
        private final java.util.BitSet bits = new java.util.BitSet(WIDTH * WIDTH);
        boolean hits(Stamp s) { return visit(s, false); }
        void add(Stamp s) { visit(s, true); }

        private boolean visit(Stamp s, boolean write) {
            int anchor = (s.y + PAD) * WIDTH + s.x + PAD;
            if (write) bits.set(anchor);
            else if (bits.get(anchor)) return true;
            for (int y = 0; y < s.art.getHeight(); y++) {
                int row = (s.top() + y + PAD) * WIDTH + s.left() + PAD;
                for (int x = 0; x < s.art.getWidth(); x++) {
                    if ((s.art.getRGB(x, y) >>> 24) == 0) continue;
                    if (write) bits.set(row + x);
                    else if (bits.get(row + x)) return true;
                }
            }
            return false;
        }
    }

    private static BufferedImage read(String name) {
        try (var stream = ChartArtwork.class.getResourceAsStream("/assets/pirate_maps/" + name)) {
            if (stream == null) throw new IOException("Missing chart artwork " + name);
            return ImageIO.read(stream);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    @Override
    public void close() {
        graphics.dispose();
    }
}
