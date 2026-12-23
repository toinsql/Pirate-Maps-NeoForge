package br.com.toin.piratemaps;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ChartArtworkTest {
    @Test
    void coastBendsWithoutLosingAnIslandOrNarrowChannel() {
        var map = new MapDocument(UUID.randomUUID(), UUID.randomUUID(), "minecraft:overworld",
                new MapDocument.Bounds(0, 0, 16, 16));
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            boolean sea = x == 3 || x >= 8 && !(x == 12 && z == 8);
            map.terrain.put(new MapDocument.Cell(x, z, MapDocument.SURFACE),
                    new MapDocument.Terrain("minecraft:plains", sea ? "water" : "plain", 64));
        }
        var image = new java.awt.image.BufferedImage(256, 256, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        new TerrainField(map, 0, 0).paint(image, 0, 0, 0, 1);
        var shore = new java.util.HashSet<Integer>();
        for (int z = 16; z < 240; z++) {
            assertEquals(0xFFEDCC98, image.getRGB(56, z));
            for (int x = 120; x < 136; x++) if (image.getRGB(x, z) == 0xFF522D23) shore.add(x);
        }
        assertTrue(shore.size() >= 4);
        assertNotEquals(0xFFEDCC98, image.getRGB(200, 136));
    }

    @Test
    void parchmentHasNoBakedFrameAtAnySamplingScale() throws IOException {
        var map = new MapDocument(UUID.randomUUID(), UUID.randomUUID(), "minecraft:overworld",
                new MapDocument.Bounds(0, 0, 16, 16));
        for (int level = 0; level <= 5; level++) {
            var tile = new ChartTile(0, 0, level);
            var blank = ImageIO.read(new ByteArrayInputStream(ChartArtwork.section(map, tile)));
            int size = 256 >> level;
            for (int z = 0; z < size; z++) for (int x = 0; x < size; x++)
                assertEquals(0xFFEFD19F, blank.getRGB(ChartArtwork.GUTTER+x, ChartArtwork.GUTTER+z));
        }
        for (int z = 0; z < 16; z++) for (int x = 0; x < 8; x++)
            map.terrain.put(new MapDocument.Cell(x, z, MapDocument.SURFACE),
                    new MapDocument.Terrain("minecraft:plains", "plain", 64));
        for (int level : new int[]{3, 4, 5}) {
            var art = ImageIO.read(new ByteArrayInputStream(ChartArtwork.section(map, new ChartTile(0, 0, level))));
            int g = ChartArtwork.GUTTER, middle = g + (128 >> level);
            assertEquals(0xFFEFD19F, art.getRGB(g, middle));
            assertNotEquals(0xFFEFD19F, art.getRGB(middle - 1, middle));
        }
    }

    @Test
    void structuresWinThenNatureThenGroundAndLowerSymbolsWinTies() {
        var art = new java.awt.image.BufferedImage(3, 3, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) art.setRGB(i, j, 0xFF442211);
        var house = new ChartArtwork.Stamp("house", ChartArtwork.Layer.STRUCTURE, 15, 2, art);
        var upper = new ChartArtwork.Stamp("pine", ChartArtwork.Layer.NATURE, 15, 4, art);
        var lower = new ChartArtwork.Stamp("oak", ChartArtwork.Layer.NATURE, 15, 6, art);
        var wave = new ChartArtwork.Stamp("wave", ChartArtwork.Layer.GROUND, 15, 8, art);
        var far = new ChartArtwork.Stamp("grass", ChartArtwork.Layer.NATURE, 22, 6, art);
        assertEquals(java.util.List.of(lower), ChartArtwork.place(java.util.List.of(upper, lower)));
        assertEquals(java.util.List.of(house), ChartArtwork.place(java.util.List.of(upper, house, house)));
        var all = java.util.List.of(wave, lower, far, house, upper);
        assertEquals(java.util.List.of(house, lower, far), ChartArtwork.place(all));
        assertEquals(ChartArtwork.place(all), ChartArtwork.place(all.reversed()));
    }

    @Test
    void oneTextureAndOneSizePerSpeciesAtTheEdgeAndInDenseWoods() throws IOException {
        var names = new java.util.HashSet<String>();
        var canvas = new ChartInk.Canvas() {
            public void fill(int x, int y, int right, int bottom, int color) { fail(); }
            public void sprite(String name, int x, int y) { names.add(name); }
        };
        for (String biome : java.util.List.of("forest", "taiga", "jungle")) {
            names.clear();
            var trees = new MapDocument.Terrain("minecraft:" + biome, biome, 70);
            for (int pitch : new int[]{8, 16}) for (int x = -16; x < 16; x++) {
                for (int mask : new int[]{0, 10, 0x1EF})
                    ChartInk.tile(canvas, trees, x, 0, x * pitch, 0, pitch, mask);
            }
            assertEquals(1, names.size());
            String name = names.iterator().next();
            try (var stream = getClass().getResourceAsStream("/assets/pirate_maps/textures/gui/ink/" + name + ".png")) {
                var art = ImageIO.read(stream);
                assertEquals(biome.equals("forest") ? 9 : 11, art.getHeight());
                assertEquals(biome.equals("jungle") ? 11 : 9, art.getWidth());
            }
        }
    }

    @Test
    void forestDistributionCrossesCellBoundariesWithoutFixedRows() {
        var points = new java.util.ArrayList<java.awt.Point>();
        var canvas = new ChartInk.Canvas() {
            public void fill(int x, int y, int right, int bottom, int color) { fail(); }
            public void sprite(String name, int x, int y) { points.add(new java.awt.Point(x, y)); }
        };
        var forest = new MapDocument.Terrain("minecraft:forest", "forest", 70);
        for (int z = -4; z < 4; z++) for (int x = -4; x < 4; x++)
            ChartInk.tile(canvas, forest, x, z, x * 16, z * 16, 16, 0x1EF);
        assertTrue(points.size() > 140);
        assertEquals(16, points.stream().map(point -> point.x & 15).distinct().count());
        assertEquals(16, points.stream().map(point -> point.y & 15).distinct().count());
        var art = ChartArtwork.loadStamp("atlas/oak2");
        var stamps = points.stream().map(p -> new ChartArtwork.Stamp("oak", ChartArtwork.Layer.NATURE,
                p.x, p.y, art)).toList();
        assertEquals(stamps.size(), ChartArtwork.place(stamps).size());
        long grouped = points.stream().filter(p -> points.stream()
                .filter(q -> p != q && p.distanceSq(q) <= 90).count() >= 2).count();
        assertTrue(grouped > points.size() * 0.7, "Most crowns should have two close neighbours");
        boolean clearing = false;
        for (int y = -48; y <= 48; y += 4) for (int x = -48; x <= 48; x += 4) {
            var centre = new java.awt.Point(x, y);
            if (points.stream().noneMatch(p -> p.distanceSq(centre) < 144)) clearing = true;
        }
        assertTrue(clearing);
    }

    @Test
    void cliffFollowsElevationEvenWithinOneBiome() throws IOException {
        var map = new MapDocument(UUID.randomUUID(), UUID.randomUUID(), "minecraft:overworld",
                new MapDocument.Bounds(0, 0, 16, 16));
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            map.terrain.put(new MapDocument.Cell(x, z, MapDocument.SURFACE),
                    new MapDocument.Terrain("minecraft:stony_peaks", "mountain", z < 8 ? 125 : 78));
        }
        var art = ImageIO.read(new ByteArrayInputStream(ChartArtwork.section(map, 0, 0)));
        for (int x = 16; x < 240; x++) {
            int rims = 0;
            for (int z = 8; z < 248; z++) if (art.getRGB(x, z) == 0xFF603324) rims++;
            assertEquals(2, rims);
        }
    }

    @Test
    void adjacentSectionsShareIdenticalInkAcrossNegativeCoordinates() throws IOException {
        var map = new MapDocument(UUID.randomUUID(), UUID.randomUUID(), "minecraft:overworld",
                new MapDocument.Bounds(-80, -80, 80, 80));
        String[] bands = {"water", "mountain", "forest", "taiga", "jungle", "plain", "sand", "swamp"};
        for (int z = -80; z < 80; z++) for (int x = -80; x < 80; x++) {
            String kind = bands[Math.floorMod(Math.floorDiv(z + x, 4), bands.length)];
            map.terrain.put(new MapDocument.Cell(x, z, MapDocument.SURFACE),
                    new MapDocument.Terrain("minecraft:" + kind, kind, kind.equals("mountain") ? 137 : 64));
        }
        for (int level = 0; level <= 2; level++) {
            var origin = new ChartTile(-1, -1, level);
            byte[] bytes = ChartArtwork.section(map, origin);
            assertArrayEquals(bytes, ChartArtwork.section(map, origin));
            var nw = ImageIO.read(new ByteArrayInputStream(bytes));
            var ne = ImageIO.read(new ByteArrayInputStream(ChartArtwork.section(map, new ChartTile(0, -1, level))));
            var sw = ImageIO.read(new ByteArrayInputStream(ChartArtwork.section(map, new ChartTile(-1, 0, level))));
            for (int i = 0; i < ChartArtwork.SIZE; i++) for (int j = 0; j < 2 * ChartArtwork.GUTTER; j++) {
                assertEquals(nw.getRGB(ChartArtwork.CORE + j, i), ne.getRGB(j, i));
                assertEquals(nw.getRGB(i, ChartArtwork.CORE + j), sw.getRGB(i, j));
            }
        }
    }
}
