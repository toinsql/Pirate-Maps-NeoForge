package br.com.toin.piratemaps;

import java.util.HashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.Heightmap;

final class CanopySurvey {
    // Only the player's own 16x16 cell, once on discovery. Look under snow and vines.
    static String survey(ServerLevel level, BlockPos pos) {
        if (level.dimensionType().hasCeiling()) return "";
        var counts = new HashMap<String,Integer>();
        var probe = new BlockPos.MutableBlockPos();
        int x0 = pos.getX() & ~15, z0 = pos.getZ() & ~15;
        for (int z = z0 + 1; z < z0 + 16; z += 2) for (int x = x0 + 1; x < x0 + 16; x += 2) {
            int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
            for (int y = top; y >= top - 2 && y >= level.getMinBuildHeight(); y--) {
                var state = level.getBlockState(probe.set(x, y, z));
                String tree = ChartTrees.BLOCKS.get(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
                if (tree != null) {
                    counts.merge(tree, 1, Integer::sum);
                    break;
                }
                if (state.canOcclude() || !state.getFluidState().isEmpty()) break;
            }
        }
        return ChartTrees.encode(counts);
    }
}
