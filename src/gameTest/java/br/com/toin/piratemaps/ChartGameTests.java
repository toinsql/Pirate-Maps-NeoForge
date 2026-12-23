package br.com.toin.piratemaps;

import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(PirateMaps.ID)
@PrefixGameTestTemplate(false)
public final class ChartGameTests {
    @GameTest(template = "empty")
    public static void vanillaChartImportAndLock(GameTestHelper helper) {
        var level = helper.getLevel();
        var player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "Navigator"),
                ClientInformation.createDefault());
        var source = net.minecraft.world.item.MapItem.create(level, -90, 130, (byte) 1, true, true);
        var data = level.getMapData(source.get(DataComponents.MAP_ID));
        data.colors[123] = 22;
        var library = MapLibrary.in(level);
        var ordinary = library.get(PirateMaps.mapId(VanillaCharts.convert(player, source)));
        helper.assertTrue(ordinary.writable(player.getUUID()) && ordinary.prints.getFirst().colors()[123] == 22,
                "Normal maps retain their colors and allow writing");
        var frozen = net.minecraft.world.item.MapItem.create(level, 0, 0, (byte) 0, true, false);
        var frozenId = frozen.get(DataComponents.MAP_ID);
        level.setMapData(frozenId, level.getMapData(frozenId).locked());
        helper.assertTrue(library.get(PirateMaps.mapId(VanillaCharts.convert(player, frozen))).readOnly,
                "A vanilla map locked with glass stays locked without any destination");
        var pos = new BlockPos(data.centerX + 9, 64, data.centerZ - 7);
        net.minecraft.world.level.saveddata.maps.MapItemSavedData.addTargetDecoration(source, pos, "+",
                net.minecraft.world.level.saveddata.maps.MapDecorationTypes.RED_X);
        source.set(DataComponents.CUSTOM_NAME, Component.literal("Ilha"));
        player.getInventory().setItem(1, source);
        VanillaCharts.receive(player);
        var stack = player.getInventory().getItem(1);
        var map = library.get(PirateMaps.mapId(stack));
        helper.assertTrue(stack.is(PirateMaps.CHART.get()) && stack.getHoverName().getString().equals("Ilha")
                && stack.get(DataComponents.MAP_ID).equals(source.get(DataComponents.MAP_ID)), "Retain name and vanilla ID");
        helper.assertTrue(map.landmarks.values().stream().anyMatch(m -> m.icon().equals("treasure")
                && m.x() == pos.getX() && m.z() == pos.getZ()), "Keep treasure coordinates");
        var anchor = new PaperShape.Point(data.centerX / 16., data.centerZ / 16.);
        var pin = new MapNetwork.EditNote(map.id, ChartNoteCommands.PLACE, null, ChartNotes.PIN, 14, 0, "",
                MapDocument.SURFACE, data.centerX / 16, data.centerZ / 16, List.of(anchor));
        player.getInventory().setItem(2, new ItemStack(PirateMaps.MAP_PIN.get()));
        helper.assertTrue(!ChartNoteCommands.edit(player, map, pin) && !player.getInventory().getItem(2).isEmpty(),
                "Protected maps reject edits even from the owner before charging");
        var isolated = new MapLibrary();
        isolated.add(map);
        var restored = MapLibrary.load(isolated.save(new net.minecraft.nbt.CompoundTag(), level.registryAccess()),
                level.registryAccess()).get(map.id);
        helper.assertTrue(restored.readOnly && restored.prints.getFirst().colors()[123] == 22
                && restored.landmarks.equals(map.landmarks), "Lock, target and artwork survive reload");
        ChartArtwork.section(restored, Math.floorDiv(pos.getX(), 256), Math.floorDiv(pos.getZ(), 256));
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void vanillaBlankMapRecipeMakesChart(GameTestHelper helper) {
        var level = helper.getLevel();
        var slots = new ArrayList<ItemStack>();
        for (int i = 0; i < 9; i++) slots.add(new ItemStack(i == 4 ? Items.COMPASS : Items.PAPER));
        var grid = CraftingInput.of(3, 3, slots);
        var recipe = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, grid, level).orElseThrow();
        var chart = recipe.value().assemble(grid, level.registryAccess());
        helper.assertTrue(chart.is(PirateMaps.CHART.get()) && PirateMaps.mapId(chart) == null,
                "The compass and eight papers must produce one unassigned chart");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void surveyCanopyAndReloadChart(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        BlockPos sample = new BlockPos(at.getX() | 1, at.getY(), at.getZ() | 1);
        var previous = level.getBlockState(sample);
        String trees;
        try {
            level.setBlock(sample, Blocks.BIRCH_LEAVES.defaultBlockState(), 2);
            trees = CanopySurvey.survey(level, sample);
            helper.assertTrue(trees.contains("birch"), "The local canopy should be detected");
        } finally {
            level.setBlock(sample, previous, 2);
        }
        var map = new MapDocument(UUID.randomUUID(), UUID.randomUUID(), "minecraft:overworld",
                new MapDocument.Bounds(0, 0, 16, 16));
        var cell = new MapDocument.Cell(1, 1, MapDocument.SURFACE);
        map.terrain.put(cell, new MapDocument.Terrain("tpirateswg:smp/claro", "plain", 70, trees));
        var library = new MapLibrary();
        library.add(map);
        var restored = MapLibrary.load(library.save(new net.minecraft.nbt.CompoundTag(), level.registryAccess()), level.registryAccess());
        helper.assertTrue(map.terrain.equals(restored.get(map.id).terrain), "Surveyed species survive reload");
        helper.succeed();
    }
    @GameTest(template = "empty")
    public static void distantCursorReadsOnlyDiscoveredTerrainInView(GameTestHelper helper) {
        var paper = new MapDocument.Bounds(-256, -256, 256, 256);
        var owner = UUID.randomUUID();
        var map = new MapDocument(UUID.randomUUID(), owner, "minecraft:overworld", paper);
        var terrain = new MapDocument.Terrain("minecraft:taiga", "forest", 80);
        map.terrain.put(new MapDocument.Cell(160, 176, MapDocument.SURFACE), terrain);
        map.observe(new MapDocument.Cell(161, 176, MapDocument.SURFACE), terrain);
        var cursor = new MapNetwork.Vertex(160, 176);
        helper.assertTrue(MapNetwork.biomeUnderCursor(map, paper, cursor).key().equals(terrain.biome()),
                "A discovered biome can be shown far from the center of the overview");
        helper.assertTrue(MapNetwork.biomeUnderCursor(map, paper, new MapNetwork.Vertex(161, 176)).key().isEmpty(),
                "The cursor does not reveal terrain that is pending ink");
        helper.assertTrue(MapNetwork.biomeUnderCursor(map, new MapDocument.Bounds(0, 0, 64, 64), cursor) == null,
                "A stale cursor outside the viewport cannot cache an empty label");
        map.cut(owner, PaperShape.rectangle(new MapDocument.Bounds(155, 170, 165, 180))).orElseThrow();
        helper.assertTrue(MapNetwork.biomeUnderCursor(map, paper, cursor).key().isEmpty(),
                "A removed quadrant has no biome label on the remaining chart");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void hugeChartUsesBoundedWorldAlignedTiles(GameTestHelper helper) throws java.io.IOException {
        var view = new MapDocument.Bounds(-400_001, -312_689, 550_002, 301_317);
        var window = ChartTile.fit(view, 64);
        var first = new ChartTile(window.left(), window.top(), window.level());
        var last = new ChartTile(window.right(), window.bottom(), window.level());
        helper.assertTrue(window.count() <= 64 && first.bounds().contains(view.minX(), view.minZ())
                && last.bounds().contains(view.maxX() - 1, view.maxZ() - 1) && first.valid() && last.valid(),
                "A distant view fits its full extent with a bounded number of aligned regions");

        var map = new MapDocument(UUID.randomUUID(), UUID.randomUUID(), "minecraft:overworld",
                new MapDocument.Bounds(0, 0, 1024, 512));
        var west = new ChartTile(0, 0, 5);
        var east = new ChartTile(1, 0, 5);
        var untouched = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(ChartArtwork.section(map, west)));
        var cell = new MapDocument.Cell(511, 111, MapDocument.SURFACE);
        map.terrain.put(cell, new MapDocument.Terrain("minecraft:taiga", "forest", 72));
        var left = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(ChartArtwork.section(map, west)));
        var right = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(ChartArtwork.section(map, east)));
        int row = cell.z() / 2 + ChartArtwork.GUTTER;
        int column = cell.x() / 2 + ChartArtwork.GUTTER;
        helper.assertTrue(left.getRGB(column, row) != untouched.getRGB(column, row),
                "A single charted quadrant is kept in a distant view");
        for (int offset = 0; offset < ChartArtwork.GUTTER * 2; offset++) {
            helper.assertTrue(left.getRGB(ChartArtwork.CORE + offset, row) == right.getRGB(offset, row),
                    "The adjacent overview tiles share identical pixels at the seam");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void chartRasterIsReusedAcrossDistantEdits(GameTestHelper helper) {
        var owner = UUID.randomUUID();
        var map = new MapDocument(UUID.randomUUID(), owner, "minecraft:overworld", new MapDocument.Bounds(0, 0, 256, 384));
        var terrain = new MapDocument.Terrain("minecraft:beach", "sand", 63);
        map.terrain.put(new MapDocument.Cell(15, 4, MapDocument.SURFACE), terrain);
        var initial = ArtworkNetwork.refresh(map, 0, 0, null);
        map.inkCredits = 2;
        map.observe(new MapDocument.Cell(231, 323, MapDocument.SURFACE), terrain);
        map.chartNext();
        var far = new PaperShape.Point(228, 301);
        var brush = ChartNotes.paint(ChartNotes.BRUSH, 1, "", List.of(far));
        map.notes.put(new ChartNotes.Note(UUID.randomUUID(), owner, ChartNotes.BRUSH, MapDocument.SURFACE, 14, "", far, brush));
        var repeat = ArtworkNetwork.refresh(map, 0, 0, initial);
        helper.assertTrue(repeat.id() == initial.id() && repeat.image() == initial.image(),
                "A distant discovery and brush revision neither repaint nor re-encode this section");
        map.observe(new MapDocument.Cell(16, 4, MapDocument.SURFACE), terrain);
        map.chartNext();
        var seam = ArtworkNetwork.refresh(map, 0, 0, repeat);
        helper.assertTrue(seam.id() != repeat.id() && !java.util.Arrays.equals(seam.image(), repeat.image()),
                "An adjacent discovery repaints the outer contour across the section seam");
        var close = new PaperShape.Point(8, 6);
        var pin = ChartNotes.paint(ChartNotes.PIN, 0, "Porto", List.of(close));
        map.notes.put(new ChartNotes.Note(UUID.randomUUID(), owner, ChartNotes.PIN, MapDocument.SURFACE, 0, "Porto", close, pin));
        var pinned = ArtworkNetwork.refresh(map, 0, 0, seam);
        helper.assertTrue(pinned.id() == seam.id() && pinned.notes() > seam.notes(),
                "A pin updates independently of the parchment texture");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void sharedXaeroWaypointUsesAnOrdinaryPin(GameTestHelper helper) {
        var level = helper.getLevel();
        var player = new net.minecraft.server.level.ServerPlayer(level.getServer(), level,
                new com.mojang.authlib.GameProfile(UUID.randomUUID(), "WaypointAuthor"), net.minecraft.server.level.ClientInformation.createDefault()) {
            @Override public void displayClientMessage(net.minecraft.network.chat.Component message, boolean overlay) { }
        };
        var map = MapDocument.create(player.getUUID(), "minecraft:overworld", 0, 0);
        var code = "xaero-waypoint:Porto^col^ Norte:P:30:~:49:6:false:0:Internal-overworld-waypoints";
        helper.assertTrue(ChartWaypoints.importWaypoint(player, map, code) == ChartWaypoints.Result.NEED_PIN,
                "A survival player needs a pin");
        player.getInventory().setItem(0, new ItemStack(PirateMaps.MAP_PIN.get(), 2));
        player.getInventory().setItem(1, new ItemStack(Items.INK_SAC));
        helper.assertTrue(ChartWaypoints.importWaypoint(player, map, code.replace("Internal-overworld", "Internal-the-nether"))
                == ChartWaypoints.Result.DIMENSION, "The chart cannot receive coordinates for another dimension");
        helper.assertTrue(ChartWaypoints.importWaypoint(player, map, code.replace(":30:", ":-30:"))
                == ChartWaypoints.Result.OUTSIDE, "Negative coordinates outside the sheet are rejected");
        helper.assertTrue(ChartWaypoints.importWaypoint(player, map, code.replace(":30:", ":word:"))
                == ChartWaypoints.Result.FORMAT, "Malformed coordinates are rejected");
        helper.assertTrue(ChartWaypoints.importWaypoint(player, map, code) == ChartWaypoints.Result.DONE,
                "A valid code places a pin");
        helper.assertTrue(ChartWaypoints.importWaypoint(player, map, code) == ChartWaypoints.Result.DUPLICATE,
                "Retrying a code does not create a second pin");
        var note = map.notes.entries.firstEntry().getValue();
        helper.assertTrue(note.label().equals("Porto: Norte") && note.anchor().equals(new PaperShape.Point(30.5 / 16, 49.5 / 16))
                && note.color() == net.minecraft.world.item.DyeColor.ORANGE.getId(), "The name, location and closest dye are kept");
        helper.assertTrue(player.getInventory().getItem(0).getCount() == 1 && map.terrain.isEmpty(),
                "Importing uses one pin and reveals no terrain");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void treasureCluesAndStampsPersistAndFollowTheCut(GameTestHelper helper) {
        var level = helper.getLevel();
        var player = new net.minecraft.server.level.ServerPlayer(level.getServer(), level,
                new com.mojang.authlib.GameProfile(UUID.randomUUID(), "ClueAuthor"), net.minecraft.server.level.ClientInformation.createDefault()) {
            @Override public void displayClientMessage(net.minecraft.network.chat.Component message, boolean overlay) { }
        };
        var owner = player.getUUID();
        var map = MapDocument.create(owner, PirateMaps.dimension(level), 0, 0);
        var clue = "Conte três pedras a partir da enseada. Olhe debaixo da pedra maior entre os pinheiros.";
        var mark = new MapNetwork.EditNote(map.id, ChartNoteCommands.PLACE, null, ChartNotes.CLUE, 0, 0, clue,
                MapDocument.SURFACE, 8, 8, List.of(new PaperShape.Point(3.5, 7)));
        player.getInventory().setItem(0, new ItemStack(PirateMaps.MAP_QUILL.get()));
        helper.assertTrue(!ChartNoteCommands.edit(player, map, mark), "Writing a clue requires ink in survival");
        player.getInventory().setItem(1, new ItemStack(Items.INK_SAC, 3));
        helper.assertTrue(ChartNoteCommands.edit(player, map, mark), "The owner can write the entire clue");
        var stamp = new MapNetwork.EditNote(map.id, ChartNoteCommands.PLACE, null, ChartNotes.STAMP, 0, 2, "",
                MapDocument.SURFACE, 8, 8, List.of(new PaperShape.Point(10, 7)));
        helper.assertTrue(ChartNoteCommands.edit(player, map, stamp), "The quill can apply a stamp with ink");
        var copy = map.copyTerrain(owner, map.paper);
        helper.assertTrue(copy.notes.entries.isEmpty(), "A terrain copy shares neither treasure clues nor stamps");
        var part = map.cut(owner, PaperShape.rectangle(new MapDocument.Bounds(0, 0, 4, 16))).orElseThrow();
        helper.assertTrue(part.notes.entries.size() == 1 && part.notes.entries.firstEntry().getValue().label().equals(clue),
                "The clue travels once with the quadrant containing the mark center");
        helper.assertTrue(map.notes.entries.size() == 1 && map.notes.entries.firstEntry().getValue().tool() == ChartNotes.STAMP,
                "The stamp outside the cut stays on the original chart");
        map.join(part);
        var restored = MapLibrary.readNotes(MapLibrary.writeNotes(map.notes.entries.values()));
        helper.assertTrue(restored.size() == 2 && restored.stream().anyMatch(note -> note.tool() == ChartNotes.CLUE && note.label().equals(clue)),
                "The chart stores the entire clue and its symbol alongside the stamp");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void chartCasePersistsOriginalStacksAndLocksTheHeldSlot(GameTestHelper helper) {
        var level = helper.getLevel();
        var leather = new ItemStack(Items.LEATHER);
        var empty = ItemStack.EMPTY;
        var crafting = CraftingInput.of(3, 3, List.of(empty, leather, empty, leather, new ItemStack(Items.COPPER_INGOT),
                leather, empty, leather, empty));
        var recipe = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, crafting, level).orElseThrow();
        helper.assertTrue(recipe.value().assemble(crafting, level.registryAccess()).is(PirateMaps.CHART_CASE.get()),
                "Leather and copper craft a chart case");
        var player = new net.minecraft.server.level.ServerPlayer(level.getServer(), level,
                new com.mojang.authlib.GameProfile(UUID.randomUUID(), "CaseTester"), net.minecraft.server.level.ClientInformation.createDefault());
        var inventory = player.getInventory();
        var chartCase = new ItemStack(PirateMaps.CHART_CASE.get());
        inventory.setItem(0, chartCase);
        var chart = new ItemStack(PirateMaps.CHART.get());
        var id = UUID.randomUUID();
        PirateMaps.assignId(chart, id);
        inventory.setItem(1, chart);
        inventory.setItem(2, new ItemStack(Items.PAPER));
        var menu = new ChartCaseMenu(1, inventory, 0, chartCase);
        int hotbar = ChartCaseMenu.SIZE + 27;
        helper.assertTrue(menu.quickMoveStack(player, hotbar).isEmpty() && menu.quickMoveStack(player, hotbar + 2).isEmpty(),
                "A chart case and loose paper cannot enter the case");
        helper.assertTrue(!menu.quickMoveStack(player, hotbar + 1).isEmpty() && inventory.getItem(1).isEmpty(),
                "Shift-click moves the original chart into the case");
        var serialized = chartCase.save(level.registryAccess());
        var loaded = ItemStack.parse(level.registryAccess(), serialized).orElseThrow();
        inventory.setItem(0, loaded);
        helper.assertTrue(!menu.stillValid(player), "Replacing the held item invalidates the first container");
        var reopened = new ChartCaseMenu(2, inventory, 0, loaded);
        helper.assertTrue(id.equals(PirateMaps.mapId(reopened.getSlot(0).getItem())), "The saved case retains the original chart ID");
        helper.assertTrue(!reopened.quickMoveStack(player, 0).isEmpty(), "The chart can be withdrawn");
        helper.assertTrue(new ChartCaseMenu(3, inventory, 0, loaded).getSlot(0).getItem().isEmpty(),
                "Removing the chart also clears the stored stack");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void discoveredChunksHaveOuterInkAndSharedEdgesDisappear(GameTestHelper helper) {
        var map = MapDocument.create(UUID.randomUUID(), PirateMaps.dimension(helper.getLevel()), 0, 0);
        var grass = new MapDocument.Terrain("minecraft:plains", "plain", 64);
        int size = ChartArtwork.SIZE, padding = ChartArtwork.GUTTER;
        var picture = new java.awt.image.BufferedImage(size, size, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        map.terrain.put(new MapDocument.Cell(5, 5, MapDocument.SURFACE), grass);
        var lone = new TerrainField(map, 0, 0).paint(picture, -padding, -padding, padding);
        int step = ChartArtwork.PIXELS_PER_CELL;
        int center = 5 * step + step / 2;
        helper.assertTrue(lone.contains(center + 0.5, center + 0.5), "A single discovered chunk has an interior");
        helper.assertTrue(!lone.contains(center + step + 0.5, center + 0.5), "An undiscovered adjoining chunk remains empty");
        int seam = 6 * step;
        int darkBefore = 255;
        for (int x = seam - 6; x <= seam + 5; x++) {
            darkBefore = Math.min(darkBefore, picture.getRGB(x + padding, center + padding) >> 16 & 255);
        }
        helper.assertTrue(darkBefore < 170, "The isolated chunk has engraved ink at its exposed edge");
        map.terrain.put(new MapDocument.Cell(6, 5, MapDocument.SURFACE), grass);
        var connected = new TerrainField(map, 0, 0).paint(picture, -padding, -padding, padding);
        int darkAfter = 255;
        for (int x = seam - 6; x <= seam + 5; x++) {
            darkAfter = Math.min(darkAfter, picture.getRGB(x + padding, center + padding) >> 16 & 255);
        }
        helper.assertTrue(connected.contains(seam + 0.5, center + 0.5) && darkAfter > 200,
                "Side-connected chunks have uninterrupted art instead of a line down their common edge");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void cartographyJoinsOnceAndConsumesTheFragmentAndSlime(GameTestHelper helper) {
        var level = helper.getLevel();
        var player = new net.minecraft.server.level.ServerPlayer(level.getServer(), level,
                new com.mojang.authlib.GameProfile(UUID.randomUUID(), "MapJoiner"), net.minecraft.server.level.ClientInformation.createDefault());
        var table = helper.absolutePos(new BlockPos(0, 2, 0));
        level.setBlockAndUpdate(table, Blocks.CARTOGRAPHY_TABLE.defaultBlockState());
        player.setPos(table.getX() + 0.5, table.getY() + 1, table.getZ() + 0.5);
        var map = MapDocument.create(player.getUUID(), PirateMaps.dimension(level), 0, 0);
        var fragment = map.cut(player.getUUID(), PaperShape.rectangle(new MapDocument.Bounds(7, 0, 16, 16))).orElseThrow();
        var library = MapLibrary.in(level);
        library.add(map);
        library.add(fragment);
        var baseStack = new ItemStack(PirateMaps.CHART.get());
        var fragmentStack = new ItemStack(PirateMaps.CHART.get());
        PirateMaps.assignId(baseStack, map.id);
        PirateMaps.assignId(fragmentStack, fragment.id);
        player.getInventory().setItem(0, baseStack);
        player.getInventory().setItem(player.getInventory().getContainerSize() - 1, fragmentStack);
        Cartography.begin(player, map, table);
        helper.assertTrue(Cartography.join(player, map, fragment.id) == Cartography.JoinResult.SLIME, "A join needs slime in survival");
        helper.assertTrue(!fragmentStack.isEmpty() && library.get(fragment.id) == fragment, "A failed join leaves the fragment intact");
        player.getInventory().setItem(1, new ItemStack(Items.SLIME_BALL, 2));
        helper.assertTrue(Cartography.join(player, map, fragment.id) == Cartography.JoinResult.DONE, "Matching physical pieces join on the table");
        helper.assertTrue(player.getOffhandItem().isEmpty() && library.get(fragment.id) == null
                && player.getInventory().getItem(1).getCount() == 1 && PirateMaps.mapId(baseStack).equals(map.id),
                "The join removes the old fragment ID and consumes slime while preserving the original chart");
        helper.assertTrue(Cartography.join(player, map, fragment.id) != Cartography.JoinResult.DONE,
                "Replaying the operation does not consume another item");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void typicalChartSizesAndTerrainCopiesChargeOnlyOnSuccess(GameTestHelper helper) {
        var level = helper.getLevel();
        var player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "Cartographer"),
                ClientInformation.createDefault()) {
            @Override
            public void displayClientMessage(Component message, boolean overlay) {}
        };
        var table = helper.absolutePos(new BlockPos(0, 2, 0));
        level.setBlockAndUpdate(table, Blocks.CARTOGRAPHY_TABLE.defaultBlockState());
        player.setPos(Vec3.atBottomCenterOf(table.above()));
        verifyPaperAndInkCosts(helper, player, table, 2, 7, 13, 4, 4);
        verifyPaperAndInkCosts(helper, player, table, 4, 2, 7, 2, 2);
        helper.succeed();
    }

    private static void verifyPaperAndInkCosts(GameTestHelper helper, ServerPlayer player, BlockPos table,
                                               int width, int height, int extraPaper, int slime, int copyInk) {
        var level = player.serverLevel();
        var inventory = player.getInventory();
        inventory.clearContent();
        var map = MapDocument.create(player.getUUID(), PirateMaps.dimension(level), 0, 0);
        var library = MapLibrary.in(level);
        library.add(map);
        var sheet = new ItemStack(PirateMaps.CHART.get());
        PirateMaps.assignId(sheet, map.id);
        inventory.setItem(0, sheet);
        Cartography.begin(player, map, table);
        var initial = map.paper;
        var sample = MapDocument.Cell.at(2, 2, MapDocument.SURFACE);
        map.terrain.put(sample, new MapDocument.Terrain("minecraft:beach", "sand", 64));
        map.addLandmark("structure", "minecraft:shipwreck", new BlockPos(2, 65, 2), MapDocument.SURFACE);
        long beforeResize = map.revision;

        var expansion = new MapNetwork.Resize(map.id, initial, 0, 0, width - 1, height - 1, 0, 0, MapDocument.SURFACE);
        var paper = new ItemStack(Items.PAPER, extraPaper);
        var insufficientGlue = new ItemStack(Items.SLIME_BALL, slime - 1);
        inventory.setItem(1, paper);
        inventory.setItem(2, insufficientGlue);
        helper.assertTrue(!Cartography.expand(player, map, expansion) && paper.getCount() == extraPaper
                && insufficientGlue.getCount() == slime - 1 && map.paper.equals(initial) && map.revision == beforeResize,
                "Missing glue leaves the original dimensions, revision and both inventory stacks intact");
        var glue = new ItemStack(Items.SLIME_BALL, slime);
        inventory.setItem(2, glue);
        var expanded = initial.expand(0, 0, width - 1, height - 1);
        helper.assertTrue(Cartography.expand(player, map, expansion) && paper.isEmpty() && glue.isEmpty()
                && map.paper.equals(expanded) && map.terrain.size() == 1 && map.terrain.containsKey(sample),
                "The requested dimensions consume the exact materials and preserve the mapped quadrant at the fixed scale");

        var selection = List.of(new MapNetwork.Vertex(expanded.minX(), expanded.minZ()), new MapNetwork.Vertex(expanded.maxX(), expanded.maxZ()));
        var copy = new MapNetwork.EditPaper(map.id, map.revision, MapNetwork.COPY, selection, 0, 0, MapDocument.SURFACE);
        var copyPaper = new ItemStack(Items.PAPER, width * height);
        var partialInk = new ItemStack(Items.INK_SAC, copyInk - 1);
        inventory.setItem(1, copyPaper);
        inventory.setItem(3, partialInk);
        helper.assertTrue(!Cartography.editPaper(player, map, copy) && copyPaper.getCount() == width * height
                && partialInk.getCount() == copyInk - 1 && copy.revision() == map.revision,
                "An incomplete copy purchase does not charge the paper or the ink");
        var ink = new ItemStack(Items.INK_SAC, copyInk);
        inventory.setItem(3, ink);
        helper.assertTrue(Cartography.editPaper(player, map, copy) && copyPaper.isEmpty() && ink.isEmpty(),
                "Copying the requested rectangle consumes the full paper and ink price");
        var duplicate = library.get(PirateMaps.mapId(inventory.getItem(1)));
        helper.assertTrue(duplicate != null && !duplicate.id.equals(map.id) && duplicate.paper.equals(expanded)
                && duplicate.terrain.equals(map.terrain) && duplicate.landmarks.isEmpty() && map.landmarks.size() == 1,
                "The purchase creates independent terrain with no landmark and leaves the original unchanged");
    }

    @GameTest(template = "empty")
    public static void positionConsentIsPerChartAndRemotelyRevocable(GameTestHelper helper) {
        var level = helper.getLevel();
        var cartographer = new net.minecraft.server.level.ServerPlayer(level.getServer(), level,
                new com.mojang.authlib.GameProfile(UUID.randomUUID(), "Cartographer"), net.minecraft.server.level.ClientInformation.createDefault());
        var guest = new net.minecraft.server.level.ServerPlayer(level.getServer(), level,
                new com.mojang.authlib.GameProfile(UUID.randomUUID(), "Shipmate"), net.minecraft.server.level.ClientInformation.createDefault());
        guest.setPos(96, 70, 96);
        var map = MapDocument.create(cartographer.getUUID(), PirateMaps.dimension(level), 96, 96);
        var library = new MapLibrary();
        library.add(map);
        java.util.function.Function<UUID, net.minecraft.server.level.ServerPlayer> online = id -> guest.getUUID().equals(id) ? guest : null;
        helper.assertTrue(ChartPositions.visible(cartographer, map, map.paper, online).isEmpty(), "Position sharing starts disabled");
        helper.assertTrue(!ChartPositions.change(guest, library, map, true), "A player cannot grant location access remotely");
        var item = new ItemStack(PirateMaps.CHART.get());
        PirateMaps.assignId(item, map.id);
        guest.getInventory().setItem(9, item);
        helper.assertTrue(!ChartPositions.change(guest, library, map, true), "A chart stowed in the inventory does not grant physical access");
        guest.getInventory().setItem(9, ItemStack.EMPTY);
        guest.getInventory().setItem(0, item);
        helper.assertTrue(ChartPositions.change(guest, library, map, true), "A player holding the chart can opt in for their own position");
        helper.assertTrue(ChartPositions.visible(cartographer, map, map.paper, online).size() == 1, "The authorized live position is visible");
        var restored = MapLibrary.load(library.save(new net.minecraft.nbt.CompoundTag(), level.registryAccess()), level.registryAccess());
        helper.assertTrue(restored.sharingPosition(guest.getUUID()).map(document -> document.id).toList().equals(List.of(map.id)),
                "The per-chart consent survives saving and loading");
        var selection = new MapDocument.Bounds(1, 1, 9, 9);
        var copy = map.copyTerrain(cartographer.getUUID(), selection);
        var fragment = map.cut(cartographer.getUUID(), PaperShape.rectangle(selection)).orElseThrow();
        helper.assertTrue(copy.positionShares.isEmpty() && fragment.positionShares.isEmpty() && map.positionShares.contains(guest.getUUID()),
                "New copies and cutouts have no consent from the source chart");
        guest.getInventory().setItem(0, ItemStack.EMPTY);
        helper.assertTrue(!ChartPositions.change(cartographer, library, map, false), "A map owner cannot revoke somebody else's authorization");
        helper.assertTrue(ChartPositions.change(guest, library, map, false), "A player can revoke their consent remotely");
        helper.assertTrue(!ChartPositions.change(guest, library, map, true) && library.sharingPosition(guest.getUUID()).findAny().isEmpty(),
                "Reauthorization requires returning to the chart");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void neighboringPictureSectionsShareIdenticalPixels(GameTestHelper helper) throws java.io.IOException {
        var owner = UUID.randomUUID();
        var map = new MapDocument(UUID.randomUUID(), owner, PirateMaps.dimension(helper.getLevel()),
                new MapDocument.Bounds(-16, -16, 16, 16));
        for (int z = -16; z < 16; z++) {
            for (int x = -16; x < 16; x++) {
                var point = new MapDocument.Cell(x, z, MapDocument.SURFACE);
                String type = z + x / 3 > 3 ? "water" : x - z > 1 ? "forest" : "mountain";
                map.terrain.put(point, new MapDocument.Terrain("minecraft:taiga", type, 64));
            }
        }
        map.addLandmark("structure", "pirate_visual:harbor", new BlockPos(0, 64, -1), MapDocument.SURFACE);
        var west = readPicture(map, -1, -1);
        var east = readPicture(map, 0, -1);
        var south = readPicture(map, -1, 0);
        int core = ChartArtwork.CORE;
        helper.assertTrue(west.getWidth() == ChartArtwork.textureSize(0), "Detailed charts retain the fine ink grid");
        for (int coordinate = 0; coordinate < west.getWidth(); coordinate++) {
            for (int i = 0; i < ChartArtwork.GUTTER * 2; i++) {
                helper.assertTrue(west.getRGB(core + i, coordinate) == east.getRGB(i, coordinate),
                        "The horizontal texture boundary differs at " + coordinate + ", " + i);
                helper.assertTrue(west.getRGB(coordinate, core + i) == south.getRGB(coordinate, i),
                        "The vertical texture boundary differs at " + coordinate + ", " + i + " ("
                                + Integer.toHexString(west.getRGB(coordinate, core + i)) + " versus "
                                + Integer.toHexString(south.getRGB(coordinate, i)) + ")");
            }
        }
        byte[] paper = ChartArtwork.section(map, -1, -1);
        map.terrain.put(new MapDocument.Cell(-2, -2, -2), new MapDocument.Terrain("alexscaves:magnetic_caves", "cave", -30));
        helper.assertTrue(java.util.Arrays.equals(paper, ChartArtwork.section(map, -1, -1)),
                "Archived underground samples must not change the surface picture");
        helper.succeed();
    }

    private static java.awt.image.BufferedImage readPicture(MapDocument map, int x, int z) throws java.io.IOException {
        return javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(ChartArtwork.section(map, x, z)));
    }

    @GameTest(template = "empty")
    public static void craftChartWithPaperCompassAndInk(GameTestHelper helper) {
        var level = helper.getLevel();
        var input = CraftingInput.of(3, 1, List.of(new ItemStack(Items.PAPER), new ItemStack(Items.COMPASS), new ItemStack(Items.INK_SAC)));
        var found = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level);
        helper.assertTrue(found.isPresent(), "The sea chart recipe is missing");
        var result = found.orElseThrow().value().assemble(input, level.registryAccess());
        helper.assertTrue(result.is(PirateMaps.CHART.get()), "The registered recipe did not craft a sea chart");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void unopenedChartQueuesTheRouteAndSpendsInkAsItRevealsIt(GameTestHelper helper) {
        var level = helper.getLevel();
        var player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "SurveyRoute"),
                ClientInformation.createDefault());
        var chart = new ItemStack(PirateMaps.CHART.get());
        player.getInventory().setItem(12, chart);
        var first = helper.absolutePos(BlockPos.ZERO);
        var start = MapDocument.Cell.at(first.getX(), first.getZ(), MapDocument.SURFACE);
        surveyAt(player, start);
        var chartId = PirateMaps.mapId(chart);
        helper.assertTrue(chartId != null, "Carrying a new chart starts the survey without opening it");
        var map = MapLibrary.in(level).get(chartId);
        helper.assertTrue(map != null && map.ownership.canEdit(player.getUUID()), "The surveyor controls the newly initialized chart");
        var route = new ArrayList<MapDocument.Cell>();
        int dx = start.x() - map.paper.minX() < 8 ? 1 : -1;
        int dz = start.z() - map.paper.minZ() < 8 ? 1 : -1;
        for (int i = 0; i < 13; i++) {
            var cell = new MapDocument.Cell(start.x() + i % 4 * dx, start.z() + i / 4 * dz, MapDocument.SURFACE);
            route.add(cell);
            surveyAt(player, cell);
        }
        helper.assertTrue(map.terrain.isEmpty() && List.copyOf(map.pending.keySet()).equals(route),
                "The path without ink remains blank and queues each quadrant once in visit order");

        var last = route.getLast();
        var ink = new ItemStack(Items.INK_SAC);
        player.getInventory().setItem(13, ink);
        surveyAt(player, last);
        helper.assertTrue(ink.isEmpty() && map.terrain.keySet().containsAll(route.subList(0, 4))
                && map.terrain.size() == 4 && map.inkCredits == 8, "The first ink sac starts with the oldest quadrants");
        for (int i = 0; i < 4; i++) surveyAt(player, last);
        helper.assertTrue(map.terrain.size() == 12 && map.inkCredits == 0 && map.pending.size() == 1 && map.pending.containsKey(last),
                "One ink sac reveals twelve quadrants and the unexplored paper stays blank when it runs out");
        var refill = new ItemStack(Items.INK_SAC, 2);
        player.getInventory().setItem(13, refill);
        surveyAt(player, last);
        surveyAt(player, start);
        helper.assertTrue(map.pending.isEmpty() && map.terrain.keySet().containsAll(route)
                && refill.getCount() == 1 && map.inkCredits == 11, "Refilling paints the remaining quadrant and revisits are free");
        helper.succeed();
    }

    private static void surveyAt(ServerPlayer player, MapDocument.Cell cell) {
        int size = MapDocument.CELL_SIZE;
        player.setPos((cell.x() + 0.5) * size, player.serverLevel().getMaxBuildHeight() - 8, (cell.z() + 0.5) * size);
        player.setXRot(90);
        player.tickCount += 10;
        NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(player));
    }

    @GameTest(template = "empty")
    public static void quickChartPickupAndStoragePreserveTheOriginalPermissions(GameTestHelper helper) {
        var level = helper.getLevel();
        var finder = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "ChartFinder"),
                ClientInformation.createDefault());
        var anchor = helper.absolutePos(BlockPos.ZERO);
        var creator = UUID.randomUUID();
        var originalEditor = UUID.randomUUID();
        var temporaryEditor = UUID.randomUUID();
        var map = MapDocument.create(creator, PirateMaps.dimension(level), anchor.getX(), anchor.getZ());
        map.ownership.changeEditor(creator, originalEditor, true);
        MapLibrary.in(level).add(map);
        var stack = new ItemStack(PirateMaps.CHART.get());
        PirateMaps.assignId(stack, map.id);
        var slot = finder.getInventory();

        pickUpChart(finder, stack);
        helper.assertTrue(map.ownership.changeEditor(finder.getUUID(), temporaryEditor, true), "The finder can manage editors immediately");
        slot.setItem(0, ItemStack.EMPTY);
        NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(finder));
        helper.assertTrue(map.ownership.controller().equals(creator) && map.ownership.activeEditors().equals(java.util.Set.of(originalEditor)),
                "Storing the item before the next tick restores the creator and their original editors");

        pickUpChart(finder, stack);
        map.ownership.custodyTicks = 42;
        NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedOutEvent(finder));
        helper.assertTrue(map.ownership.controller().equals(finder.getUUID()) && map.ownership.custodyTicks == 42,
                "Logging out with the sheet pauses custody without advancing the clock");

        slot.setItem(0, ItemStack.EMPTY);
        pickUpChart(finder, stack);
        helper.assertTrue(map.ownership.custodyTicks == 0, "Dropping and retrieving the same sheet before an inventory tick restarts custody");
        slot.setItem(0, ItemStack.EMPTY);
        NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedOutEvent(finder));
        helper.assertTrue(map.ownership.controller().equals(creator) && map.ownership.activeEditors().equals(java.util.Set.of(originalEditor)),
                "Storing the sheet and disconnecting before the next tick restores the creator's permissions");
        helper.succeed();
    }

    private static void pickUpChart(ServerPlayer holder, ItemStack stack) {
        holder.getInventory().setItem(0, stack.copy());
        var drop = new ItemEntity(holder.level(), holder.getX(), holder.getY(), holder.getZ(), stack.copy());
        NeoForge.EVENT_BUS.post(new ItemEntityPickupEvent.Post(holder, drop, stack));
    }

    @GameTest(template = "empty")
    public static void annotationsConsumeMaterialsAndCheckEditorPermissions(GameTestHelper helper) {
        var level = helper.getLevel();
        var messages = new java.util.ArrayList<net.minecraft.network.chat.Component>();
        var player = new net.minecraft.server.level.ServerPlayer(level.getServer(), level,
                new com.mojang.authlib.GameProfile(UUID.randomUUID(), "ChartMaker"), net.minecraft.server.level.ClientInformation.createDefault()) {
            @Override
            public void displayClientMessage(net.minecraft.network.chat.Component message, boolean overlay) {
                messages.add(message);
            }
        };
        var map = MapDocument.create(UUID.randomUUID(), PirateMaps.dimension(level), 0, 0);
        var point = new PaperShape.Point(2, 3);
        var pin = new MapNetwork.EditNote(map.id, ChartNoteCommands.PLACE, null, ChartNotes.PIN, 14, 0, "Porto",
                MapDocument.SURFACE, 2, 3, List.of(point));
        var inventory = player.getInventory();
        inventory.setItem(0, new ItemStack(PirateMaps.MAP_PIN.get(), 2));
        helper.assertTrue(!ChartNoteCommands.edit(player, map, pin), "An unauthorized reader cannot add a note");
        map.ownership.editors.add(player.getUUID());
        helper.assertTrue(!ChartNoteCommands.edit(player, map, pin) && inventory.getItem(0).getCount() == 2,
                "A named pin needs ink and a rejected placement keeps the pin");
        inventory.setItem(2, new ItemStack(Items.INK_SAC, 2));
        helper.assertTrue(ChartNoteCommands.edit(player, map, pin) && inventory.getItem(0).getCount() == 1,
                "One pin is consumed for one marker");
        var marker = map.notes.entries.firstEntry().getValue();
        var rename = new MapNetwork.EditNote(map.id, ChartNoteCommands.REVISE, marker.id(), ChartNotes.PIN, 11, 0, "Enseada",
                MapDocument.SURFACE, 2, 3, List.of(point));
        helper.assertTrue(ChartNoteCommands.edit(player, map, rename) && map.notes.entries.get(marker.id()).label().equals("Enseada")
                && map.notes.entries.get(marker.id()).color() == 14 && inventory.getItem(0).getCount() == 1,
                "Renaming a placed pin preserves its selected color and inventory cost");
        inventory.setItem(1, new ItemStack(PirateMaps.MAP_QUILL.get()));
        var text = new MapNetwork.EditNote(map.id, ChartNoteCommands.PLACE, null, ChartNotes.QUILL, 15, 0, "São Jorge",
                MapDocument.SURFACE, 2, 3, List.of(point));
        helper.assertTrue(ChartNoteCommands.edit(player, map, text) && ChartNoteCommands.edit(player, map, text)
                && inventory.getItem(2).getCount() == 1, "Writing twice uses residual ink from the first use");
        var writing = map.notes.entries.lastEntry().getValue();
        var moved = new PaperShape.Point(3, 4);
        var revise = new MapNetwork.EditNote(map.id, ChartNoteCommands.REVISE, writing.id(), ChartNotes.QUILL,
                15, 4, "São Jorge", MapDocument.SURFACE, 2, 3, List.of(moved));
        helper.assertTrue(ChartNoteCommands.edit(player, map, revise), "Resize and move the quill label");
        var saved = MapLibrary.readNotes(MapLibrary.writeNotes(map.notes.entries.values())).stream()
                .filter(n -> n.id().equals(writing.id())).findFirst().orElseThrow();
        helper.assertTrue(saved.size() == 4 && saved.anchor().equals(moved), "Persist the new anchor and type size");
        inventory.setItem(3, new ItemStack(PirateMaps.MAP_BRUSH.get()));
        var stroke = new MapNetwork.EditNote(map.id, ChartNoteCommands.PLACE, null, ChartNotes.BRUSH, 14, 1, "",
                MapDocument.SURFACE, 2, 3, List.of(point, new PaperShape.Point(7, 3)));
        helper.assertTrue(!ChartNoteCommands.edit(player, map, stroke) && messages.size() == 2,
                "A brush needs the selected pigment and reports when it is missing");
        inventory.setItem(4, new ItemStack(Items.RED_DYE, 2));
        helper.assertTrue(ChartNoteCommands.edit(player, map, stroke) && ChartNoteCommands.edit(player, map, stroke)
                && inventory.getItem(4).getCount() == 1, "The balance of a dye is available for subsequent strokes");
        var restored = MapLibrary.readNotes(MapLibrary.writeNotes(map.notes.entries.values()));
        helper.assertTrue(restored.size() == 5 && restored.stream().anyMatch(note -> note.label().equals("São Jorge")),
                "Saved notes preserve all shapes and accented lettering");
        var removePin = new MapNetwork.EditNote(map.id, ChartNoteCommands.ERASE, marker.id(), ChartNotes.PIN, 0, 0, "",
                MapDocument.SURFACE, 2, 3, List.of(point));
        helper.assertTrue(ChartNoteCommands.edit(player, map, removePin) && !ChartNoteCommands.edit(player, map, removePin),
                "Removing the pin succeeds once");
        var returnedPin = inventory.getItem(5);
        var returnedColor = returnedPin.get(DataComponents.DYED_COLOR);
        helper.assertTrue(returnedPin.is(PirateMaps.MAP_PIN.get()) && returnedPin.getCount() == 1
                && returnedPin.getHoverName().getString().equals("Enseada")
                && returnedColor != null && returnedColor.rgb() == ChartArtwork.pigment(14),
                "The returned pin keeps its name and original color");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void serverLibraryUsesOneChartAcrossDimensions(GameTestHelper helper) {
        var level = helper.getLevel();
        var map = MapDocument.create(UUID.randomUUID(), PirateMaps.dimension(level), 0, 0);
        MapLibrary.in(level).add(map);
        var nether = level.getServer().getLevel(net.minecraft.world.level.Level.NETHER);
        helper.assertTrue(nether != null && MapLibrary.in(nether).get(map.id) == map,
                "Chart IDs must resolve in every dimension using the same world save");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void cutMovesTheTerrainAndRefillRestoresOnlyTerrain(GameTestHelper helper) {
        var map = MapDocument.create(UUID.randomUUID(), PirateMaps.dimension(helper.getLevel()), 0, 0);
        var area = PaperShape.rectangle(new MapDocument.Bounds(1, 1, 5, 5));
        var tile = new MapDocument.Cell(2, 2, MapDocument.SURFACE);
        var sample = new MapDocument.Terrain("alexscaves:primordial_caves", "cave", 40);
        map.terrain.put(tile, sample);
        var pin = new net.minecraft.core.BlockPos(36, 40, 36);
        map.addLandmark("structure", "alexscaves:dino_bowl", pin, MapDocument.SURFACE);
        var fragment = map.cut(UUID.randomUUID(), area).orElseThrow();
        helper.assertTrue(!map.terrain.containsKey(tile) && map.landmarks.isEmpty(), "The original lost the selected map content");
        helper.assertTrue(fragment.terrain.containsKey(tile) && fragment.landmarks.size() == 1, "The fragment received the selected content");
        helper.assertTrue(map.fill(area) && map.terrain.containsKey(tile) && map.landmarks.isEmpty(), "Refill only restores terrain");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void carpetChartUsesTheWholeTwoBySevenSurface(GameTestHelper helper) {
        var level = helper.getLevel();
        var start = helper.absolutePos(new BlockPos(0, 4, 0));
        for (int z = 0; z < 7; z++) {
            for (int x = 0; x < 2; x++) {
                BlockPos surface = start.offset(x, 0, z);
                level.setBlockAndUpdate(surface.below(), Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(surface, Blocks.RED_CARPET.defaultBlockState());
            }
        }
        var geometry = ChartSurface.find(level, start, Direction.UP, Direction.NORTH, 2, 7);
        helper.assertTrue(geometry != null, "Aligned carpet supports a full 2 by 7 chart");
        helper.assertTrue(Math.abs(geometry.origin().y - (start.getY() + 1.0 / 16 + ChartSurface.PAPER_OFFSET)) < 1e-7,
                "The paper uses the carpet's top rather than a full block height");
        helper.assertTrue(geometry.bounds().getXsize() == 2 && geometry.bounds().getZsize() == 7,
                "The hit plane occupies the complete rectangle");

        var map = MapDocument.create(UUID.randomUUID(), PirateMaps.dimension(level), 0, 0);
        map.expandTo(map.paper.expand(0, 0, 1, 6));
        var point = new PaperShape.Point(3, 8);
        map.notes.put(new ChartNotes.Note(UUID.randomUUID(), map.ownership.owner, ChartNotes.PIN, MapDocument.SURFACE,
                14, "Porto", point, ChartNotes.paint(ChartNotes.PIN, 0, "Porto", List.of(point))));
        MapLibrary.in(level).add(map);
        var chart = PirateMaps.MOUNTED_CHART.get().create(level);
        if (chart == null) throw new IllegalStateException("Mounted chart registry is missing");
        chart.mount(map, geometry);
        helper.assertTrue(chart.artwork() != null && chart.artwork().id().equals(map.id)
                && chart.artwork().bounds().equals(map.paper), "Both views use the same full-resolution chart artwork");
        helper.assertTrue(level.addFreshEntity(chart), "A chart entity can be placed above carpet");
        var farCorner = geometry.supportAt(1, 6);
        var visitor = new net.minecraft.server.level.ServerPlayer(level.getServer(), level,
                new com.mojang.authlib.GameProfile(UUID.randomUUID(), "TestVisitor"), net.minecraft.server.level.ClientInformation.createDefault());
        var blocked = new net.neoforged.neoforge.event.level.BlockEvent.BreakEvent(level, farCorner, level.getBlockState(farCorner), visitor);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(blocked);
        helper.assertTrue(blocked.isCanceled(), "A visitor cannot remove a chart by breaking its support");
        var foundation = farCorner.below();
        var undermined = new net.neoforged.neoforge.event.level.BlockEvent.BreakEvent(level, foundation,
                level.getBlockState(foundation), visitor);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(undermined);
        helper.assertTrue(undermined.isCanceled(), "A visitor cannot detach a chart indirectly by removing the carpet's foundation");
        map.ownership.editors.add(visitor.getUUID());
        var allowed = new net.neoforged.neoforge.event.level.BlockEvent.BreakEvent(level, farCorner, level.getBlockState(farCorner), visitor);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(allowed);
        helper.assertTrue(!allowed.isCanceled(), "An authorized editor can remove the support");
        var allowedFoundation = new net.neoforged.neoforge.event.level.BlockEvent.BreakEvent(level, foundation,
                level.getBlockState(foundation), visitor);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(allowedFoundation);
        helper.assertTrue(!allowedFoundation.isCanceled(), "A chart editor can also remove the carpet's foundation");
        level.setBlockAndUpdate(farCorner, Blocks.AIR.defaultBlockState());
        helper.assertTrue(ChartSurface.find(level, start, Direction.UP, Direction.NORTH, 2, 7) == null,
                "A missing corner prevents placement");
        chart.tick();
        helper.assertTrue(chart.isRemoved(), "An existing chart detaches when a corner loses its support");
        var drops = level.getEntitiesOfClass(ItemEntity.class, geometry.bounds().inflate(2), item -> map.id.equals(PirateMaps.mapId(item.getItem())));
        helper.assertTrue(drops.size() == 1, "Detaching drops exactly one chart with the same document ID");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void surfacesRejectIncompleteFacesAndHeightChanges(GameTestHelper helper) {
        var level = helper.getLevel();
        var start = helper.absolutePos(new BlockPos(0, 5, 0));
        level.setBlockAndUpdate(start, Blocks.STONE_SLAB.defaultBlockState());
        var flat = ChartSurface.find(level, start, Direction.UP, Direction.NORTH, 1, 1);
        helper.assertTrue(flat != null && Math.abs(flat.inset() - 0.5) < 1e-7, "A lower slab supports its top plane");
        level.setBlockAndUpdate(start.east(), Blocks.STONE.defaultBlockState());
        helper.assertTrue(ChartSurface.find(level, start, Direction.UP, Direction.NORTH, 2, 1) == null,
                "A slab and a full block are not level with each other");
        level.setBlockAndUpdate(start, Blocks.FLOWER_POT.defaultBlockState());
        helper.assertTrue(ChartSurface.find(level, start, Direction.UP, Direction.NORTH, 1, 1) == null,
                "A flower pot is too narrow to support a chart");
        level.setBlockAndUpdate(start, Blocks.STONE_BRICK_STAIRS.defaultBlockState());
        helper.assertTrue(ChartSurface.find(level, start, Direction.UP, Direction.NORTH, 1, 1) == null,
                "The top step does not support the complete chart");
        level.setBlockAndUpdate(start, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(start.below(), Blocks.STONE.defaultBlockState());
        var wall = ChartSurface.find(level, start, Direction.NORTH, Direction.SOUTH, 1, 2);
        helper.assertTrue(wall != null && wall.bounds().getYsize() == 2 && wall.origin().z < start.getZ(),
                "The wall chart covers the correct wall plane");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void temporaryCompassUsesLatestDeathAndExpiresByArrival(GameTestHelper helper) {
        var level = helper.getLevel();
        var player = new net.minecraft.server.level.ServerPlayer(level.getServer(), level,
                new com.mojang.authlib.GameProfile(UUID.randomUUID(), "CompassTest"), net.minecraft.server.level.ClientInformation.createDefault());
        var first = helper.absolutePos(new BlockPos(0, 4, 0));
        var last = first.offset(12, 0, 0);
        RecoveryCompass.begin(player, first);
        RecoveryCompass.issue(player);
        var previous = player.getInventory().getItem(0);
        RecoveryCompass.begin(player, last);
        RecoveryCompass.issue(player);
        var current = player.getInventory().getItem(0);
        var compass = PirateMaps.RECOVERY_COMPASS.get();
        var target = current.get(net.minecraft.core.component.DataComponents.LODESTONE_TRACKER);
        helper.assertTrue(current.is(compass) && target != null && target.target().orElseThrow().pos().equals(last),
                "The respawn compass points at the most recent death");
        compass.inventoryTick(previous, level, player, 0, true);
        helper.assertTrue(previous.isEmpty(), "A compass from a previous death expires");
        player.setPos(net.minecraft.world.phys.Vec3.atCenterOf(first));
        compass.inventoryTick(current, level, player, 0, true);
        helper.assertTrue(!current.isEmpty(), "The earlier death site does not dismiss the active compass");
        player.setPos(net.minecraft.world.phys.Vec3.atCenterOf(last));
        compass.inventoryTick(current, level, player, 0, true);
        helper.assertTrue(current.isEmpty(), "Arriving at the current site dismisses the compass without a body");
        helper.succeed();
    }
}
