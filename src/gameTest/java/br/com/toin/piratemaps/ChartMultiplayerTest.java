package br.com.toin.piratemaps;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = PirateMaps.ID, value = Dist.CLIENT)
final class ChartMultiplayerTest {
    private static final String ROLE = System.getProperty("pirate_maps.multiplayer_qa", "");
    private static final String GUEST = "PirateEditorQA";
    private static final String WORLD_FOLDER = "Pirate Multiplayer QA " + System.currentTimeMillis();
    private static final int PORT = Integer.getInteger("pirate_maps.multiplayer_qa_port", 31961);
    private static final boolean HOST = ROLE.equals("host");
    private static final String RUN_ID = java.time.LocalDateTime.now()
            .format(java.time.format.DateTimeFormatter.ofPattern("uuuuMMdd-HHmmss"));
    private static final ClientTestCaptures CAPTURES = new ClientTestCaptures();
    private static final LinkedHashMap<UUID, ChartNotes.Note> received = new LinkedHashMap<>();
    private static boolean configured;
    private static boolean openedWorld;
    private static CompletableFuture<Void> listener;
    private static CompletableFuture<Boolean> fixture;
    private static boolean fixtureReady;
    private static UUID chartId;
    private static UUID guestId;
    private static boolean mayEdit;
    private static List<ArtworkSample> restoredArtwork = List.of();
    private static Phase phase = Phase.OPEN;
    private static int ticks;

    @SubscribeEvent
    static void tick(ClientTickEvent.Post event) {
        if (ROLE.isEmpty() || phase == Phase.DONE) return;
        var client = Minecraft.getInstance();
        if (!configured) configure(client);
        if (client.screen instanceof AccessibilityOnboardingScreen onboarding) {
            onboarding.onClose();
            return;
        }
        if (HOST && !openedWorld && client.screen instanceof TitleScreen title) {
            openedWorld = true;
            var settings = new LevelSettings("Pirate Multiplayer QA", GameType.SURVIVAL, false, Difficulty.PEACEFUL,
                    true, new GameRules(), WorldDataConfiguration.DEFAULT);
            client.createWorldOpenFlows().createFreshLevel(WORLD_FOLDER, settings,
                    new WorldOptions(228171L, false, false), registries -> registries.registryOrThrow(Registries.WORLD_PRESET)
                            .getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), title);
        }
        if (client.player == null || client.level == null || client.gameMode == null) return;
        if (++ticks > 9600) throw new IllegalStateException("Multiplayer " + ROLE + " stalled in " + phase + ", notes " + received.size());
        client.getToasts().clear();
        if (HOST && !prepareWorld(client)) return;

