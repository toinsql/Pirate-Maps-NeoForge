package br.com.toin.piratemaps;

import com.mojang.logging.LogUtils;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = PirateMaps.ID, value = Dist.CLIENT)
final class ChartVisualTest {
    private static final boolean ENABLED = Boolean.getBoolean("pirate_maps.visual_qa");
    private static final ClientTestCaptures CAPTURES = new ClientTestCaptures();
    private static final String TREASURE_CLUE = "Na enseada, conte três pedras depois do pinheiro. O baú fica sob a última pedra.";
    private static final String IMPORTED_PIN = "Enseada do Farol";
    private static final List<Layout> LAYOUTS = List.of(new Layout(1, 1), new Layout(2, 7),
            new Layout(4, 2), new Layout(8, 6), new Layout(18, 12), new Layout(48, 32), new Layout(360, 180));
    private static final String RUN_ID = java.time.LocalDateTime.now()
            .format(java.time.format.DateTimeFormatter.ofPattern("uuuuMMdd-HHmmss"));
    private static int ticks;
    private static int waiting;
    private static int startupTicks;
    private static boolean done;
    private static CompletableFuture<Void> fixture;
    private static MapDocument document;
    private static BlockPos deck;
    private static int wallChart;
    private static BlockPos joinTable;
    private static UUID cutout;
    private static Set<UUID> chartsBeforeCut;
    private static UUID storedCopy;
    private static int layoutIndex;
    private static int scaleTick;
    private static int mountedTick;
    private static int largeMount;
    private static long openedAt;
    private static ScaleFixture scaleFixture;
    private static long scaleTraffic;
    private static final Set<ChartTile> SCALE_TILES = new HashSet<>();

    @SubscribeEvent
    static void tick(ClientTickEvent.Post event) {
        if (!ENABLED || done) return;
        var client = Minecraft.getInstance();
        var server = client.getSingleplayerServer();
        try {
            if (server == null || client.player == null) {
                if (++startupTicks > 1200) throw new IllegalStateException("The disposable visual QA world did not open");
                return;
            }
            drive(client, server);
        } catch (RuntimeException failure) {
            done = true;
            try {
                screenshot(client, "falha-visual.png");
                CAPTURES.await();
            } catch (RuntimeException captureFailure) {
                failure.addSuppressed(captureFailure);
            } finally {
                client.stop();
            }
            throw failure;
        }
    }

    // Preview real baked item models without issuing a recovery ticket or changing the player's inventory.
    @SubscribeEvent
    static void previewItems(net.neoforged.neoforge.client.event.RenderGuiEvent.Post event) {
        if (!ENABLED || ticks < 46 || ticks > 55) return;
        var gui = event.getGuiGraphics();
        var items = List.of(PirateMaps.CHART.get(), PirateMaps.CHART_CASE.get(), PirateMaps.MAP_BRUSH.get(),
                PirateMaps.MAP_QUILL.get(), PirateMaps.MAP_PIN.get(), PirateMaps.RECOVERY_COMPASS.get());
        for (int scale : new int[]{1, 2}) {
            gui.pose().pushPose();
            gui.pose().translate(gui.guiWidth() / 2 - 60 * scale, scale == 1 ? 12 : 36, 0);
            gui.pose().scale(scale, scale, 1);
            gui.fill(-2, -2, 122, 22, 0xff37312c);
            for (int i = 0; i < items.size(); i++) {
                gui.fill(i * 20 + 1, 1, i * 20 + 19, 19, 0xff8b8b8b);
                gui.renderItem(items.get(i).getDefaultInstance(), i * 20 + 2, 2);
            }
            gui.pose().popPose();
        }
    }

