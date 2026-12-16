package br.com.toin.piratemaps;

import com.mojang.logging.LogUtils;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = PirateMaps.ID, value = Dist.CLIENT)
final class ChartScaleComparison {
    private static final boolean ENABLED = Boolean.getBoolean("pirate_maps.scale_qa");
    private static final String RUN_ID = LocalDateTime.now().format(DateTimeFormatter.ofPattern("uuuuMMdd-HHmmss"));
    private static final int[] SCALES = {128, 256, 512};
    private static final List<Format> FORMATS = List.of(new Format(1, 1), new Format(2, 7), new Format(4, 2));
    private static final ClientTestCaptures CAPTURES = new ClientTestCaptures();
    private static final MapDocument.Terrain WATER = new MapDocument.Terrain("minecraft:ocean", "water", 62);
    private static final MapDocument.Terrain BEACH = new MapDocument.Terrain("minecraft:beach", "sand", 65);
    private static final MapDocument.Terrain WOODS = new MapDocument.Terrain("minecraft:taiga", "taiga", 89);
    private static final MapDocument.Terrain GRASS = new MapDocument.Terrain("minecraft:plains", "plain", 73);
    private static final MapDocument.Terrain PEAKS = new MapDocument.Terrain("minecraft:jagged_peaks", "mountain", 138);
    private static int loginTicks;
    private static int warmup;
    private static int sample;
    private static int step;
    private static int ready;

    @SubscribeEvent
    static void tick(ClientTickEvent.Post event) {
        if (!ENABLED || sample == FORMATS.size() * SCALES.length) return;
        var client = Minecraft.getInstance();
        var server = client.getSingleplayerServer();
        if (server == null || client.player == null) {
            if (++loginTicks == 800) {
                var screen = client.screen;
                client.stop();
                throw new IllegalStateException("The scale QA world did not open. Screen: "
                        + (screen == null ? "none" : screen.getClass().getSimpleName()));
            }
            return;
        }
        if (++warmup < 30) return;
        var format = FORMATS.get(sample / SCALES.length);
        int scale = SCALES[sample % SCALES.length];
        try {
            if (++step == 1) {
                UUID player = client.player.getUUID();
                client.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
                server.submit(() -> prepare(server.getPlayerList().getPlayer(player), format, scale)).join();
            }
            if (step == 8) client.gameMode.useItem(client.player, InteractionHand.MAIN_HAND);
            if (step > 500) throw new IllegalStateException("The scale comparison did not finish loading " + format + " at " + scale);
            if (!(client.screen instanceof ChartScreen chart)) return;
            if (ready == 0) {
                chart.keyPressed(GLFW.GLFW_KEY_HOME, 0, 0);
                ready = step;
            }
            if (step - ready < 10 || !chart.artworkReady()) return;
            client.getToasts().clear();
            CAPTURES.take(client, RUN_ID + "-carta-" + format.columns + "x" + format.rows + "-" + scale + ".png");
            chart.onClose();
            ready = 0;
            step = 0;
            if (++sample == FORMATS.size() * SCALES.length) {
                CAPTURES.await();
                LogUtils.getLogger().info("Pirate Maps scale comparison PASS: captured three fixed scales in three paper formats");
                client.stop();
            }
        } catch (RuntimeException failure) {
            client.stop();
            throw failure;
        }
    }

    private static void prepare(ServerPlayer player, Format format, int scale) {
        int width = format.columns * scale / MapDocument.CELL_SIZE;
        int height = format.rows * scale / MapDocument.CELL_SIZE;
        int centerX = Math.floorDiv(player.getBlockX(), MapDocument.CELL_SIZE);
        int centerZ = Math.floorDiv(player.getBlockZ(), MapDocument.CELL_SIZE);
        var bounds = new MapDocument.Bounds(centerX - width / 2, centerZ - height / 2, centerX + width / 2, centerZ + height / 2);
        var level = player.serverLevel();
        var map = new MapDocument(UUID.randomUUID(), player.getUUID(), PirateMaps.dimension(level), bounds);
        for (int z = bounds.minZ(); z < bounds.maxZ(); z++) {
            for (int x = bounds.minX(); x < bounds.maxX(); x++) {
                map.terrain.put(new MapDocument.Cell(x, z, MapDocument.SURFACE), coast(x - centerX, z - centerZ));
            }
        }
        if (bounds.contains(centerX - 2, centerZ + 2)) {
            map.addLandmark("structure", "minecraft:village_plains",
                    new BlockPos((centerX - 2) * 16 + 8, 66, (centerZ + 2) * 16 + 8), MapDocument.SURFACE);
        }
        var route = List.of(new PaperShape.Point(centerX - 2, centerZ + 3), new PaperShape.Point(centerX + 6, centerZ + 8),
                new PaperShape.Point(centerX + 10, centerZ + 17), new PaperShape.Point(centerX + 21, centerZ + 21),
                new PaperShape.Point(centerX + 30, centerZ + 25));
        var ink = ChartNotes.paint(ChartNotes.BRUSH, 1, "", route).intersect(PaperShape.rectangle(bounds));
        map.notes.put(new ChartNotes.Note(UUID.randomUUID(), player.getUUID(), ChartNotes.BRUSH, MapDocument.SURFACE,
                14, "", route.getFirst(), ink));
        MapLibrary.in(level).add(map);
        var stack = new ItemStack(PirateMaps.CHART.get());
        PirateMaps.assignId(stack, map.id);
        player.getInventory().setItem(player.getInventory().selected, stack);
    }

    private static MapDocument.Terrain coast(int x, int z) {
        double shore = x + 0.15 * z - 1.3 * Math.sin(z * 0.33) + Math.sin(z * 0.14);
        double isle = Math.pow((x - 19.0) / 7, 2) + Math.pow((z - 20.0) / 10, 2);
        double land = Math.min(shore * 0.25 + 1, isle);
        if (land > 1) return WATER;
        if (land > 0.70) return BEACH;
        if (x < -9 && Math.sin(z * 0.24) > 0.1) return PEAKS;
        return Math.sin((x - z) * 0.31) + Math.cos(z * 0.32) > 0.35 ? WOODS : GRASS;
    }

    private record Format(int columns, int rows) {}
}