        if (phase == Phase.OPEN || phase == Phase.REOPEN) {
            var charts = client.level.getEntitiesOfClass(MountedChart.class, client.player.getBoundingBox().inflate(6));
            if (charts.isEmpty() || charts.getFirst().artwork() == null) return;
            var mounted = charts.getFirst();
            if (phase == Phase.REOPEN && !mounted.artwork().id().equals(chartId)) {
                throw new IllegalStateException("The reloaded mounted chart did not preserve its document ID");
            }
            chartId = mounted.artwork().id();
            client.gameMode.interact(client.player, mounted, InteractionHand.MAIN_HAND);
            phase = phase == Phase.OPEN ? Phase.DRAW : Phase.RESTORED;
            return;
        }
        if (!(client.screen instanceof ChartScreen chart)) return;
        var player = client.player.getUUID();
        long own = received.values().stream().filter(note -> note.author().equals(player)).count();
        long other = received.size() - own;
        switch (phase) {
            case DRAW -> {
                if (!chart.artworkReady()) return;
                chart.mouseClicked(44, 12, 0);
                if (HOST) chart.mouseClicked(196, 19, 0);
                draw(chart, HOST ? -41 : 26, HOST ? -19 : 12);
                phase = Phase.SYNC;
            }
            case SYNC -> {
                if (own != 1 || other != (HOST ? 2 : 1) || !chart.artworkReady()) return;
                screenshot(client, "edicao-compartilhada");
                if (HOST) {
                    PacketDistributor.sendToServer(new MapNetwork.EditNote(chartId, ChartNoteCommands.UNDO, null,
                            ChartNotes.BRUSH, 0, 0, "", MapDocument.SURFACE, 0, 0, List.of()));
                } else {
                    draw(chart, 26, -19);
                }
                phase = Phase.UNDO;
            }
            case UNDO -> {
                if ((HOST ? own != 0 || other != 2 : own != 2 || other != 0) || !chart.artworkReady()) return;
                screenshot(client, "desfazer-individual");
                if (HOST) {
                    guestId = received.firstEntry().getValue().author();
                    PacketDistributor.sendToServer(new ChartCrew.Request(chartId, ChartCrew.REVOKE, "", guestId));
                }
                phase = Phase.REVOKED;
            }
            case REVOKED -> {
                if (HOST) {
                    var server = client.getSingleplayerServer();
                    if (ticks % 10 != 0 || !server.submit(() -> server.getPlayerList().getPlayer(guestId) == null).join()) return;
                    phase = Phase.REOPEN;
                    received.clear();
                    client.level.disconnect();
                    client.disconnect();
                    client.createWorldOpenFlows().openWorld(WORLD_FOLDER,
                            () -> { throw new IllegalStateException("Could not reopen the multiplayer QA world"); });
                } else if (!mayEdit) {
                    if (own != 2 || other != 0 || chart.mouseClicked(44, 12, 0)) {
                        throw new IllegalStateException("The former editor lost the chart or retained editing controls");
                    }
                    screenshot(client, "edicao-revogada");
                    CAPTURES.await();
                    LogUtils.getLogger().info("Pirate Maps multiplayer QA PASS guest saw both editors, retained both strokes after undo, and could only read after revocation");
                    phase = Phase.DONE;
                    client.level.disconnect();
                    client.disconnect(new TitleScreen());
                    client.stop();
                }
            }
            case RESTORED -> {
                if (!chart.artworkReady() || own != 0 || other != 2) return;
                if (restoredArtwork.isEmpty()) restoredArtwork = readSavedArtwork(client.getSingleplayerServer());
                for (var part : restoredArtwork) {
                    var visible = ClientChartArtwork.get(chartId, 0, part.x(), part.z(), 0, 0);
                    if (visible == null) return;
                    if (visible.fingerprint() != part.fingerprint()) {
                        throw new IllegalStateException("Reloaded artwork differs from the saved chart in " + part.x() + ", " + part.z());
                    }
                }
                screenshot(client, "servidor-reiniciado");
                CAPTURES.await();
                LogUtils.getLogger().info("Pirate Maps multiplayer QA PASS host saw both editors, undid only its own stroke, and reopened the saved chart with permission revoked");
                phase = Phase.DONE;
                client.stop();
            }
            default -> { }
        }
    }

    private static void configure(Minecraft client) {
        configured = true;
        client.options.pauseOnLostFocus = false;
        client.options.renderDistance().set(5);
        client.options.simulationDistance().set(5);
        client.options.framerateLimit().set(40);
        client.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
        var snapshots = MapNetwork.receiveSnapshot;
        MapNetwork.receiveSnapshot = packet -> {
            snapshots.accept(packet);
            if (packet.id().equals(chartId)) mayEdit = packet.editor();
        };
        var downstream = MapNetwork.receiveNotes;
        MapNetwork.receiveNotes = packet -> {
            downstream.accept(packet);
            if (!packet.id().equals(chartId)) return;
            if (packet.first()) received.clear();
            for (var note : packet.notes()) received.put(note.id(), note);
        };
    }

    private static boolean prepareWorld(Minecraft client) {
        if (fixtureReady) return true;
        var server = client.getSingleplayerServer();
        if (server == null) return false;
        if (listener == null) {
            listener = server.submit(() -> listen(server));
            return false;
        }
        if (!listener.isDone()) return false;
        listener.join();
        if (fixture == null && ticks % 10 == 0) {
            var owner = client.player.getUUID();
            fixture = server.submit(() -> {
                var guest = server.getPlayerList().getPlayerByName(GUEST);
                if (guest == null) return false;
                mount(server.getPlayerList().getPlayer(owner), guest);
                return true;
            });
        }
        if (fixture != null && fixture.isDone()) {
            fixtureReady = fixture.join();
            fixture = null;
        }
        return fixtureReady;
    }

    private static void listen(IntegratedServer server) {
        try {
            server.setUsesAuthentication(false);
            server.getConnection().startTcpServerListener(InetAddress.getByName("127.0.0.1"), PORT);
            LogUtils.getLogger().info("Pirate Maps multiplayer QA LISTEN 127.0.0.1:{}", PORT);
        } catch (IOException error) {
            throw new IllegalStateException("Cannot start the loopback QA server", error);
        }
    }

    private static void mount(ServerPlayer owner, ServerPlayer guest) {
        var level = owner.serverLevel();
        var spawn = level.getSharedSpawnPos();
        int x = (spawn.getX() & ~15) + 8, z = (spawn.getZ() & ~15) + 8;
        var table = new BlockPos(x, spawn.getY() + 4, z);
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
            level.setBlockAndUpdate(table.offset(dx, 0, dz), Blocks.SPRUCE_SLAB.defaultBlockState());
        }
        int cellX = Math.floorDiv(x, MapDocument.CELL_SIZE), cellZ = Math.floorDiv(z, MapDocument.CELL_SIZE);
        int half = MapDocument.CELLS_PER_PAPER_BLOCK / 2;
        var map = new MapDocument(UUID.randomUUID(), owner.getUUID(), PirateMaps.dimension(level),
                new MapDocument.Bounds(cellX - half, cellZ - half, cellX + half, cellZ + half));
        map.ownership.editors.add(guest.getUUID());
        for (int dz = 3; dz <= 12; dz++) for (int dx = 3; dx <= 12; dx++) {
            String kind = dx + dz > 16 ? "forest" : "plain";
            String biome = kind.equals("forest") ? "minecraft:forest" : "minecraft:plains";
            map.terrain.put(new MapDocument.Cell(map.paper.minX() + dx, map.paper.minZ() + dz, MapDocument.SURFACE),
                    new MapDocument.Terrain(biome, kind, 64));
        }
        MapLibrary.in(level).add(map);
        var surface = ChartSurface.find(level, table, Direction.UP, Direction.NORTH, 1, 1);
        var chart = PirateMaps.MOUNTED_CHART.get().create(level);
        if (chart == null || surface == null) throw new IllegalStateException("Cannot mount the multiplayer test chart");
        chart.mount(map, surface);
        if (!level.addFreshEntity(chart)) throw new IllegalStateException("Multiplayer fixture entity was rejected");
        for (ServerPlayer player : List.of(owner, guest)) {
            player.teleportTo(x + (player == owner ? -0.5 : 1.5), table.getY() + 0.5, z + 1.5);
            player.getInventory().add(new ItemStack(PirateMaps.MAP_BRUSH.get()));
            player.getInventory().add(new ItemStack(player == owner ? Items.RED_DYE : Items.BLACK_DYE, 16));
        }
    }

    private static void draw(ChartScreen chart, int offsetX, int offsetY) {
        double x = chart.width / 2.0 + offsetX, y = chart.height / 2.0 + offsetY;
        chart.mouseClicked(x, y, 0);
        chart.mouseDragged(x + 10, y + 2, 0, 10, 2);
        chart.mouseDragged(x + 20, y + 6, 0, 10, 4);
        chart.mouseReleased(x + 20, y + 6, 0);
    }

    private static List<ArtworkSample> readSavedArtwork(IntegratedServer server) {
        return server.submit(() -> {
            var map = MapLibrary.in(server.overworld()).get(chartId);
            if (map == null || map.ownership.canEdit(guestId) || map.notes.entries.size() != 2
                    || map.notes.entries.values().stream().anyMatch(note -> !note.author().equals(guestId))) {
                throw new IllegalStateException("Reloaded world did not preserve the notes and revoked permission");
            }
            int section = ChartArtwork.SECTION;
            var parts = new ArrayList<ArtworkSample>();
            for (int z = Math.floorDiv(map.paper.minZ(), section); z <= Math.floorDiv(map.paper.maxZ() - 1, section); z++) {
                for (int x = Math.floorDiv(map.paper.minX(), section); x <= Math.floorDiv(map.paper.maxX() - 1, section); x++) {
                    parts.add(new ArtworkSample(x, z, Arrays.hashCode(ChartArtwork.section(map, x, z))));
                }
            }
            return List.copyOf(parts);
        }).join();
    }

    private static void screenshot(Minecraft client, String step) {
        CAPTURES.take(client, RUN_ID + "-" + ROLE + "-" + step + ".png");
    }

    private enum Phase { OPEN, DRAW, SYNC, UNDO, REVOKED, REOPEN, RESTORED, DONE }
    private record ArtworkSample(int x, int z, int fingerprint) { }
}
