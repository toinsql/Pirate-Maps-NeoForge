package br.com.toin.piratemaps;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaterniond;

@GameTestHolder("pirate_maps_sable")
@PrefixGameTestTemplate(false)
public final class SableChartGameTests {
    @GameTest(template = "empty", templateNamespace = "pirate_maps_sable", timeoutTicks = 240)
    public static void visibleFleetReachesBothChartViewsAcrossNetworkPages(GameTestHelper helper) throws Throwable {
        var level = helper.getLevel();
        var origin = helper.absolutePos(new BlockPos(0, 45, 0));
        var hulls = new ArrayList<Object>();
        var sublevel = Class.forName("dev.ryanhcode.sable.sublevel.SubLevel");
        var setName = sublevel.getMethod("setName", String.class);
        var updateBounds = sublevel.getMethod("updateBoundingBox");
        String fleet = "Pirate Maps fleet ";
        try {
            for (int i = 0; i < 70; i++) {
                BlockPos plank = origin.offset(i % 10 * 2, 0, i / 10 * 2);
                level.setBlockAndUpdate(plank, Blocks.OAK_PLANKS.defaultBlockState());
                var hull = assemble(level, plank, List.of(plank));
                helper.assertTrue(hull != null, "All seventy fixtures are real Sable sublevels");
                hulls.add(hull);
                setName.invoke(hull, fleet + i);
                updateBounds.invoke(hull);
            }
            int x = Math.floorDiv(origin.getX(), MapDocument.CELL_SIZE), z = Math.floorDiv(origin.getZ(), MapDocument.CELL_SIZE);
            var bounds = new MapDocument.Bounds(x - 1, z - 1, x + 4, z + 4);
            var viewer = observer(level, origin.offset(9, 22, 6));
            var ships = SableCharts.visible(viewer, bounds).stream().filter(ship -> ship.name().startsWith(fleet)).toList();
            helper.assertTrue(ships.size() == 70, "The scene includes every loaded hull in view; got " + ships.size());
            for (boolean mounted : new boolean[] {false, true}) {
                var view = new ChartShipNetwork.View(UUID.randomUUID(), mounted);
                var packets = new ArrayList<ChartShipNetwork.Page>();
                ChartShipNetwork.sendPages(view, ships, packets::add);
                helper.assertTrue(packets.size() > 2, "The scene is transferred in multiple bounded pages");
                var receiver = new ChartShipNetwork.Assembly();
                for (int i = 0; i < packets.size(); i++) {
                    var buf = new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
                    try {
                        ChartShipNetwork.Page.CODEC.encode(buf, packets.get(i));
                        var decoded = ChartShipNetwork.Page.CODEC.decode(buf);
                        var assembled = receiver.receive(decoded);
                        helper.assertTrue(decoded.view().equals(view) && (i + 1 == packets.size() ? ships.equals(assembled) : assembled == null),
                                "The mounted and open views receive the complete ordered scene after the last page");
                    } finally {
                        buf.release();
                    }
                }
            }
            removeHull(level, hulls.removeLast(), "UNLOADED");
            helper.assertTrue(SableCharts.visible(viewer, bounds).stream().filter(ship -> ship.name().startsWith(fleet)).count() == 69,
                    "Unloading one of the hulls removes it from the next scene");
            var rows = new TreeMap<Integer, TreeMap<Integer, Integer>>();
            for (int zSample = -20; zSample < 20; zSample++) {
                var row = new TreeMap<Integer, Integer>();
                for (int xSample = -20; xSample < 20; xSample++) row.put(xSample, 3 + ((xSample + zSample) & 1));
                rows.put(zSample, row);
            }
            rows.get(19).put(210, 2);
            var coarse = SableCharts.hullRuns(rows, 1);
            helper.assertTrue(coarse.size() <= SableCharts.MAX_HULL_RUNS && coarse.stream().anyMatch(run -> run.x() <= 210
                    && run.x() + run.width() > 210 && run.z() <= 19 && run.z() + run.depth() > 19),
                    "Coarsening a complex silhouette retains a separated far edge");
        } finally {
            for (var hull : hulls) removeHull(level, hull, "REMOVED");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "pirate_maps_sable")
    public static void aeronauticsReanchorsARotatedChartDuringDisassembly(GameTestHelper helper) throws Throwable {
        if (!ModList.get().isLoaded("simulated")) {
            helper.succeed();
            return;
        }
        var level = helper.getLevel();
        var start = helper.absolutePos(new BlockPos(0, 8, 0));
        var deck = List.of(start, start.east(), start.south());
        for (var plank : deck) level.setBlockAndUpdate(plank, Blocks.OAK_PLANKS.defaultBlockState());
        var chart = mountChart(helper, start);
        var id = chart.chartId();
        Object hull = assemble(level, start, deck);
        helper.assertTrue(hull != null, "Sable assembled a hull with the mounted chart");
        var plotAnchor = BlockPos.containing(SableCharts.toPlot(hull, Vec3.atCenterOf(start)));
        helper.assertTrue(chart.surface().anchor().equals(plotAnchor), "The existing chart moved into the hull before disassembly");
        helper.assertTrue(reloadChart(level, chart).surface().equals(chart.surface()),
                "The mounted chart stores its plot-space location while still aboard");

        var landing = start.above(4);
        Class<?> sublevel = Class.forName("dev.ryanhcode.sable.sublevel.SubLevel");
        Class<?> assembler = Class.forName("dev.simulated_team.simulated.util.SimAssemblyHelper");
        assembler.getMethod("disassembleSubLevel", Level.class, sublevel, BlockPos.class, BlockPos.class, Rotation.class, boolean.class)
                .invoke(null, level, hull, plotAnchor, landing, Rotation.CLOCKWISE_90, false);
        removeHull(level, hull, "REMOVED");
        chart.tick();
        helper.assertTrue(chart.isAlive() && id.equals(chart.chartId()) && chart.surface().anchor().equals(landing),
                "Aeronautics moves the original chart onto the disassembled deck");
        helper.assertTrue(chart.right() == Direction.SOUTH && chart.paperWidth() == 2 && chart.paperHeight() == 1
                && chart.surface().supportAt(1, 0).equals(landing.south()) && level.getBlockState(landing.south()).is(Blocks.OAK_PLANKS),
                "The chart orientation and both support blocks rotate together");

        var restored = reloadChart(level, chart);
        restored.tick();
        helper.assertTrue(restored.isAlive() && id.equals(restored.chartId()) && restored.surface().equals(chart.surface()),
                "A save and load preserves the same chart identity, orientation and support");
        chart.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "pirate_maps_sable")
    public static void aeronauticsRepartitionsAPhysicalChartAcrossSectionBoundaries(GameTestHelper helper) throws Throwable {
        if (!ModList.get().isLoaded("simulated")) {
            helper.succeed();
            return;
        }
        var level = helper.getLevel();
        var origin = helper.absolutePos(new BlockPos(0, 24, 0));
        var start = new BlockPos(origin.getX() | 15, origin.getY(), (origin.getZ() & ~15) + 5);
        var deck = List.of(start, start.east(), start.south());
        for (var plank : deck) level.setBlockAndUpdate(plank, Blocks.OAK_PLANKS.defaultBlockState());
        var surface = ChartSurface.find(level, start, Direction.UP, Direction.NORTH, 2, 1);
        var map = MapDocument.create(UUID.randomUUID(), PirateMaps.dimension(level), start.getX(), start.getZ());
        map.expandTo(map.paper.expand(0, 0, 1, 0));
        MapLibrary.in(level).add(map);
        helper.assertTrue(surface != null && ChartMounts.placeParts(level, map, surface), "The real part placement is supported");
        UUID placement = map.placement;
        var initial = ChartMounts.parts(level, placement);
        helper.assertTrue(initial.size() == 2, "The first two blocks occupy different entity sections");

        Object hull = assemble(level, start, deck);
        helper.assertTrue(hull != null, "Sable assembled the chart's deck");
        var plotAnchor = BlockPos.containing(SableCharts.toPlot(hull, Vec3.atCenterOf(start)));
        var aboard = ChartMounts.parts(level, placement);
        helper.assertTrue(!aboard.isEmpty() && aboard.stream().allMatch(part -> part.surface().anchor().equals(plotAnchor)),
                "Every part now uses the same plot-space paper origin");

        var landing = start.above(4);
        Class<?> sublevel = Class.forName("dev.ryanhcode.sable.sublevel.SubLevel");
        Class<?> assembler = Class.forName("dev.simulated_team.simulated.util.SimAssemblyHelper");
        assembler.getMethod("disassembleSubLevel", Level.class, sublevel, BlockPos.class, BlockPos.class, Rotation.class, boolean.class)
                .invoke(null, level, hull, plotAnchor, landing, Rotation.CLOCKWISE_90, false);
        removeHull(level, hull, "REMOVED");
        var disassembled = ChartMounts.parts(level, placement);
        helper.assertTrue(disassembled.size() == 1, "After rotating, both paper blocks are in one section");
        var chart = disassembled.getFirst();
        chart.tick();
        helper.assertTrue(chart.isAlive() && chart.current(map) && map.id.equals(chart.chartId()) && chart.right() == Direction.SOUTH
                && chart.localSurface().supportAt(1, 0).equals(landing.south()) && level.getBlockState(landing.south()).is(Blocks.OAK_PLANKS),
                "The same chart and its legal support survive relocation and rotation");
        var restored = reloadChart(level, chart);
        helper.assertTrue(restored.current(map) && restored.part().equals(chart.part()) && restored.surface().equals(chart.surface()),
                "The part stores its geometry, placement and document together");
        ChartMounts.release(level, map, placement);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "pirate_maps_sable")
    public static void anAssembledHullProjectsItsBlocksRatherThanItsBounds(GameTestHelper helper) throws Throwable {
        ServerLevel level = helper.getLevel();
        BlockPos start = helper.absolutePos(new BlockPos(0, 8, 0));
        List<BlockPos> deck = List.of(start, start.east(), start.south());
        for (var plank : deck) level.setBlockAndUpdate(plank, Blocks.OAK_PLANKS.defaultBlockState());
        var chart = mountChart(helper, start);
        Object hull = assemble(level, start, deck);
        helper.assertTrue(hull != null, "Sable assembled three planks");
        Class<?> sublevel = Class.forName("dev.ryanhcode.sable.sublevel.SubLevel");
        var pose = sublevel.getMethod("logicalPose").invoke(hull);
        var rot = (Quaterniond) pose.getClass().getMethod("orientation").invoke(pose);
        sublevel.getMethod("updateBoundingBox").invoke(hull);
        int x = Math.floorDiv(start.getX(), MapDocument.CELL_SIZE);
        int z = Math.floorDiv(start.getZ(), MapDocument.CELL_SIZE);
        var view = new MapDocument.Bounds(x - 10, z - 10, x + 11, z + 11);
        var viewer = observer(level, start.above(6));
        var before = SableCharts.visible(viewer, view);
        helper.assertTrue(before.size() == 1, "The map sees one loaded hull in world coordinates, got " + before.size()
                + " with bounds " + sublevel.getMethod("boundingBox").invoke(hull));
        helper.assertTrue(before.getFirst().runs().stream().mapToInt(run -> run.width() * run.depth()).sum() == 3,
                "The silhouette keeps the missing corner of the L shape");
        viewer.setXRot(-90);
        helper.assertTrue(SableCharts.visible(viewer, view).isEmpty(), "Looking away hides the hull");
        viewer.setXRot(90);
        for (var pos : deck) level.setBlockAndUpdate(pos.above(3), Blocks.STONE.defaultBlockState());
        helper.assertTrue(SableCharts.visible(viewer, view).isEmpty(), "A solid roof hides the hull");
        for (var pos : deck) level.removeBlock(pos.above(3), false);
        var anchor = BlockPos.containing(SableCharts.toPlot(hull, Vec3.atCenterOf(start)));
        chart.tick();
        helper.assertTrue(chart.isAlive() && chart.surface().anchor().equals(anchor) && SableCharts.containing(level, anchor) == hull,
                "The complete paper survives assembly on its original deck in plot coordinates");
        Vec3 worldBefore = SableCharts.toWorld(level, chart.position());
        rot.rotateY(Math.PI / 2);
        sublevel.getMethod("updateBoundingBox").invoke(hull);
        var after = SableCharts.visible(viewer, view);
        helper.assertTrue(after.size() == 1 && Math.abs(after.getFirst().xz() - before.getFirst().xz()) > 0.5,
                "A rotation changes the projected axes without rescanning the entire plot");
        helper.assertTrue(worldBefore.distanceToSqr(SableCharts.toWorld(level, chart.position())) > 0.1,
                "A chart on the ship rotates in world space while it keeps its support position in the plot");
        chart.discard();
        var plot = sublevel.getMethod("getPlot").invoke(hull);
        var center = (BlockPos) plot.getClass().getMethod("getCenterBlock").invoke(plot);
        Vec3 point = Vec3.atCenterOf(center);
        helper.assertTrue(SableCharts.toPlot(hull, SableCharts.toWorld(level, point)).distanceToSqr(point) < 1e-7,
                "Clicks convert between world and ship positions");
        removeHull(level, hull, "UNLOADED");
        helper.assertTrue(SableCharts.visible(viewer, view).isEmpty(), "An unloaded sublevel stops appearing immediately");
        helper.succeed();
    }

    private static net.minecraft.server.level.ServerPlayer observer(ServerLevel level, BlockPos pos) {
        var player = new net.minecraft.server.level.ServerPlayer(level.getServer(), level,
                new com.mojang.authlib.GameProfile(UUID.randomUUID(), "Navigator"),
                net.minecraft.server.level.ClientInformation.createDefault());
        player.setPos(Vec3.atCenterOf(pos));
        player.setXRot(90);
        return player;
    }

    private static MountedChart reloadChart(ServerLevel level, MountedChart chart) {
        var restored = PirateMaps.MOUNTED_CHART.get().create(level);
        if (restored == null) throw new IllegalStateException("Mounted chart registry is missing");
        restored.load(chart.saveWithoutId(new CompoundTag()));
        return restored;
    }

    static void removeHull(ServerLevel level, Object hull, String removal) throws Throwable {
        Class<?> sublevel = Class.forName("dev.ryanhcode.sable.sublevel.SubLevel");
        if (Boolean.TRUE.equals(sublevel.getMethod("isRemoved").invoke(hull))) return;
        Class<?> container = Class.forName("dev.ryanhcode.sable.api.sublevel.SubLevelContainer");
        Class<?> reason = Class.forName("dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason");
        var lookup = java.lang.invoke.MethodHandles.publicLookup();
        Object registry = lookup.findStatic(container, "getContainer", java.lang.invoke.MethodType.methodType(container, Level.class)).invoke(level);
        lookup.findVirtual(container, "removeSubLevel", java.lang.invoke.MethodType.methodType(void.class, sublevel, reason))
                .invoke(registry, hull, reason.getField(removal).get(null));
    }

    private static MountedChart mountChart(GameTestHelper helper, BlockPos start) {
        var level = helper.getLevel();
        var geometry = ChartSurface.find(level, start, Direction.UP, Direction.NORTH, 2, 1);
        helper.assertTrue(geometry != null, "The complete chart has a level surface on the original deck");
        var map = MapDocument.create(UUID.randomUUID(), PirateMaps.dimension(level), start.getX(), start.getZ());
        map.expandTo(map.paper.expand(0, 0, 1, 0));
        MapLibrary.in(level).add(map);
        var chart = PirateMaps.MOUNTED_CHART.get().create(level);
        if (chart == null) throw new IllegalStateException("Mounted chart registry is missing");
        chart.mount(map, geometry);
        helper.assertTrue(level.addFreshEntity(chart), "The chart entity mounts before assembling the hull");
        return chart;
    }

    static Object assemble(ServerLevel level, BlockPos start, List<BlockPos> deck) throws ReflectiveOperationException {
        Class<?> boxType = Class.forName("dev.ryanhcode.sable.companion.math.BoundingBox3i");
        Class<?> boxInterface = Class.forName("dev.ryanhcode.sable.companion.math.BoundingBox3ic");
        int x0 = start.getX(), y0 = start.getY(), z0 = start.getZ(), x1 = x0, y1 = y0, z1 = z0;
        for (var plank : deck) {
            x0 = Math.min(x0, plank.getX());
            y0 = Math.min(y0, plank.getY());
            z0 = Math.min(z0, plank.getZ());
            x1 = Math.max(x1, plank.getX());
            y1 = Math.max(y1, plank.getY());
            z1 = Math.max(z1, plank.getZ());
        }
        Object box = boxType.getConstructor(int.class, int.class, int.class, int.class, int.class, int.class)
                .newInstance(x0, y0, z0, x1, y1, z1);
        return Class.forName("dev.ryanhcode.sable.api.SubLevelAssemblyHelper")
                .getMethod("assembleBlocks", ServerLevel.class, BlockPos.class, Iterable.class, boxInterface)
                .invoke(null, level, start, deck, box);
    }
}
