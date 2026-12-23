package br.com.toin.piratemaps;

import java.awt.BasicStroke;
import java.awt.Font;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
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
    static final int[] SIZES = {11, 13, 16, 19, 22, 26};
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
        if (tool == QUILL) return lettering(label, width).shape(first.x(), first.z());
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

    // Both the editor and the permanent ink consume these same native pixel runs.
    record Run(int left, int right, int row) {}
    record Lettering(List<Run> runs, int[] advances, int height) {
        PaperShape shape(double x, double z) {
            var path = new Path2D.Double();
            for (Run r : runs) path.append(new Rectangle2D.Double(x + r.left / 16.0, z + r.row / 16.0,
                    (r.right - r.left) / 16.0, 1.0 / 16), false);
            return PaperShape.painted(path);
        }
    }

    static Lettering lettering(String label, int size) {
        int pixels = SIZES[Math.clamp(size, 0, SIZES.length - 1)];
        var face = new Font(Font.SERIF, Font.BOLD, pixels);
        var bitmap = new BufferedImage((label.length() + 1) * pixels * 2, pixels * 2, BufferedImage.TYPE_BYTE_BINARY);
        var graphics = bitmap.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
        graphics.setColor(java.awt.Color.WHITE);
        graphics.setFont(face);
        var metrics = graphics.getFontMetrics();
        int[] advances = new int[label.length() + 1];
        for (int i = 0; i <= label.length(); i++) advances[i] = 1 + metrics.stringWidth(label.substring(0, i));
        graphics.drawString(label, 1, metrics.getAscent());
        graphics.dispose();
        var raster = bitmap.getRaster();
        var runs = new java.util.ArrayList<Run>();
        for (int y = 0; y < bitmap.getHeight(); y++) {
            for (int x = 0; x < bitmap.getWidth();) {
                if (raster.getSample(x, y, 0) == 0) { x++; continue; }
                int left = x++;
                while (x < bitmap.getWidth() && raster.getSample(x, y, 0) != 0) x++;
                runs.add(new Run(left, x, y));
            }
        }
        return new Lettering(runs, advances, metrics.getHeight());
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
                entries.put(id, new Note(id, note.author(), note.tool(), note.layer(), note.color(), note.label(), note.anchor(), note.ink(), note.size()));
            }
        }
        undone.clear();
        revision++;
    }

    record Note(UUID id, UUID author, int tool, int layer, int color, String label, PaperShape.Point anchor, PaperShape ink, int size) {
        Note(UUID id, UUID author, int tool, int layer, int color, String label, PaperShape.Point anchor, PaperShape ink) {
            this(id, author, tool, layer, color, label, anchor, ink, tool == QUILL ? 2 : 0);
        }
        Note withInk(PaperShape shape) { return new Note(id, author, tool, layer, color, label, anchor, shape, size); }
    }
}