    private static void drive(Minecraft client, MinecraftServer server) {
        boolean waitingForScreen = ticks == 87 || ticks == 281 || ticks == 494 || ticks == 624;
        boolean waitingForArtwork = ticks == 99 || ticks == 111 || ticks == 120 || ticks == 124 || ticks == 314 || ticks == 329 || ticks == 509 || ticks == 549 || ticks == 589
                || ticks == 664 || ticks == 714;
        if (waitingForScreen || waitingForArtwork) {
            if (!(client.screen instanceof ChartScreen screen) || (waitingForArtwork && !screen.artworkReady())) {
                if (++waiting > 500) throw new IllegalStateException("Chart artwork was still loading at visual test step " + ticks);
                return;
            }
            waiting = 0;
        }
        if (ticks == 35) {
            if (fixture.isCompletedExceptionally()) fixture.join();
            if (!fixture.isDone() || PirateMaps.mapId(client.player.getMainHandItem()) == null) {
                if (++waiting > 500) throw new IllegalStateException("Held chart did not arrive");
                return;
            }
            waiting = 0;
            client.player.setYRot(0);
            client.player.setXRot(52);
        }
        if (++ticks == 30) {
            client.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
            measureScalePackets();
            UUID id = client.player.getUUID();
            fixture = server.submit(() -> prepare(server.getPlayerList().getPlayer(id)));
        }
        if (ticks == 52) screenshot(client, "00-icones.png");
        if (ticks == 60) screenshot(client, "00-carta-na-mao.png");
        if (ticks == 61) {
            client.player.setXRot(30);
            client.player.setYRot(90);
        }
        if (ticks == 64) screenshot(client, "00b-carta-inclinada.png");
        if (ticks == 65) {
            client.player.setYRot(180);
            fixture.join();
            PacketDistributor.sendToServer(new MapNetwork.OpenHeld());
        }
        if (ticks == 88) chart(client).keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_HOME, 0, 0);
        if (ticks == 85 || ticks == 115 || ticks == 145 || ticks == 170 || ticks == 200) client.getToasts().clear();
        if (ticks == 100) {
            var chart = chart(client);
            if (client.getResourceManager().getResource(PirateMaps.key("textures/gui/chart_palette.png")).isPresent()) {
                checkPalette(client, server);
            }
            screenshot(client, "01-carta.png");
            chart.mouseScrolled(chart.width / 2.0, chart.height / 2.0, 0, 4);
            chart.mouseDragged(chart.width / 2.0, chart.height / 2.0, 2, 188, 32);
        }
        if (ticks == 112) {
            var chart = chart(client);
            screenshot(client, "01b-relevo.png");
            chart.mouseDragged(chart.width / 2.0, chart.height / 2.0, 2, -364, -48);
        }
        if (ticks == 121) {
            var chart = chart(client);
            screenshot(client, "01c-litoral.png");
            chart.mouseDragged(chart.width / 2.0, chart.height / 2.0, 2, 176, 16);
            chart.mouseClicked(19, 62, 0);
        }
        if (ticks == 125) {
            var chart = chart(client);
            screenshot(client, "02-pincel-e-paleta.png");
            int x = chart.width / 2, y = chart.height / 2;
            chart.mouseClicked(x + 19, y + 24, 0);
            for (int step = 1; step <= 16; step++) {
                chart.mouseDragged(x + 19 + 2 * step, y + 24 + step / 2.0, 0, 2, 0.5);
            }
            chart.mouseReleased(x + 51, y + 32, 0);
        }
        if (ticks == 140) {
            var c = chart(client);
            c.mouseClicked(19, 83, 0);
            c.mouseClicked(c.width / 2 - 40, c.height / 2 + 24, 0);
            if (!(c.getFocused() instanceof EditBox box)) throw new IllegalStateException("Missing quill editor");
            box.insertText("São Jorge");
            c.mouseScrolled(0, 0, 0, 1);
        }
        if (ticks == 145) {
            var c = chart(client);
            c.mouseClicked(c.width / 2 - 35, c.height / 2 + 30, 0);
            c.mouseDragged(c.width / 2 - 70, c.height / 2 + 39, 0, -35, 9);
            c.mouseReleased(c.width / 2 - 70, c.height / 2 + 39, 0);
        }
        if (ticks == 150) {
            screenshot(client, "02b-escrita.png");
            chart(client).keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE, 0, 0);
            chart(client).mouseClicked(19, 83, 0);
        }
        if (ticks == 155) {
            screenshot(client, "03-traco-pelo-cliente.png");
            if (!server.submit(() -> document.notes.entries.size() == 4).join()) {
                throw new IllegalStateException("The client's brush stroke did not reach the server");
            }
            chart(client).onClose();
            client.options.hideGui = true;
        }
        if (ticks == 185) {
            screenshot(client, "04-carta-sobre-lajes.png");
            UUID id = client.player.getUUID();
            server.execute(() -> {
                var player = server.getPlayerList().getPlayer(id);
                player.teleportTo(deck.getX() + 7.9, deck.getY() + 0.5, deck.getZ() - 1.65);
                player.lookAt(EntityAnchorArgument.Anchor.EYES, new Vec3(deck.getX() + 7.9, deck.getY() + 3.05, deck.getZ() + 2.98));
            });
        }
        if (ticks == 222) {
            screenshot(client, "05-carta-na-parede.png");
            UUID id = client.player.getUUID();
            server.execute(() -> {
                var player = server.getPlayerList().getPlayer(id);
                player.teleportTo(deck.getX() + 7.38, deck.getY() + 0.5, deck.getZ() + 1.67);
                player.lookAt(EntityAnchorArgument.Anchor.EYES, new Vec3(deck.getX() + 8.07, deck.getY() + 2.96, deck.getZ() + 2.97));
            });
        }
        if (ticks == 256) {
            screenshot(client, "06-alfinete-na-parede.png");
            if (client.level.getEntity(wallChart) instanceof MountedChart mounted) {
                client.gameMode.interact(client.player, mounted, net.minecraft.world.InteractionHand.MAIN_HAND);
            } else throw new IllegalStateException("The wall chart is not tracked by the client");
        }
        if (ticks == 282) {
            chart(client).keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_HOME, 0, 0);
        }
        if (ticks == 315) {
            screenshot(client, "07-carta-reaberta-da-parede.png");
            client.options.hideGui = false;
        }
        if (ticks == 318) {
            var chart = chart(client);
            double scale = Math.min((chart.width - 40.0) / 64, (chart.height - 72.0) / 32);
            chart.mouseDragged(chart.width / 2.0, chart.height / 2.0, org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_MIDDLE,
                    scale * 23, -scale * 10.5);
            chart.mouseScrolled(chart.width / 2.0, chart.height / 2.0, 0, 6);
        }
        if (ticks == 330) {
            screenshot(client, "10-quadrantes-isolados.png");
            chart(client).keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_HOME, 0, 0);
        }
        if (ticks == 340) {
            var chart = chart(client);
            chart.mouseClicked(chart.width - 20, 62, 0);
        }
        if (ticks == 368) {
            UUID id = client.player.getUUID();
            if (!server.submit(() -> document.positionShares.contains(id)).join()) {
                throw new IllegalStateException("The chart did not register physical opt-in from the normal button");
            }
            chart(client).onClose();
            server.submit(() -> {
                var player = server.getPlayerList().getPlayer(id);
                var inventory = player.getInventory();
                for (int i = 0; i < inventory.getContainerSize(); i++) {
                    if (document.id.equals(PirateMaps.mapId(inventory.getItem(i)))) inventory.setItem(i, ItemStack.EMPTY);
                }
                int x = deck.getX() - 24, z = deck.getZ();
                int y = player.serverLevel().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                player.teleportTo(x + 0.5, y + 0.1, z + 0.5);
            }).join();
            net.minecraft.client.KeyMapping.click(com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM
                    .getOrCreate(org.lwjgl.glfw.GLFW.GLFW_KEY_H));
        }
        if (ticks == 395) {
            if (!(client.screen instanceof ChartPositionScreen positions)) {
                throw new IllegalStateException("The location sharing shortcut did not open the position screen");
            }
            screenshot(client, "08-posicao-autorizada.png");
            int right = positions.width - Math.max(9, (positions.width - 320) / 2);
            positions.mouseClicked(right - 31, 64, 0);
        }
        if (ticks == 425) {
            UUID id = client.player.getUUID();
            if (server.submit(() -> document.positionShares.contains(id)).join()) {
                throw new IllegalStateException("The remote screen did not revoke position sharing");
            }
            screenshot(client, "09-posicao-revogada.png");
        }
        if (ticks == 450) {
            client.screen.onClose();
            UUID id = client.player.getUUID();
            server.submit(() -> prepareJoin(server.getPlayerList().getPlayer(id))).join();
        }
        if (ticks == 475) {
            var hit = new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(joinTable), Direction.UP, joinTable, false);
            client.gameMode.useItemOn(client.player, net.minecraft.world.InteractionHand.MAIN_HAND, hit);
        }
        if (ticks == 495) {
            var chart = chart(client);
            chart.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_X, 0, 0);
            for (var point : List.of(new MapNetwork.Vertex(2, -6), new MapNetwork.Vertex(9, -3),
                    new MapNetwork.Vertex(7, 5), new MapNetwork.Vertex(-2, 3))) {
                chart.mouseClicked(chart.width / 2.0 + point.x() * 12, chart.height / 2.0 + point.z() * 12, 0);
            }
        }
        if (ticks == 500 || ticks == 535 || ticks == 580) client.getToasts().clear();
        if (ticks == 510) {
            screenshot(client, "11a-previa-recorte.png");
            chart(client).keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER, 0, 0);
        }
        if (ticks == 530) {
            UUID id = client.player.getUUID();
            server.submit(() -> equipCutout(server.getPlayerList().getPlayer(id))).join();
        }
        if (ticks == 550) {
            screenshot(client, "11-recorte-na-mesa.png");
            chart(client).keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_J, 0, 0);
        }
        if (ticks == 590) {
            if (!server.submit(() -> MapLibrary.in(server.overworld()).get(cutout) == null
                    && document.sheet().sameOutline(PaperShape.rectangle(document.paper))).join()) {
                throw new IllegalStateException("The client did not join the chart's fragment at the cartography table");
            }
            screenshot(client, "12-recorte-recolado.png");
            chart(client).onClose();
            UUID id = client.player.getUUID();
            server.submit(() -> {
                var player = server.getPlayerList().getPlayer(id);
                player.getInventory().setItem(14, new ItemStack(PirateMaps.MAP_QUILL.get()));
                player.getInventory().setItem(15, new ItemStack(net.minecraft.world.item.Items.INK_SAC, 3));
                player.getInventory().setItem(16, new ItemStack(PirateMaps.MAP_PIN.get()));
            }).join();
        }
        if (ticks == 605 || ticks == 695) PacketDistributor.sendToServer(new MapNetwork.OpenHeld());
        if (ticks == 625) {
            var chart = chart(client);
            chart.mouseClicked(19, 104, 0);
            chart.mouseClicked(82, 12, 0);
            chart.mouseClicked(chart.width / 2.0 - 42, chart.height / 2.0 - 32, 0);
            chart.mouseClicked(19, 124, 0);
            chart.mouseClicked(chart.width / 2.0 + 46, chart.height / 2.0 - 16, 0);
            if (!(chart.getFocused() instanceof EditBox clue)) throw new IllegalStateException("The treasure tool did not open its clue editor");
            clue.insertText(TREASURE_CLUE);
            chart.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER, 0, 0);
        }
        if (ticks == 637) chart(client).keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE, 0, 0);
        if (ticks == 640) {
            var chart = chart(client);
            chart.mouseClicked(chart.width - 20, 83, 0);
            if (!(client.screen instanceof ChartWaypointScreen importer) || !(importer.getFocused() instanceof EditBox code)) {
                throw new IllegalStateException("The chart did not open the waypoint importer");
            }
            int x = Math.floorDiv(client.player.getBlockX(), 16) * 16 - 79;
            int z = Math.floorDiv(client.player.getBlockZ(), 16) * 16 + 69;
            code.insertText("xaero-waypoint:" + IMPORTED_PIN + ":F:" + x + ":~:" + z + ":6:false:0:Internal-overworld");
            client.getToasts().clear();
        }
        if (ticks == 645 && client.screen instanceof ChartWaypointScreen importer) {
            screenshot(client, "16-importar-xaero.png");
            importer.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER, 0, 0);
        }
        if (ticks == 665) {
            if (!server.submit(() -> document.notes.entries.values().stream().anyMatch(note -> note.tool() == ChartNotes.STAMP)
                    && document.notes.entries.values().stream().anyMatch(note -> note.tool() == ChartNotes.CLUE && note.label().equals(TREASURE_CLUE))
                    && document.notes.entries.values().stream().anyMatch(note -> note.tool() == ChartNotes.PIN && note.label().equals(IMPORTED_PIN))).join()) {
                throw new IllegalStateException("The stamp, full treasure clue or imported waypoint did not reach the server");
            }
            screenshot(client, "13-carimbo-e-pista.png");
            chart(client).onClose();
            UUID id = client.player.getUUID();
            server.submit(() -> {
                document.ownership.transfer(id, UUID.randomUUID());
                MapLibrary.in(server.overworld()).setDirty();
            }).join();
        }
        if (ticks == 715) {
            var chart = chart(client);
            if (chart.mouseClicked(19, 124, 0) || !chart.mouseClicked(chart.width / 2.0 + 46, chart.height / 2.0 - 16, 0)) {
                throw new IllegalStateException("The reader should open the clue without the editing tools");
            }
        }
        if (ticks == 727) {
            screenshot(client, "14-leitura-pista.png");
            chart(client).onClose();
            UUID id = client.player.getUUID();
            server.submit(() -> prepareCase(server.getPlayerList().getPlayer(id))).join();
        }
        if (ticks == 745 || ticks == 825) {
            client.gameMode.useItem(client.player, net.minecraft.world.InteractionHand.MAIN_HAND);
        }
        if (ticks == 775) {
            var menu = caseScreen(client).getMenu();
            for (var slot : menu.slots) {
                var id = PirateMaps.mapId(slot.getItem());
                if (slot.index >= ChartCaseMenu.SIZE && (document.id.equals(id) || storedCopy.equals(id))) {
                    client.gameMode.handleInventoryMouseClick(menu.containerId, slot.index, 0, ClickType.QUICK_MOVE, client.player);
                }
            }
        }
        if (ticks == 805) caseScreen(client).onClose();
        if (ticks == 855) {
            var menu = caseScreen(client).getMenu();
            var ids = new HashSet<UUID>();
            for (int slot = 0; slot < ChartCaseMenu.SIZE; slot++) {
                var id = PirateMaps.mapId(menu.getSlot(slot).getItem());
                if (id != null) ids.add(id);
            }
            if (!ids.equals(Set.of(document.id, storedCopy))) throw new IllegalStateException("Reopening the case lost the stored charts");
            client.getToasts().clear();
        }
        if (ticks == 860) {
            screenshot(client, "15-estojo-de-cartas.png");
            caseScreen(client).onClose();
        }
        if (ticks > 869 && layoutIndex < LAYOUTS.size()) testScale(client, server);
        if (layoutIndex == LAYOUTS.size() && testLargeMount(client, server)) {
            CAPTURES.await();
            LogUtils.getLogger().info("Pirate Maps visual test verified the chart tools, case and all {} zoom fixtures", LAYOUTS.size());
            done = true;
            client.stop();
        }
    }

    private static void testScale(Minecraft client, net.minecraft.server.MinecraftServer server) {
        var layout = LAYOUTS.get(layoutIndex);
        if (++scaleTick == 1) {
            UUID id = client.player.getUUID();
            scaleFixture = server.submit(() -> prepareScale(server.getPlayerList().getPlayer(id), layout)).join();
            scaleTraffic = 0;
            SCALE_TILES.clear();
        }
        if (scaleTick == 8) {
            openedAt = System.nanoTime();
            client.gameMode.useItem(client.player, net.minecraft.world.InteractionHand.MAIN_HAND);
        }
        if (scaleTick == 20) chart(client).keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_HOME, 0, 0);
        if (scaleTick <= 25 || !chart(client).artworkReady()) {
            if (scaleTick > 600) throw new IllegalStateException("The scale chart did not finish loading: " + layout);
            return;
        }
        client.getToasts().clear();
        screenshot(client, "17-escala-" + layout.width() + "x" + layout.height() + ".png");
        var loaded = SCALE_TILES.stream().filter(tile ->
                client.getTextureManager().getTexture(ClientChartArtwork.location(scaleFixture.chart(), tile), null)
                        instanceof net.minecraft.client.renderer.texture.DynamicTexture).toList();
        int textures = loaded.size();
        if (textures == 0 || scaleTraffic == 0) throw new IllegalStateException("The chart profile captured no art or payload");
        long rgbaBytes = loaded.stream()
                .mapToLong(tile -> (long) ChartArtwork.textureSize(tile.level()) * ChartArtwork.textureSize(tile.level()) * Integer.BYTES).sum();
        LogUtils.getLogger().info("Pirate Maps scale {}x{}: full art visible in {} ms, {} FPS, chart NBT {} bytes compressed, "
                        + "{} chart payload bytes before transport compression, {} resident textures ({} bytes per RGBA copy)",
                layout.width(), layout.height(), (System.nanoTime() - openedAt) / 1_000_000, client.getFps(),
                scaleFixture.savedBytes(), scaleTraffic, textures, rgbaBytes);
        chart(client).onClose();
        // The large synthetic scale sheets belong to this run only. Serializing
        // all seven on every shutdown exhausted the visual test world's heap.
        UUID synthetic = scaleFixture.chart();
        server.submit(() -> {
            var library = MapLibrary.in(server.overworld());
            var sheet = library.get(synthetic);
            if (sheet != null) library.consume(sheet);
        }).join();
        scaleFixture = null;
        scaleTick = 0;
        layoutIndex++;
    }

    private static void measureScalePackets() {
        var artwork = ArtworkNetwork.receive;
        ArtworkNetwork.receive = packet -> {
            if (measuring(packet.id())) {
                SCALE_TILES.add(packet.tile());
                measurePacket(ArtworkNetwork.Picture.CODEC, packet);
            }
            artwork.accept(packet);
        };
        var snapshots = MapNetwork.receiveSnapshot;
        MapNetwork.receiveSnapshot = packet -> {
            if (measuring(packet.id())) measurePacket(MapNetwork.Snapshot.CODEC, packet);
            snapshots.accept(packet);
        };
        var notes = MapNetwork.receiveNotes;
        MapNetwork.receiveNotes = packet -> {
            if (measuring(packet.id())) measurePacket(MapNetwork.NotesBatch.CODEC, packet);
            notes.accept(packet);
        };
    }

    private static boolean measuring(UUID chart) {
        return scaleFixture != null && scaleFixture.chart().equals(chart);
    }

    private static <T> void measurePacket(net.minecraft.network.codec.StreamCodec<net.minecraft.network.FriendlyByteBuf, T> codec,
                                          T packet) {
        var buffer = new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        try {
            codec.encode(buffer, packet);
            scaleTraffic += buffer.readableBytes();
        } finally {
            buffer.release();
        }
    }

    private static boolean testLargeMount(Minecraft client, net.minecraft.server.MinecraftServer server) {
        int tick = ++mountedTick;
        UUID id = client.player.getUUID();
        if (tick == 1) {
            largeMount = server.submit(() -> prepareLargeMount(server.getPlayerList().getPlayer(id))).join();
            client.options.hideGui = true;
        }
        var entity = client.level.getEntity(largeMount);
        if (tick >= 45 && tick < 121) {
            if (!(entity instanceof MountedChart mounted) || mounted.artwork() == null) {
                if (tick == 120) throw new IllegalStateException("The large mounted chart was not tracked");
                return false;
            }
            var window = ChartTile.fit(mounted.artwork().bounds(), 64);
            if (window.level() == 0) throw new IllegalStateException("The mount fixture did not need overview tiles");
            for (int z = window.top(); z <= window.bottom(); z++) {
                for (int x = window.left(); x <= window.right(); x++) {
                    var location = ClientChartArtwork.location(mounted.artwork().id(), new ChartTile(x, z, window.level()));
                    if (!(client.getTextureManager().getTexture(location, null) instanceof net.minecraft.client.renderer.texture.DynamicTexture)) {
                        if (tick == 120) throw new IllegalStateException("The mount did not load its full artwork");
                        return false;
                    }
                }
            }
            screenshot(client, "18-carta-grande-no-chao.png");
            mountedTick = 121;
            server.submit(() -> {
                var player = server.getPlayerList().getPlayer(id);
                var front = player.serverLevel().getEntity(largeMount).position().add(8.8, 0, -0.9);
                player.teleportTo(front.x, front.y + 1.4, front.z);
                player.lookAt(EntityAnchorArgument.Anchor.EYES, front.add(0, -0.05, 2.3));
            }).join();
            return false;
        }
        if (tick == 158 && entity instanceof MountedChart mounted) {
            screenshot(client, "19-detalhe-carta-grande-no-chao.png");
            client.options.hideGui = false;
            client.gameMode.interact(client.player, mounted, net.minecraft.world.InteractionHand.MAIN_HAND);
        }
        if (tick == 179) chart(client).keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_HOME, 0, 0);
        if (tick > 183 && tick < 351 && chart(client).artworkReady()) {
            screenshot(client, "20-carta-grande-reaberta.png");
            LogUtils.getLogger().info("Pirate Maps verified overview textures across the mounted 18x12 chart and opened it by interaction");
            chart(client).onClose();
            mountedTick = 351;
            server.submit(() -> {
                var player = server.getPlayerList().getPlayer(id);
                var level = player.serverLevel();
                var source = net.minecraft.world.item.MapItem.create(level, player.getBlockX(), player.getBlockZ(), (byte) 1, true, true);
                var data = level.getMapData(source.get(net.minecraft.core.component.DataComponents.MAP_ID));
                for (int i = 0; i < data.colors.length; i++) {
                    int x = i % 128, z = i / 128;
                    double shore = Math.hypot(x-68, z-60) + 6*Math.sin(z*.14) + 4*Math.cos(x*.23);
                    if (shore > 47) data.colors[i] = (byte)(shore < 49 || (z % 4 == 0 && x % 9 < 4) ? 105 : 106);
                }
                net.minecraft.world.level.saveddata.maps.MapItemSavedData.addTargetDecoration(source,
                        new BlockPos(data.centerX + 24, 64, data.centerZ - 28), "+",
                        net.minecraft.world.level.saveddata.maps.MapDecorationTypes.RED_X);
                player.getInventory().setItem(player.getInventory().selected, source);
            }).join();
            return false;
        }
        if (tick == 375) {
            if (PirateMaps.mapId(client.player.getMainHandItem()) == null) throw new IllegalStateException("Map not imported");
            var imported = PirateMaps.mapId(client.player.getMainHandItem());
            server.submit(() -> {
                var map = MapLibrary.in(server.getPlayerList().getPlayer(id).serverLevel()).get(imported);
                if (!map.readOnly || !map.terrain.isEmpty() || !map.pending.isEmpty())
                    throw new IllegalStateException("The protected map accepted new terrain");
                for (byte color : map.prints.getFirst().colors())
                    if (color != 0 && color != 105 && color != 106)
                        throw new IllegalStateException("Vanilla changed the chart before import");
            }).join();
            PacketDistributor.sendToServer(new MapNetwork.OpenHeld());
        }
        if (tick == 398) chart(client).keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_HOME, 0, 0);
        if (tick > 408 && chart(client).artworkReady()) {
            screenshot(client, "21-tesouro.png");
            return true;
        }
        if (tick == 350 || tick > 600) throw new IllegalStateException("The mounted or treasure chart did not load");
        return false;
    }

    private static int prepareLargeMount(ServerPlayer player) {
        var level = player.serverLevel();
        var layout = new Layout(18, 12);
        var fixture = prepareScale(player, layout);
        var map = MapLibrary.in(level).get(fixture.chart());
        var anchor = deck.north(28);
        for (int z = -3; z < layout.height() + 3; z++) {
            for (int x = -3; x < layout.width() + 3; x++) {
                level.setBlockAndUpdate(anchor.offset(x, 0, z), Blocks.SPRUCE_SLAB.defaultBlockState());
            }
        }
        var surface = ChartSurface.find(level, anchor, Direction.UP, Direction.NORTH, layout.width(), layout.height());
        var mounted = mount(level, map, surface);
        player.getInventory().setItem(player.getInventory().selected, ItemStack.EMPTY);
        player.getAbilities().mayfly = true;
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
        var center = mounted.position().add(layout.width() / 2.0, 0, layout.height() / 2.0);
        player.teleportTo(center.x, center.y + 16, center.z - 3);
        player.lookAt(EntityAnchorArgument.Anchor.EYES, center);
        return mounted.getId();
    }

    private static ScaleFixture prepareScale(ServerPlayer player, Layout layout) {
        int width = layout.width() * MapDocument.CELLS_PER_PAPER_BLOCK;
        int depth = layout.height() * MapDocument.CELLS_PER_PAPER_BLOCK;
        int centerX = Math.floorDiv(player.getBlockX(), MapDocument.CELL_SIZE);
        int centerZ = Math.floorDiv(player.getBlockZ(), MapDocument.CELL_SIZE);
        int left = centerX - width / 2, top = centerZ - depth / 2;
        var level = player.serverLevel();
        var map = new MapDocument(UUID.randomUUID(), player.getUUID(), PirateMaps.dimension(level),
                new MapDocument.Bounds(left, top, left + width, top + depth));
        var sea = new MapDocument.Terrain("minecraft:ocean", "water", 62);
        var sand = new MapDocument.Terrain("minecraft:beach", "sand", 65);
        var grass = new MapDocument.Terrain("minecraft:plains", "plain", 74);
        var forest = new MapDocument.Terrain("minecraft:taiga", "taiga", 89);
        var cliffs = new MapDocument.Terrain("minecraft:jagged_peaks", "mountain", 132);
        int stride = layout.width() > 100 ? 32 : 1;
        var scatter = new java.util.Random(5219);
        for (int row = 0; row < depth; row += stride) {
            for (int column = 0; column < width; column += stride) {
                int sampleX = column + (stride == 1 ? 0 : scatter.nextInt(stride - 4));
                int sampleZ = row + (stride == 1 ? 0 : scatter.nextInt(stride - 4));
                double x = (sampleX + 0.5) / width;
                double z = (sampleZ + 0.5) / depth;
                double coast = Math.min(ellipse(x - 0.35, z - 0.4, 0.29, 0.33),
                        ellipse(x - 0.76, z - 0.72, 0.14, 0.17));
                coast += 0.09 * Math.sin(column * 0.42) * Math.sin(row * 0.37);
                var terrain = coast > 1 ? sea : coast > 0.88 ? sand : coast < 0.33 && z < 0.46 ? cliffs
                        : x + Math.sin(row * 0.25) * 0.12 > 0.37 ? forest : grass;
                if (ellipse(x - 0.5, z - 0.5, 0.55, 0.59) < 1 + 0.12 * Math.cos(row * 0.32)) {
                    int sampleSize = stride == 1 ? 1 : coast < 1 ? 4 : 2;
                    for (int dz = 0; dz < sampleSize; dz++) {
                        for (int dx = 0; dx < sampleSize; dx++) {
                            map.terrain.put(new MapDocument.Cell(left + sampleX + dx, top + sampleZ + dz, MapDocument.SURFACE), terrain);
                        }
                    }
                }
            }
        }
        var harbor = new PaperShape.Point(left + width * 0.24, top + depth * 0.57);
        var cove = new PaperShape.Point(left + width * 0.76, top + depth * 0.65);
        note(map, ChartNotes.PIN, 14, "Porto da Vigia", List.of(harbor));
        note(map, ChartNotes.PIN, 12, "Enseada", List.of(cove));
        note(map, ChartNotes.BRUSH, 15, "", List.of(harbor, new PaperShape.Point(left + width * 0.45, top + depth * 0.79), cove));
        map.addLandmark("structure", "pirate_visual:port", new BlockPos((int) (harbor.x() * 16), 65, (int) (harbor.z() * 16)), MapDocument.SURFACE);
        MapLibrary.in(level).add(map);
        var stack = new ItemStack(PirateMaps.CHART.get());
        PirateMaps.assignId(stack, map.id);
        player.getInventory().setItem(player.getInventory().selected, stack);
        var library = new MapLibrary();
        library.add(map);
        try {
            var buffer = new java.io.ByteArrayOutputStream();
            net.minecraft.nbt.NbtIo.writeCompressed(library.save(new net.minecraft.nbt.CompoundTag(), level.registryAccess()), buffer);
            return new ScaleFixture(map.id, buffer.size());
        } catch (java.io.IOException error) {
            throw new java.io.UncheckedIOException(error);
        }
    }

    private record Layout(int width, int height) {}

    private record ScaleFixture(UUID chart, int savedBytes) {}

    private static void checkPalette(Minecraft client, net.minecraft.server.MinecraftServer server) {
        int x = Math.floorDiv(client.player.getBlockX(), ChartArtwork.SECTION * MapDocument.CELL_SIZE);
        int z = Math.floorDiv(client.player.getBlockZ(), ChartArtwork.SECTION * MapDocument.CELL_SIZE);
        var section = ClientChartArtwork.get(document.id, 0, x, z, 0, 0);
        if (section == null) throw new IllegalStateException("Missing texture for the palette test");
        var displayed = (net.minecraft.client.renderer.texture.DynamicTexture) client.getTextureManager().getTexture(section.location());
        byte[] canonical = server.submit(() -> ChartArtwork.section(document, x, z)).join();
        int changed = 0;
        try (var source = com.mojang.blaze3d.platform.NativeImage.read(new java.io.ByteArrayInputStream(canonical))) {
            for (int row = 0; row < source.getHeight(); row++) {
                for (int col = 0; col < source.getWidth(); col++) {
                    if (source.getPixelRGBA(col, row) != displayed.getPixels().getPixelRGBA(col, row)) changed++;
                }
            }
        } catch (java.io.IOException error) {
            throw new java.io.UncheckedIOException(error);
        }
        if (changed < 1000) throw new IllegalStateException("The test palette did not recolor the shared artwork texture");
        LogUtils.getLogger().info("Pirate Maps resource-pack palette changed {} pixels of the shared artwork texture", changed);
    }

    private static ChartScreen chart(Minecraft client) {
        if (client.screen instanceof ChartScreen chart) return chart;
        throw new IllegalStateException("The normal chart key path did not open ChartScreen");
    }

    private static ChartCaseScreen caseScreen(Minecraft client) {
        if (client.screen instanceof ChartCaseScreen screen) return screen;
        throw new IllegalStateException("Right-click did not open the chart case");
    }

    private static void screenshot(Minecraft client, String name) {
        CAPTURES.take(client, RUN_ID + "-" + name);
    }

    private static void prepare(ServerPlayer player) {
        var level = player.serverLevel();
        var spawn = level.getSharedSpawnPos();
        deck = new BlockPos(spawn.getX(), Math.max(94, spawn.getY() + 8), spawn.getZ());
        var library = MapLibrary.in(level);
        for (var previous : level.getEntitiesOfClass(MountedChart.class, new AABB(deck).inflate(13),
                entity -> entity.getTags().contains("pirate_maps_visual_test"))) {
            var last = library.get(previous.chartId());
            if (last != null && last.positionShares.remove(player.getUUID())) library.setDirty();
            previous.discard();
        }
        for (int z = -5; z <= 4; z++) {
            for (int x = -5; x <= 12; x++) {
                level.setBlockAndUpdate(deck.offset(x, 0, z), Blocks.SPRUCE_SLAB.defaultBlockState());
            }
        }
        var wall = deck.offset(9, 3, 3);
        for (int y = -2; y <= 2; y++) {
            for (int x = -2; x <= 5; x++) level.setBlockAndUpdate(wall.offset(-x, -y, 0), Blocks.SPRUCE_PLANKS.defaultBlockState());
        }
        player.teleportTo(deck.getX() + 2.0, deck.getY() + 0.5, deck.getZ() + 3.5);
        player.lookAt(EntityAnchorArgument.Anchor.EYES, new Vec3(deck.getX() + 2.0, deck.getY() + 0.51, deck.getZ() + 0.8));
        level.setDayTime(6000);
        level.setWeatherParameters(6000, 0, false, false);
        int cx = Math.floorDiv(player.getBlockX(), MapDocument.CELL_SIZE);
        int cz = Math.floorDiv(player.getBlockZ(), MapDocument.CELL_SIZE);
        var map = new MapDocument(UUID.randomUUID(), player.getUUID(), PirateMaps.dimension(level),
                new MapDocument.Bounds(cx - 32, cz - 16, cx + 32, cz + 16));
        var cragKey = ResourceKey.create(Registries.BIOME, ResourceLocation.parse("biomeswevegone:crag_gardens"));
        var bayouKey = ResourceKey.create(Registries.BIOME, ResourceLocation.parse("regions_unexplored:bayou"));
        var biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        var crags = biomes.getHolder(cragKey);
        var bayou = biomes.getHolder(bayouKey);
        for (int z = -15; z <= 15; z++) {
            for (int x = -30; x <= 30; x++) {
                if (Math.abs(x) / 31.0 + Math.abs(z) / 48.0 > 0.96 + 0.09 * Math.sin(x * 0.39 + z * 0.81)) continue;
                if (z > 7 && z < 12 && x > -12 && x < -7) continue;
                double mainIsland = ellipse(x + 10, z + 2, 14, 9) + 0.24 * Math.sin(x * 0.64 + z * 0.21);
                double easternIsland = ellipse(x - 13, z - 3, 8.5, 8) + 0.3 * Math.sin(x * 0.53 - z * 0.63);
                double northernIsland = ellipse(x - 9, z + 8, 5, 2.6);
                double coast = Math.min(mainIsland, Math.min(easternIsland, northernIsland));
                boolean ridge = ellipse(x + 15, z + 2, 7, 4.5) < 1.2;
                boolean woodland = ellipse(x + 5, z + 2, 9, 6) < 1.1 || ellipse(x - 12, z - 1, 5, 5) < 1;
                String symbol = coast > 1.02 ? "water" : coast > 0.72 ? "sand"
                        : ridge ? "mountain" : woodland ? "forest" : "plain";
                String biome = switch (symbol) {
                    case "water" -> "minecraft:ocean";
                    case "sand" -> "minecraft:beach";
                    case "forest" -> x > 3 ? (z < 1 ? "biomeswevegone:jacaranda_jungle" : "minecraft:jungle")
                            : z < -3 ? "minecraft:taiga" : z < 0 ? "minecraft:birch_forest" : "minecraft:dark_forest";
                    case "mountain" -> "minecraft:jagged_peaks";
                    default -> x > 3 ? "minecraft:savanna" : "minecraft:plains";
                };
                if (coast < 0.7 && crags.isPresent() && ellipse(x - 15, z + 4, 4, 3) < 1) {
                    symbol = TerrainBiomes.symbol(crags.orElseThrow(), false);
                    biome = cragKey.location().toString();
                }
                if (coast < 0.92 && ellipse(x - 13, z - 6, 4, 2) < 1) {
                    symbol = "swamp";
                    biome = "minecraft:mangrove_swamp";
                }
                if (coast < 0.92 && bayou.isPresent() && ellipse(x + 14, z - 3, 5, 2.8) < 1) {
                    symbol = TerrainBiomes.symbol(bayou.orElseThrow(), false);
                    biome = bayouKey.location().toString();
                }
                map.terrain.put(new MapDocument.Cell(cx + x, cz + z, MapDocument.SURFACE), new MapDocument.Terrain(biome, symbol,
                        ridge && symbol.equals("mountain") ? 94 + (int) (69 * Math.max(0, 1 - ellipse(x + 15, z + 2, 7, 4.5))
                                + 9 * Math.sin(x * 0.83 + z)) : 64));
            }
        }
        isolated(map, cx - 30, cz + 12, "forest", "minecraft:taiga");
        isolated(map, cx - 28, cz + 14, "mountain", "minecraft:jagged_peaks");
        isolated(map, cx - 27, cz + 14, "mountain", "minecraft:jagged_peaks");
        isolated(map, cx + 29, cz - 13, "water", "minecraft:ocean");
        note(map, ChartNotes.QUILL, 15, "Baía dos Açores", List.of(new PaperShape.Point(cx + 1, cz - 4.5)));
        note(map, ChartNotes.PIN, 14, "Porto da Caveira", List.of(new PaperShape.Point(cx - 1.1, cz + 0.6)));
        note(map, ChartNotes.BRUSH, 12, "", List.of(new PaperShape.Point(cx - 1, cz + 0.6), new PaperShape.Point(cx + 2, cz + 2),
                new PaperShape.Point(cx + 5, cz + 2.2), new PaperShape.Point(cx + 7, cz + 1.3)));
        map.addLandmark("structure", "pirate_visual:coastal_fort", new BlockPos((cx + 5) * 16, 64, (cz - 3) * 16), MapDocument.SURFACE);
        map.addLandmark("structure", "pirate_visual:village", new BlockPos((cx - 3) * 16, 64, (cz + 2) * 16), MapDocument.SURFACE);
        library.add(map);
        document = map;
        mount(level, map, ChartSurface.find(level, deck, Direction.UP, Direction.NORTH, 4, 2));
        wallChart = mount(level, map, ChartSurface.find(level, wall, Direction.NORTH, Direction.NORTH, 4, 2)).getId();

        var stack = new ItemStack(PirateMaps.CHART.get());
        PirateMaps.assignId(stack, map.id);
        player.getInventory().setItem(player.getInventory().selected, stack);
        player.getInventory().setItem(10, new ItemStack(PirateMaps.MAP_BRUSH.get()));
        player.getInventory().setItem(11, new ItemStack(net.minecraft.world.item.Items.BLACK_DYE, 16));
    }

    private static double ellipse(double x, double z, double radiusX, double radiusZ) {
        return x * x / (radiusX * radiusX) + z * z / (radiusZ * radiusZ);
    }

    private static void isolated(MapDocument map, int x, int z, String kind, String biome) {
        map.terrain.put(new MapDocument.Cell(x, z, MapDocument.SURFACE), new MapDocument.Terrain(biome, kind, 64));
    }

    private static void prepareJoin(ServerPlayer player) {
        var level = player.serverLevel();
        joinTable = deck.offset(-3, 1, -1);
        level.setBlockAndUpdate(joinTable, Blocks.CARTOGRAPHY_TABLE.defaultBlockState());
        player.teleportTo(joinTable.getX() + 0.5, deck.getY() + 0.5, joinTable.getZ() - 1.7);
        var inventory = player.getInventory();
        var base = new ItemStack(PirateMaps.CHART.get());
        PirateMaps.assignId(base, document.id);
        inventory.setItem(inventory.selected, base);
        inventory.setItem(inventory.getContainerSize() - 1, ItemStack.EMPTY);
        inventory.setItem(12, new ItemStack(net.minecraft.world.item.Items.SLIME_BALL, 4));
        inventory.setItem(13, new ItemStack(net.minecraft.world.item.Items.SHEARS));
        chartsBeforeCut = new HashSet<>();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            var id = PirateMaps.mapId(inventory.getItem(i));
            if (id != null) chartsBeforeCut.add(id);
        }
    }

    private static void equipCutout(ServerPlayer player) {
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            var stack = inventory.getItem(i);
            var id = PirateMaps.mapId(stack);
            if (id == null || chartsBeforeCut.contains(id)) continue;
            var fragment = MapLibrary.in(player.serverLevel()).get(id);
            if (fragment == null || !document.canJoin(fragment)) break;
            for (var contour : fragment.sheet().contours()) {
                var last = contour.getLast();
                for (var point : contour) {
                    if ((point.x() != last.x() && point.z() != last.z()) || point.x() != Math.rint(point.x()) || point.z() != Math.rint(point.z())) {
                        throw new IllegalStateException("The client cut produced an edge that does not follow whole cells");
                    }
                    last = point;
                }
            }
            cutout = id;
            inventory.setItem(i, ItemStack.EMPTY);
            inventory.setItem(inventory.getContainerSize() - 1, stack);
            return;
        }
        throw new IllegalStateException("The client did not make a joinable chart fragment");
    }

    private static void prepareCase(ServerPlayer player) {
        var inventory = player.getInventory();
        int selected = inventory.selected;
        inventory.setItem((selected + 1) % 9, inventory.getItem(selected));
        var copy = document.copyTerrain(player.getUUID(), document.paper);
        MapLibrary.in(player.serverLevel()).add(copy);
        storedCopy = copy.id;
        var copiedChart = new ItemStack(PirateMaps.CHART.get());
        PirateMaps.assignId(copiedChart, copy.id);
        copiedChart.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("Baía dos Açores"));
        inventory.setItem((selected + 2) % 9, copiedChart);
        inventory.setItem(selected, new ItemStack(PirateMaps.CHART_CASE.get()));
        player.inventoryMenu.broadcastChanges();
    }

    private static MountedChart mount(net.minecraft.server.level.ServerLevel level, MapDocument map, ChartSurface geometry) {
        var entity = PirateMaps.MOUNTED_CHART.get().create(level);
        if (geometry == null || entity == null) throw new IllegalStateException("Test deck did not support the chart");
        entity.addTag("pirate_maps_visual_test");
        entity.mount(map, geometry);
        if (!level.addFreshEntity(entity)) throw new IllegalStateException("Test chart did not mount");
        return entity;
    }

    private static void note(MapDocument map, int tool, int color, String content, List<PaperShape.Point> points) {
        map.notes.put(new ChartNotes.Note(UUID.randomUUID(), map.ownership.owner, tool, MapDocument.SURFACE, color,
                content, points.getFirst(), ChartNotes.paint(tool, 1, content, points).intersect(map.sheet())));
    }
}
