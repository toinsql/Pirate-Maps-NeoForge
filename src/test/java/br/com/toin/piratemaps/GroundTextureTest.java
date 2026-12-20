package br.com.toin.piratemaps;

import java.util.HashSet;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GroundTextureTest {
    private static GroundTexture ground(String path, String symbol) {
        return GroundTexture.of(new MapDocument.Terrain("minecraft:" + path, symbol, 64));
    }

    @Test
    void distinguishesBiomesSharingTheSameTreeOrTerrainSymbol() {
        assertNull(ground("ocean", "water"));
        assertNull(ground("basalt_deltas", "lava"));
        assertEquals(GroundTexture.SAND, ground("beach", "sand"));
        assertEquals(GroundTexture.MARSH, ground("mangrove_swamp", "swamp"));
        assertEquals(GroundTexture.SCREE, ground("jagged_peaks", "mountain"));
        assertEquals(GroundTexture.NEEDLES, ground("taiga", "forest"));
        assertEquals(GroundTexture.LEAVES, ground("birch_forest", "forest"));
        assertEquals(GroundTexture.FERNS, ground("jungle", "forest"));
        assertEquals(GroundTexture.FLOWERS, ground("flower_forest", "forest"));
        assertEquals(GroundTexture.MEADOW, ground("plains", "plain"));
        assertEquals(GroundTexture.DRY, ground("savanna", "plain"));
        assertEquals(GroundTexture.SNOW, ground("snowy_plains", "plain"));
    }

    @Test
    void detailedGroundHasTwoToFourMarksPerCellAndFadesAtMediumZoom() {
        var unique = new HashSet<String>();
        for (var texture : GroundTexture.values()) {
            int detail = 0, medium = 0;
            var pattern = new StringBuilder();
            for (int z = -64; z < 64; z += 8) for (int x = -64; x < 64; x += 8) {
                boolean full = false, half = false;
                for (int v = 0; v < 8; v++) for (int u = 0; u < 8; u++) {
                    int ink = texture.sample(x + u, z + v, 16, 0);
                    pattern.append((char) ink);
                    full |= ink != 0;
                    half |= texture.sample(x + u, z + v, 8, 0) != 0;
                }
                if (full) detail++;
                if (half) medium++;
            }
            assertTrue(detail > 128 && detail < 256);
            assertTrue(medium > 0 && medium < detail);
            assertTrue(unique.add(pattern.toString()), texture.name());
        }
    }
}
