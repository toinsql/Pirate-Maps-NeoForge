package br.com.toin.piratemaps;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ChartTreesTest {
    @Test
    void everyCrownHasDistinctNativeArt() {
        var fingerprints = new java.util.HashSet<String>();
        for (String id : ChartTrees.SPECIES) {
            var art = ChartArtwork.loadStamp(ChartTrees.sprite(id));
            assertTrue(art.getWidth() <= 12 && art.getHeight() <= 12, id);
            var pixels = art.getRGB(0, 0, art.getWidth(), art.getHeight(), null, 0, art.getWidth());
            assertTrue(fingerprints.add(java.util.Arrays.toString(pixels)), id);
            for (int pixel : pixels) assertTrue(pixel == 0 || (pixel >>> 24) == 255);
        }
    }

    @Test
    void oldChartsUseExactBiomesAndPreferObservedCanopies() throws Exception {
        var profiles = new java.util.Properties();
        try (var in = getClass().getResourceAsStream("/assets/pirate_maps/cartography/biome_trees.properties")) {
            profiles.load(in);
        }
        for (String biome : profiles.stringPropertyNames()) {
            var cell = new MapDocument.Terrain(biome, "plain", 64);
            var trees = ChartTrees.species(cell, ChartTrees.profile(cell));
            for (String tree : trees) assertTrue(ChartTrees.SPECIES.contains(tree), biome);
        }
        assertEquals("dense.birch", ChartTrees.profile(new MapDocument.Terrain("tpirateswg:cat_island", "plain", 73)));
        assertEquals("open.acacia", ChartTrees.profile(new MapDocument.Terrain("minecraft:savanna", "plain", 73)));
        var mixed = new MapDocument.Terrain("minecraft:forest", "forest", 73, "cherry,acacia");
        assertArrayEquals(new String[]{"cherry","acacia"}, ChartTrees.species(mixed, ChartTrees.profile(mixed)));
    }
}
