package br.com.toin.piratemaps;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PaperShapeTest {
    @Test
    void steppedCutIsReversibleAndSurvivesContourSerialization() {
        var paper = PaperShape.rectangle(new MapDocument.Bounds(-8, -8, 8, 8));
        var clicks = List.of(new MapNetwork.Vertex(-3, -3), new MapNetwork.Vertex(4, -2), new MapNetwork.Vertex(-1, 4));
        var outline = GridCut.trace(clicks);
        var selection = polygon(outline);
        assertTrue(selection.sameOutline(polygon(GridCut.trace(clicks.reversed()))));
        for (int i = 1; i < outline.size(); i++) {
            var a = outline.get(i - 1);
            var b = outline.get(i);
            assertTrue(a.x() == b.x() || a.z() == b.z());
        }
        var cut = paper.intersect(selection);
        var original = paper.subtract(cut);
        var restored = PaperShape.contours(original.contours());
        assertFalse(restored.contains(0, 0));
        assertTrue(restored.contains(-7, -7));
        assertEquals(paper.bounds(), restored.bounds());
        assertTrue(restored.intersect(cut).isEmpty());
        var united = restored.union(cut);
        assertTrue(paper.subtract(united).isEmpty());
        assertTrue(united.subtract(paper).isEmpty());
        for (int z = -8; z < 8; z++) for (int x = -8; x < 8; x++) {
            var cell = PaperShape.rectangle(new MapDocument.Bounds(x, z, x + 1, z + 1));
            var overlap = selection.intersect(cell);
            assertTrue(overlap.isEmpty() || overlap.sameOutline(cell));
        }
    }

    private static PaperShape polygon(List<MapNetwork.Vertex> outline) {
        return PaperShape.polygon(outline.stream().map(point -> new PaperShape.Point(point.x(), point.z())).toList());
    }
}
