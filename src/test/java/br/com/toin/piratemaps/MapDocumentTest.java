package br.com.toin.piratemaps;

import java.util.UUID;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MapDocumentTest {
    private final UUID owner = UUID.randomUUID();
    private final MapDocument.Terrain water = new MapDocument.Terrain("minecraft:ocean", "water", 62);
    private final MapDocument.Terrain cave = new MapDocument.Terrain("alexscaves:abyssal_chasm", "cave", -26);

    @Test
    void diagonalCutJoinsAtTheOriginalCoordinatesAndRestoresOneStroke() {
        var player = UUID.randomUUID();
        var map = new MapDocument(UUID.randomUUID(), player, "minecraft:overworld", new MapDocument.Bounds(-16, -16, 16, 16));
        var cut = PaperShape.polygon(java.util.List.of(new PaperShape.Point(2, -13), new PaperShape.Point(16, -13),
                new PaperShape.Point(16, 9), new PaperShape.Point(-14, 14)));
        var pen = new PaperShape.Point(-8, 0);
        var stroke = ChartNotes.paint(ChartNotes.BRUSH, 0, "", java.util.List.of(pen, new PaperShape.Point(12, 0)));
        var marker = UUID.randomUUID();
        map.notes.put(new ChartNotes.Note(marker, player, ChartNotes.BRUSH, MapDocument.SURFACE, 0, "", pen, stroke));
        var fragment = map.cut(player, cut).orElseThrow();
        fragment.positionShares.add(UUID.randomUUID());
        assertTrue(map.canJoin(fragment));
        assertFalse(map.canJoin(new MapDocument(UUID.randomUUID(), player, "minecraft:the_end", fragment.paper)));
        map.join(fragment);
        assertTrue(map.sheet().sameOutline(PaperShape.rectangle(map.paper)));
        assertEquals(1, map.notes.entries.size());
        var reunited = map.notes.entries.get(marker).ink();
        assertTrue(reunited.contains(-7, 0) && reunited.contains(10, 0));
        assertTrue(map.positionShares.isEmpty());
        assertFalse(map.canJoin(fragment));
    }

    @Test
    void onlyAnEdgeWithPositiveLengthAllowsJoining() {
        var player = UUID.randomUUID();
        var map = new MapDocument(UUID.randomUUID(), player, "minecraft:overworld", new MapDocument.Bounds(0, 0, 16, 16));
        var corner = new MapDocument(UUID.randomUUID(), player, map.dimension, new MapDocument.Bounds(16, 16, 32, 32));
        var overlap = new MapDocument(UUID.randomUUID(), player, map.dimension, new MapDocument.Bounds(15, 0, 32, 16));
        var edge = new MapDocument(UUID.randomUUID(), player, map.dimension, new MapDocument.Bounds(16, 8, 32, 24));
        assertFalse(map.canJoin(corner));
        assertFalse(map.canJoin(overlap));
        assertTrue(map.canJoin(edge));
    }

    @Test
    void delayedObservationsKeepTheOriginalTerrainAndSeparateHeightLayers() {
        var map = MapDocument.create(owner, "minecraft:overworld", -1, -1);
        var surface = MapDocument.Cell.at(-1, -1, MapDocument.SURFACE);
        var deep = MapDocument.Cell.at(-1, -1, -2);
        assertTrue(map.observe(surface, water));
        assertTrue(map.observe(deep, cave));
        assertFalse(map.chartNext());
        assertFalse(map.observe(surface, cave), "A later visit must not overwrite the queued sample");
        map.inkCredits = 1;
        assertTrue(map.chartNext());
        assertEquals(water, map.terrain.get(surface));
        assertFalse(map.terrain.containsKey(deep));
        assertEquals(cave, map.pending.get(deep));
        assertEquals(0, map.inkCredits);
    }

    @Test
    void copyingARegionIgnoresPendingSamplesAndCreatesAnIndependentMap() {
        var original = MapDocument.create(owner, "minecraft:overworld", 0, 0);
        var inside = new MapDocument.Cell(2, 2, -2);
        var outside = new MapDocument.Cell(9, 9, -2);
        var pending = new MapDocument.Cell(3, 2, -2);
        original.terrain.put(inside, cave);
        original.terrain.put(outside, cave);
        original.observe(pending, cave);
        var recipient = UUID.randomUUID();
        var copy = original.copyTerrain(recipient, new MapDocument.Bounds(0, 0, 5, 5));
        assertNotEquals(original.id, copy.id);
        assertEquals(recipient, copy.ownership.owner);
        assertEquals(java.util.Map.of(inside, cave), copy.terrain);
        assertTrue(copy.pending.isEmpty());
        copy.terrain.clear();
        assertEquals(cave, original.terrain.get(inside));
    }

    @Test
    void expandingKeepsTheWorldAnchorAndScale() {
        var map = MapDocument.create(owner, "minecraft:overworld", 15, 16);
        var marked = MapDocument.Cell.at(15, 16, MapDocument.SURFACE);
        map.terrain.put(marked, water);
        var expanded = map.paper.expand(1, 0, 0, 6);
        assertEquals(14, expanded.paperArea());
        assertEquals(-16, expanded.minX());
        assertEquals(112, expanded.maxZ());
        assertTrue(expanded.contains(marked.x(), marked.z()));
        assertEquals(water, map.terrain.get(marked));
    }

    @Test
    void aCutSplitsBrushAndLetteringAndCopiesOnlyTerrain() {
        var map = MapDocument.create(owner, "minecraft:overworld", 0, 0);
        var brushAnchor = new PaperShape.Point(2, 4);
        var writingAnchor = new PaperShape.Point(2, 7);
        var pinAnchor = new PaperShape.Point(3, 11);
        var brush = note(ChartNotes.BRUSH, "", List.of(brushAnchor, new PaperShape.Point(9, 4)));
        var quill = note(ChartNotes.QUILL, "Baía dos Açores", List.of(writingAnchor));
        var pin = note(ChartNotes.PIN, "Ancoradouro", List.of(pinAnchor));
        List.of(brush, quill, pin).forEach(map.notes::put);

        var cuttingBounds = new MapDocument.Bounds(0, 0, 5, 16);
        assertTrue(map.copyTerrain(owner, cuttingBounds).notes.entries.isEmpty());
        var cut = PaperShape.rectangle(cuttingBounds);
        var extracted = map.cut(owner, cut).orElseThrow();
        assertEquals(List.of(brush.id(), quill.id()), List.copyOf(map.notes.entries.keySet()));
        assertEquals(List.of(brush.id(), quill.id(), pin.id()), List.copyOf(extracted.notes.entries.keySet()));
        for (var note : extracted.notes.entries.values()) assertTrue(note.ink().subtract(cut).isEmpty());
        for (var note : map.notes.entries.values()) assertTrue(note.ink().intersect(cut).isEmpty());
        assertTrue(map.fill(cut));
        assertFalse(map.notes.entries.containsKey(pin.id()));
        assertTrue(map.notes.entries.get(brush.id()).ink().intersect(cut).isEmpty());

        assertEquals("Baía dos Açores", extracted.notes.entries.get(quill.id()).label());
        assertTrue(extracted.notes.entries.get(brush.id()).ink().contains(3, 4));
        assertFalse(extracted.notes.entries.get(brush.id()).ink().contains(6, 4));
        assertTrue(extracted.notes.undo(owner, MapDocument.SURFACE));
        assertFalse(extracted.notes.entries.containsKey(brush.id()));
        assertTrue(extracted.notes.redo(owner, MapDocument.SURFACE));
        assertTrue(extracted.notes.entries.get(brush.id()).ink().contains(3, 4));
    }

    @Test
    void labelPreviewAndSavedInkUseTheSamePixelsAtEverySize() {
        var origin = new PaperShape.Point(-1.25, 0.5);
        int previous = 0;
        for (int i = 0; i < ChartNotes.SIZES.length; i++) {
            var text = ChartNotes.lettering("Ilha São José", i);
            int length = text.advances()[text.advances().length - 1];
            assertTrue(length > previous);
            previous = length;
            var ink = ChartNotes.paint(ChartNotes.QUILL, i, "Ilha São José", List.of(origin));
            for (var r : text.runs()) {
                assertTrue(ink.contains(origin.x() + (r.left() + .5) / 16, origin.z() + (r.row() + .5) / 16));
            }
        }
    }

    private ChartNotes.Note note(int tool, String label, List<PaperShape.Point> points) {
        return new ChartNotes.Note(UUID.randomUUID(), owner, tool, MapDocument.SURFACE, 0, label, points.getFirst(),
                ChartNotes.paint(tool, 1, label, points));
    }
}
