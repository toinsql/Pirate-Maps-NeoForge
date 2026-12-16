package br.com.toin.piratemaps;

import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.structures.BuriedTreasurePieces.BuriedTreasurePiece;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("pirate_maps_worldgen")
@PrefixGameTestTemplate(false)
public final class WorldgenChartGameTests {
    @GameTest(template = "empty", templateNamespace = "pirate_maps_worldgen")
    public static void usesBiomeTagsFromInstalledMods(GameTestHelper helper) {
        var level = helper.getLevel();
        var aspenGlade = biome(level, "biomesoplenty:aspen_glade");
        var jadeCliffs = biome(level, "biomesoplenty:jade_cliffs");
        var abyssalChasm = biome(level, "alexscaves:abyssal_chasm");
        helper.assertTrue(TerrainBiomes.symbol(aspenGlade, false).equals("forest"),
                "An aspen glade uses forest engraving based on its biome tag");
        helper.assertTrue(TerrainBiomes.symbol(jadeCliffs, false).equals("mountain"),
                "Jade cliffs use mountain engraving even below the height threshold");
        helper.assertTrue(abyssalChasm.unwrapKey().orElseThrow().location().getNamespace().equals("alexscaves"),
                "The server loaded the Alex's Caves biome registry");
        if (ModList.get().isLoaded("biomeswevegone")) {
            helper.assertTrue(TerrainBiomes.symbol(biome(level, "biomeswevegone:skyris_vale"), false).equals("forest"),
                    "Skyris Vale gets forest artwork through a nested vanilla forest tag");
            helper.assertTrue(TerrainBiomes.symbol(biome(level, "biomeswevegone:crag_gardens"), false).equals("jungle_ridge"),
                    "The chart shows the terrain and vegetation of a mountain jungle");
        }
        if (ModList.get().isLoaded("regions_unexplored")) {
            helper.assertTrue(TerrainBiomes.symbol(biome(level, "regions_unexplored:bayou"), false).equals("swamp"),
                    "The shared swamp tag maps bayous to reeds and wet woodland");
            helper.assertTrue(TerrainBiomes.symbol(biome(level, "regions_unexplored:eucalyptus_forest"), false).equals("jungle"),
                    "The vanilla jungle tag takes priority over the generic word forest");
        }
        if (ModList.get().isLoaded("hybrid_aquatic")) {
            helper.assertTrue(biome(level, "hybrid_aquatic:tide_pools").unwrapKey().orElseThrow()
                    .location().getNamespace().equals("hybrid_aquatic"), "The registry keeps Hybrid Aquatic's coastal biome");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "pirate_maps_worldgen")
    public static void observesRegisteredModStructuresOnlyInSight(GameTestHelper helper) {
        var level = helper.getLevel();
        var player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "SurveyTest"),
                ClientInformation.createDefault());
        var target = helper.absolutePos(new BlockPos(0, 5, 0));
        var obstruction = target.above(3);
        level.setBlockAndUpdate(target, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(obstruction, Blocks.STONE.defaultBlockState());
        player.setPos(target.getX() + 0.5, target.getY() + 5, target.getZ() + 0.5);
        player.setXRot(90);

        var map = MapDocument.create(player.getUUID(), PirateMaps.dimension(level), target.getX(), target.getZ());
        var chunk = level.getChunkAt(target);
        var structures = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        var observed = new ArrayList<>(List.of("alexscaves:underground_cabin", "alexscaves:abyssal_ruins",
                "mvs:cartographer_tower", "betteroceanmonuments:ocean_monument"));
        if (ModList.get().isLoaded("mr_dungeons_andtaverns")) observed.add("nova_structures:desert_ruins");
        if (ModList.get().isLoaded("dungeons_arise")) observed.add("dungeons_arise:fishing_hut");
        if (ModList.get().isLoaded("hopour")) {
            observed.addAll(List.of("minecraft:shipwreck", "hopo:underwater/underwater_city", "hopo:underwater/underwater_small_ruins"));
        }
        if (ModList.get().isLoaded("nordic_structures")) observed.add("nordic_structures:largevikingvillage");
        if (ModList.get().isLoaded("aquamirae")) observed.add("aquamirae:pirate_outpost");
        if (ModList.get().isLoaded("irons_spellbooks")) observed.add("irons_spellbooks:pyromancer_tower");
        var soaring = ResourceKey.create(Registries.STRUCTURE, ResourceLocation.parse("mss:palm_island"));
        if (structures.getHolder(soaring).isPresent()) observed.add(soaring.location().toString());
        // Use a known piece footprint with each installed structure's actual registered type.
        for (String id : observed) {
            var structure = structures.getHolderOrThrow(ResourceKey.create(Registries.STRUCTURE, ResourceLocation.parse(id))).value();
            var pieces = new PiecesContainer(List.of(new BuriedTreasurePiece(target)));
            chunk.setStartForStructure(structure, new StructureStart(structure, chunk.getPos(), 0, pieces));
            chunk.addReferenceForStructure(structure, chunk.getPos().toLong());
        }

        helper.assertTrue(!VisibleLandmarks.observe(player, map, MapDocument.SURFACE) && map.landmarks.isEmpty(),
                "An obstructed structure does not get a marker");
        level.setBlockAndUpdate(obstruction, Blocks.AIR.defaultBlockState());
        helper.assertTrue(VisibleLandmarks.observe(player, map, MapDocument.SURFACE), "Looking at the piece adds markers");
        helper.assertTrue(map.landmarks.values().stream().map(MapDocument.Landmark::type).toList().containsAll(observed),
                "Markers preserve the exact IDs of each installed worldgen mod");
        helper.assertTrue(!VisibleLandmarks.observe(player, map, MapDocument.SURFACE), "The same structure start is not marked twice");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "pirate_maps_worldgen")
    public static void surveySeesHopoRuinsInOpenWaterWithoutSurveyingFloodedCaves(GameTestHelper helper) {
        if (!ModList.get().isLoaded("hopour")) {
            helper.succeed();
            return;
        }
        var level = helper.getLevel();
        var id = ResourceLocation.parse("hopo:underwater/underwater_city");
        var structure = level.registryAccess().registryOrThrow(Registries.STRUCTURE)
                .getHolderOrThrow(ResourceKey.create(Registries.STRUCTURE, id)).value();
        var target = helper.absolutePos(new BlockPos(0, 8, 0));
        var roof = target.above(11);
        level.setBlock(target, Blocks.SANDSTONE.defaultBlockState(), 2);
        for (int height = 1; height <= 20; height++) {
            level.setBlock(target.above(height), Blocks.WATER.defaultBlockState(), 2);
        }
        level.setBlock(roof, Blocks.STONE.defaultBlockState(), 2);
        var chunk = level.getChunkAt(target);
        var pieces = new PiecesContainer(List.of(new BuriedTreasurePiece(target)));
        chunk.setStartForStructure(structure, new StructureStart(structure, chunk.getPos(), 0, pieces));
        chunk.addReferenceForStructure(structure, chunk.getPos().toLong());

        var diver = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "RuinsDiver"),
                ClientInformation.createDefault());
        diver.setPos(target.getX() + 0.5, target.getY() + 3, target.getZ() + 0.5);
        diver.setXRot(90);
        var chart = new ItemStack(PirateMaps.CHART.get());
        diver.getInventory().setItem(0, chart);
        diver.getInventory().setItem(1, new ItemStack(Items.INK_SAC));
        diver.tickCount = 10;
        NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(diver));
        helper.assertTrue(PirateMaps.mapId(chart) == null, "A flooded pocket beneath a solid roof is still underground");

        level.setBlock(roof, Blocks.WATER.defaultBlockState(), 2);
        diver.tickCount = 20;
        NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(diver));
        UUID chartId = PirateMaps.mapId(chart);
        helper.assertTrue(chartId != null, "Diving in open water records the surface chart even well below the waves");
        var map = MapLibrary.in(level).get(chartId);
        var tile = MapDocument.Cell.at(target.getX(), target.getZ(), MapDocument.SURFACE);
        helper.assertTrue(map.terrain.containsKey(tile) && map.terrain.get(tile).symbol().equals("water"),
                "The map keeps its surface-water engraving while the player dives");
        helper.assertTrue(map.landmarks.values().stream().anyMatch(marker -> marker.type().equals(id.toString())),
                "The normal survey tick records the visible underwater city from Hopo");
        helper.succeed();
    }

    private static Holder<Biome> biome(ServerLevel level, String id) {
        var key = ResourceKey.create(Registries.BIOME, ResourceLocation.parse(id));
        return level.registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(key);
    }
}
