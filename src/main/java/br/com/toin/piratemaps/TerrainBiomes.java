package br.com.toin.piratemaps;

import net.minecraft.core.Holder;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biome;
import net.neoforged.neoforge.common.Tags;

final class TerrainBiomes {
    static String symbol(Holder<Biome> biome, boolean elevated) {
        String path = biome.unwrapKey().map(key -> key.location().getPath()).orElse("");
        boolean jungle = biome.is(BiomeTags.IS_JUNGLE) || biome.is(Tags.Biomes.IS_JUNGLE_TREE)
                || path.contains("jungle") || path.contains("tropical");
        if (biome.is(Tags.Biomes.IS_MOUNTAIN) || biome.is(BiomeTags.IS_MOUNTAIN) || elevated
                || path.contains("mountain") || path.contains("peak")) return jungle ? "jungle_ridge" : "mountain";
        if (biome.is(Tags.Biomes.IS_SWAMP) || path.contains("swamp") || path.contains("marsh")) return "swamp";
        if (biome.is(Tags.Biomes.IS_BEACH) || biome.is(Tags.Biomes.IS_DESERT) || biome.is(Tags.Biomes.IS_SANDY)
                || path.contains("desert") || path.contains("beach") || path.contains("dune")) return "sand";
        if (biome.is(BiomeTags.IS_TAIGA) || biome.is(Tags.Biomes.IS_CONIFEROUS_TREE)
                || path.contains("taiga") || path.contains("conifer") || path.contains("redwood")) return "taiga";
        if (jungle) return "jungle";
        if (biome.is(BiomeTags.IS_FOREST) || biome.is(Tags.Biomes.IS_FOREST) || biome.is(Tags.Biomes.IS_NETHER_FOREST)
                || path.contains("forest") || path.contains("grove") || path.contains("woodland")) return "forest";
        return "plain";
    }
}
