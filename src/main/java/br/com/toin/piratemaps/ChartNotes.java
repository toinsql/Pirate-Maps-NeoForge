package br.com.toin.piratemaps;

import java.awt.BasicStroke;
import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class ChartNotes {
    static final int PIN = 0;
    static final int BRUSH = 1;
    static final int QUILL = 2;
    static final int STAMP = 3;
    static final int CLUE = 4;
    static final int MAX_POINTS = 128;
    static final int LABEL_LENGTH = 40;
    static final int CLUE_LENGTH = 120;
    private static final float[] STROKE_WIDTHS = {0.19F, 0.34F, 0.62F};
    private static final double FONT_PIXEL = 1.0 / 12;
    private static final Font LETTERING = loadLettering();
    final LinkedHashMap<UUID, Note> entries = new LinkedHashMap<>();
    private final Map<UUID, Deque<Note>> undone = new HashMap<>();
    long revision;

    static PaperShape paint(int tool, int width, String label, List<PaperShape.Point> points) {
        var first = points.getFirst();
        if (tool == PIN) {
            return PaperShape.polygon(List.of(new PaperShape.Point(first.x(), first.z() + 0.24),
                    new PaperShape.Point(first.x() - 0.33, first.z() - 0.22),
                    new PaperShape.Point(first.x(), first.z() - 0.65),
                    new PaperShape.Point(first.x() + 0.33, first.z() - 0.22)));
        }
        if (tool == QUILL) return lettering(label, first.x(), first.z());
        if (tool == STAMP || tool == CLUE) return ChartStampArt.paint(tool == CLUE, width, first);
        float thickness = STROKE_WIDTHS[width];
        if (points.size() == 1) return PaperShape.painted(new Ellipse2D.Double(
                first.x() - thickness / 2, first.z() - thickness / 2, thickness, thickness));
        var path = new Path2D.Double();
        path.moveTo(first.x(), first.z());
        for (int i = 1; i < points.size(); i++) path.lineTo(points.get(i).x(), points.get(i).z());
        return PaperShape.painted(new BasicStroke(thickness, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                .createStrokedShape(path));
    }

    private static Font loadLettering() {
        try (var stream = ChartNotes.class.getResourceAsStream("/assets/pirate_maps/letters/pirata_one_regular.ttf")) {
            if (stream != null) return Font.createFont(Font.TRUETYPE_FONT, stream).deriveFont(14F);
        } catch (FontFormatException | IOException exception) {
            com.mojang.logging.LogUtils.getLogger().warn("Could not load chart lettering", exception);
        }
        return new Font(Font.SERIF, Font.BOLD, 13);
    }

    private static PaperShape lettering(String label, double x, double z) {
        var bitmap = new BufferedImage(LABEL_LENGTH * 16, 22, BufferedImage.TYPE_BYTE_BINARY);
        var graphics = bitmap.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
        graphics.setColor(java.awt.Color.WHITE);
        graphics.setFont(LETTERING);
        graphics.drawString(label, 0, 16);
        graphics.dispose();
        var raster = bitmap.getRaster();
        var shape = new Path2D.Double();
        for (int row = 0; row < bitmap.getHeight(); row++) {
            int column = 0;
            while (column < bitmap.getWidth()) {
                if (raster.getSample(column, row, 0) == 0) {
                    column++;
                    continue;
                }
                int left = column++;
                while (column < bitmap.getWidth() && raster.getSample(column, row, 0) != 0) column++;
                shape.append(new Rectangle2D.Double(x + FONT_PIXEL * left, z + FONT_PIXEL * row,
                        FONT_PIXEL * (column - left), FONT_PIXEL), false);
            }
        }
        return PaperShape.painted(shape);
    }

    void put(Note note) {
        entries.put(note.id(), note);
        if (note.tool() == BRUSH) undone.remove(note.author());
        revision++;
    }

    Note erase(UUID id) {
        Note note = entries.remove(id);
        if (note != null) revision++;
        return note;
    }

    boolean undo(UUID author, int layer) {
        Note latest = null;
        for (var note : entries.sequencedValues().reversed()) {
            if (note.tool() == BRUSH && note.layer() == layer && note.author().equals(author)) {
                latest = note;
                break;
            }
        }
        if (latest == null) return false;
        erase(latest.id());
        var history = undone.computeIfAbsent(author, ignored -> new ArrayDeque<>());
        if (history.size() >= 32) history.removeLast();
        history.addFirst(latest);
        return true;
    }

    boolean redo(UUID author, int layer) {
        var history = undone.get(author);
        if (history == null) return false;
        var iterator = history.iterator();
        while (iterator.hasNext()) {
            var note = iterator.next();
            if (note.layer() != layer) continue;
            entries.put(note.id(), note);
            iterator.remove();
            revision++;
            return true;
        }
        return false;
    }

    void cutInto(ChartNotes destination, PaperShape extracted, PaperShape remainder) {
        var iterator = entries.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var note = entry.getValue();
            if (note.tool() == PIN || note.tool() == CLUE) {
                if (extracted.contains(note.anchor().x(), note.anchor().z())) {
                    destination.entries.put(note.id(), note.withInk(note.ink().intersect(extracted)));
                    iterator.remove();
                } else {
                    entry.setValue(note.withInk(note.ink().intersect(remainder)));
                }
                continue;
            }
            PaperShape moved = note.ink().intersect(extracted);
            if (moved.isEmpty()) continue;
            destination.entries.put(note.id(), note.withInk(moved));
            PaperShape kept = note.ink().intersect(remainder);
            if (kept.isEmpty()) iterator.remove();
            else entry.setValue(note.withInk(kept));
        }
        undone.clear();
        revision++;
    }

    void join(ChartNotes fragment) {
        for (var note : fragment.entries.values()) {
            var original = entries.get(note.id());
            if (original == null) {
                entries.put(note.id(), note);
            } else if (original.withInk(note.ink()).equals(note)) {
                entries.put(note.id(), original.withInk(original.ink().union(note.ink())));
            } else {
                UUID id = UUID.randomUUID();
                entries.put(id, new Note(id, note.author(), note.tool(), note.layer(), note.color(), note.label(), note.anchor(), note.ink()));
            }
        }
        undone.clear();
        revision++;
    }

    record Note(UUID id, UUID author, int tool, int layer, int color, String label, PaperShape.Point anchor, PaperShape ink) {
        Note withInk(PaperShape shape) { return new Note(id, author, tool, layer, color, label, anchor, shape); }
    }
}
