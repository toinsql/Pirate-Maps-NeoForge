package br.com.toin.piratemaps;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;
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
    private static final int PAINT_MARGIN = PIXELS_PER_CELL;
    private static final int INK = 0xFF493323;
    private static final Color LETTER_HALO = new Color(0xCCE9D3AB, true);
    private static final BasicStroke LETTER_EDGE = new BasicStroke(1.8F, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    private static final BufferedImage PARCHMENT = seamlessParchment();
    private static final Map<String, BufferedImage> SPRITES = new HashMap<>();

    private final BufferedImage image = new BufferedImage(CORE + PAINT_MARGIN * 2, CORE + PAINT_MARGIN * 2, BufferedImage.TYPE_INT_ARGB);
    private final Graphics2D graphics = image.createGraphics();

    private ChartArtwork(int step) {
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        graphics.translate(PAINT_MARGIN, PAINT_MARGIN);
        graphics.scale(1.0 / step, 1.0 / step);
    }

    static byte[] section(MapDocument document, int chunkX, int chunkZ) {
        return section(document, new ChartTile(chunkX, chunkZ, 0));
    }

    static byte[] section(MapDocument document, ChartTile tile) {
        int step = 1 << tile.level();
        try (var art = new ChartArtwork(step)) {
            art.draw(document, tile.minX(), tile.minZ(), tile.cells(), step);
            var buffer = new ByteArrayOutputStream();
            int trim = PAINT_MARGIN - GUTTER;
            ImageIO.write(art.image.getSubimage(trim, trim, SIZE, SIZE), "png", buffer);
            return buffer.toByteArray();
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    /** Captures the inputs that can change the engraving of one section. */
    static Inputs inputs(MapDocument map, ChartTile tile) {
        int x0 = tile.minX(), z0 = tile.minZ(), cells = tile.cells(), step = 1 << tile.level();
        int margin = TerrainField.SAMPLE_MARGIN + step - 1, side = cells + margin * 2;
        var ground = new MapDocument.Terrain[side * side];
        for (int z = 0; z < side; z++) {
            for (int x = 0; x < side; x++) ground[z * side + x] = terrain(map, x0 + x - margin, z0 + z - margin);
        }
        var marks = map.landmarks.values().stream().filter(marker -> includesLandmark(marker, x0, z0, cells, step)).toList();
        var bounds = noteWindow(x0, z0, cells, step);
        var notes = map.notes.entries.values().stream().filter(note -> includesNote(note, bounds)).toList();
        return new Inputs(map.paper, map.sheet(), Arrays.asList(ground), marks, notes);
    }

    record Inputs(MapDocument.Bounds paper, PaperShape contour, List<MapDocument.Terrain> terrain,
                  List<MapDocument.Landmark> marks, List<ChartNotes.Note> notes) {}

    private void draw(MapDocument map, int x0, int z0, int cells, int step) {
        PaperShape cutPaper;
        if (step <= PIXELS_PER_CELL) {
            var field = new TerrainField(map, x0, z0, cells, step);
            var discovered = field.paint(image, PARCHMENT, x0 * PIXELS_PER_CELL - PAINT_MARGIN * step,
                    z0 * PIXELS_PER_CELL - PAINT_MARGIN * step, PAINT_MARGIN, step);
            graphics.clip(discovered);
            if (step >= 4) graphics.setComposite(AlphaComposite.SrcOver.derive(step >= 8 ? 0.48F : 0.7F));
            engraveTerrain(map, x0, z0, cells, step);
            graphics.setComposite(AlphaComposite.SrcOver);
            graphics.setClip(null);
            cutPaper = field.cutPaper();
        } else {
            TerrainField.paintOverview(image, PARCHMENT, map, x0 - step, z0 - step, step);
            cutPaper = map.sheet().sameOutline(PaperShape.rectangle(map.paper)) ? null
                    : TerrainField.localContour(map, x0, z0, cells, step);
        }
        if (cutPaper != null) {
            var paperOutline = outline(cutPaper, x0, z0);
            graphics.setColor(new Color(0xAC735535, true));
            graphics.setStroke(new BasicStroke(Math.max(1.1F, step * 0.5F), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
            graphics.draw(paperOutline);
            graphics.clip(paperOutline);
        }
        for (var marker : map.landmarks.values()) {
            if (!includesLandmark(marker, x0, z0, cells, step)) continue;
            int x = marker.x() - x0 * MapDocument.CELL_SIZE;
            int z = marker.z() - z0 * MapDocument.CELL_SIZE;
            switch (marker.icon()) {
                case "portal" -> {
                    fill(x - 4, z - 7, x + 5, z + 5, INK);
                    fill(x - 2, z - 5, x + 3, z + 4, 0xFFA47B9B);
                }
                case "banner" -> {
                    vLine(x - 3, z - 7, z + 6, INK);
                    fill(x - 2, z - 6, x + 5, z, 0xFF8C3B29);
                }
                default -> ChartInk.landmark(this, marker.type(), x, z);
            }
        }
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
        int margin = step + 1;
        for (int z = z0 - margin; z < z0 + cells + margin; z++) {
            for (int x = x0 - margin; x < x0 + cells + margin; x++) {
                var terrain = terrain(map, x, z);
                if (terrain == null) continue;
                var north = terrain(map, x, z - 1);
                var south = terrain(map, x, z + 1);
                var west = terrain(map, x - 1, z);
                var east = terrain(map, x + 1, z);
                int neighbors = related(north, terrain.symbol()) + related(south, terrain.symbol())
                        + related(west, terrain.symbol()) + related(east, terrain.symbol());
                int exposed = (north == null ? 1 : 0) + (south == null ? 1 : 0) + (west == null ? 1 : 0) + (east == null ? 1 : 0);
                ChartInk.tile(this, new MapNetwork.Tile(x, z, terrain.biome(), terrain.symbol()),
                        (x - x0) * PIXELS_PER_CELL, (z - z0) * PIXELS_PER_CELL, neighbors, exposed);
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
        int margin = 24 + (step - 1) * GUTTER;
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

    private static int related(MapDocument.Terrain terrain, String kind) {
        return terrain != null && terrain.symbol().equals(kind) ? 1 : 0;
    }

    static int pigment(int color) {
        return 0xFF000000 | DyeColor.byId(color).getTextureDiffuseColor();
    }

    @Override
    public void fill(int left, int top, int right, int bottom, int color) {
        graphics.setColor(new Color(color, true));
        graphics.fillRect(left, top, right - left, bottom - top);
    }

    @Override
    public void sprite(String name, int x, int y, int size) {
        graphics.drawImage(SPRITES.computeIfAbsent(name, key -> read("textures/gui/ink/" + key + ".png")),
                x, y, size, size, null);
    }

    private static BufferedImage read(String name) {
        try (var stream = ChartArtwork.class.getResourceAsStream("/assets/pirate_maps/" + name)) {
            if (stream == null) throw new IOException("Missing chart artwork " + name);
            return ImageIO.read(stream);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private static BufferedImage seamlessParchment() {
        var source = read("textures/gui/parchment.png");
        int width = source.getWidth(), height = source.getHeight();
        var paper = new BufferedImage(width * 2, height * 2, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height * 2; y++) {
            int zy = y < height ? y : 2 * height - y - 1;
            for (int x = 0; x < width * 2; x++) {
                int sx = x < width ? x : 2 * width - x - 1;
                paper.setRGB(x, y, source.getRGB(sx, zy));
            }
        }
        return paper;
    }

    @Override
    public void close() {
        graphics.dispose();
    }
}
