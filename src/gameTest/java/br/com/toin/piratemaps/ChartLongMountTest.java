package br.com.toin.piratemaps;

import com.mojang.logging.LogUtils;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

@EventBusSubscriber(modid = PirateMaps.ID, value = Dist.CLIENT)
final class ChartLongMountTest {
    private static final boolean ENABLED = Boolean.getBoolean("pirate_maps.long_mount_qa");
    private static final int WIDTH = 208;
    private static final int HEIGHT = 4;
    private static final BlockPos ANCHOR = new BlockPos(8192, 160, 8192);
    private static final String FIXTURE_TAG = "pirate_maps_long_mount_qa_chart";
    private static final String RUN_ID = LocalDateTime.now().format(DateTimeFormatter.ofPattern("uuuuMMdd-HHmmss"));
    private static final ClientTestCaptures CAPTURES = new ClientTestCaptures();
    private static Fixture fixture;
    private static int startTicks;
    private static int ticks;
    private static int placedTick;
    private static int clickTick;
    private static int artReadyTick;
    private static int attackReadyTick;
    private static int recoveredTick;
    private static boolean done;

    @SubscribeEvent
    static void tick(ClientTickEvent.Post event) {
        if (!ENABLED || done) return;
        var client = Minecraft.getInstance();
        var server = client.getSingleplayerServer();
        try {
            if (server == null || client.player == null) {
                if (++startTicks > 800) throw new IllegalStateException("The disposable long chart world did not open");
                return;
            }
            UUID playerId = client.player.getUUID();
            if (++ticks == 15) {
                client.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
                boolean reopening = server.submit(() -> {
                    var player = server.getPlayerList().getPlayer(playerId);
                    if (player.getPersistentData().hasUUID(FIXTURE_TAG)) return true;
                    player.setGameMode(GameType.CREATIVE);
                    player.getAbilities().flying = true;
                    player.onUpdateAbilities();
                    player.teleportTo(ANCHOR.getX() + WIDTH / 2.0, ANCHOR.getY() + 5, ANCHOR.getZ() + 0.5);
                    return false;
                }).join();
                if (!reopening) client.options.renderDistance().set(10);
            }
            if (fixture == null && ticks > 30) {
                fixture = server.submit(() -> prepare(server.getPlayerList().getPlayer(playerId))).join();
                if (fixture != null) {
                    placedTick = ticks;
                    client.options.renderDistance().set(6);
                }
            }
            if (fixture == null) {
                if (ticks > 1200) throw new IllegalStateException("The player's view did not load the platform chunks");
                return;
            }
            if (ticks < placedTick + 85) return;
            if (recoveredTick > 0) {
                if (ticks < recoveredTick + 30) return;
                boolean stalePartsGone = server.submit(() -> {
                    var level = server.getPlayerList().getPlayer(playerId).serverLevel();
                    return level.isPositionEntityTicking(ANCHOR)
                            && level.getEntitiesOfClass(MountedChart.class, new net.minecraft.world.phys.AABB(ANCHOR).inflate(18),
                            chart -> fixture.chart.equals(chart.chartId())).isEmpty();
                }).join();
                if (!stalePartsGone) {
                    if (ticks > recoveredTick + 220) throw new IllegalStateException("The old origin did not reload without the recovered chart");
                    return;
                }
                finish(client, "recovered exactly one chart from the far end and verified the old origin stayed clear");
            } else if (clickTick == 0) {
                client.player.lookAt(EntityAnchorArgument.Anchor.EYES, fixture.target);
                client.gameRenderer.pick(1);
                boolean anchorOutsideView = server.submit(() -> {
                    var player = server.getPlayerList().getPlayer(playerId);
                    var anchor = new ChunkPos(fixture.anchor);
                    return !player.getChunkTrackingView().contains(anchor.x, anchor.z)
                            && !player.serverLevel().hasChunkAt(fixture.anchor);
                }).join();
                if (anchorOutsideView && client.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof MountedChart chart
                        && chart.artwork() != null && chart.artwork().id().equals(fixture.chart)) {
                    if (!artworkReady(client, chart)) {
                        if (ticks > placedTick + 480) throw new IllegalStateException("The far end was clickable before its artwork finished loading");
                        return;
                    }
                    if (artReadyTick == 0) artReadyTick = ticks;
                    if (ticks - artReadyTick < 4) return;
                    client.getToasts().clear();
                    CAPTURES.take(client, RUN_ID + "-ponta-distante.png");
                    click(client, "startUseItem");
                    clickTick = ticks;
                } else if (ticks > placedTick + 480) {
                    throw new IllegalStateException("The real crosshair missed the far end of the mounted chart; origin chunk unloaded: "
                            + anchorOutsideView + "; hit: " + client.hitResult);
                }
            } else if (attackReadyTick > 0 && recoveredTick == 0) {
                if (ticks < attackReadyTick) return;
                client.player.lookAt(EntityAnchorArgument.Anchor.EYES, fixture.target);
                client.gameRenderer.pick(1);
                if (!(client.hitResult instanceof EntityHitResult hit) || !(hit.getEntity() instanceof MountedChart mount)
                        || mount.artwork() == null || !fixture.chart.equals(mount.artwork().id())) {
                    throw new IllegalStateException("The normal left click did not target the reloaded chart");
                }
                click(client, "startAttack");
                recoveredTick = -ticks;
            } else if (client.screen instanceof ChartScreen screen && screen.artworkReady()) {
                boolean openedOriginal = server.submit(() -> ChartMounts.nearbyChart(server.getPlayerList().getPlayer(playerId), fixture.chart) != null).join();
                if (!openedOriginal) throw new IllegalStateException("The far end did not open the original chart document");
                CAPTURES.take(client, RUN_ID + "-carta-original.png");
                if (!fixture.reopened) {
                    finish(client, "clicked the far end with the origin chunk unloaded; saving the mounted sheet for a fresh process");
                    return;
                }
                LogUtils.getLogger().info("Pirate Maps reopened the same chart document after a full client and server restart");
                screen.onClose();
                attackReadyTick = ticks + 4;
            } else if (recoveredTick < 0 && ticks >= -recoveredTick + 6) {
                server.submit(() -> verifyRecovery(server.getPlayerList().getPlayer(playerId))).join();
                recoveredTick = ticks;
            } else if (ticks > clickTick + 250) throw new IllegalStateException("The clicked chart artwork did not open");
        } catch (ReflectiveOperationException | RuntimeException failure) {
            done = true;
            try {
                CAPTURES.take(client, RUN_ID + "-falha-ponta-distante.png");
                CAPTURES.await();
            } finally {
                client.stop();
            }
            throw new IllegalStateException("Long mounted chart test failed", failure);
        }
    }

    private static void click(Minecraft client, String method) throws ReflectiveOperationException {
        var click = Minecraft.class.getDeclaredMethod(method);
        click.setAccessible(true);
        click.invoke(client);
    }

    private static boolean artworkReady(Minecraft client, MountedChart entity) {
        var art = entity.artwork();
        var part = entity.part();
        int cells = MapDocument.CELLS_PER_PAPER_BLOCK;
        var bounds = new MapDocument.Bounds(art.bounds().minX() + part.left() * cells, art.bounds().minZ() + part.top() * cells,
                art.bounds().minX() + (part.left() + part.width()) * cells, art.bounds().minZ() + (part.top() + part.height()) * cells);
        var window = ChartTile.atLevel(bounds, ChartTile.fit(art.bounds(), 64).level());
        for (int z = window.top(); z <= window.bottom(); z++) for (int x = window.left(); x <= window.right(); x++) {
            var texture = ClientChartArtwork.location(art.id(), new ChartTile(x, z, window.level()));
            if (!(client.getTextureManager().getTexture(texture, null) instanceof DynamicTexture)) return false;
        }
        return true;
    }

    private static void finish(Minecraft client, String result) {
        CAPTURES.await();
        LogUtils.getLogger().info("Pirate Maps long mount QA PASS for {}x{} blocks: {}", WIDTH, HEIGHT, result);
        done = true;
        client.stop();
    }

    private static void verifyRecovery(ServerPlayer player) {
        var level = player.serverLevel();
        var area = player.getBoundingBox().inflate(20);
        var map = MapLibrary.in(level).get(fixture.chart);
        var drops = level.getEntitiesOfClass(ItemEntity.class, area, item -> fixture.chart.equals(PirateMaps.mapId(item.getItem())));
        if (map == null || map.placement != null || drops.size() != 1 || drops.getFirst().getItem().getCount() != 1) {
            throw new IllegalStateException("Recovery did not produce exactly one original item. Placement active: "
                    + (map != null && map.placement != null) + "; drops: " + drops.size());
        }
        if (!level.getEntitiesOfClass(MountedChart.class, area, chart -> fixture.chart.equals(chart.chartId())).isEmpty()) {
            throw new IllegalStateException("Recovery left nearby chart parts active");
        }
        player.getPersistentData().remove(FIXTURE_TAG);
        player.teleportTo(ANCHOR.getX() + 0.5, ANCHOR.getY() + 3, ANCHOR.getZ() + 0.5);
    }

    private static Fixture prepare(ServerPlayer player) {
        var level = player.serverLevel();
        var anchor = ANCHOR;
        Vec3 far = Vec3.atCenterOf(anchor.offset(WIDTH - 3, 1, 1)).subtract(0, 0.49, 0);
        if (player.getPersistentData().hasUUID(FIXTURE_TAG)) {
            UUID id = player.getPersistentData().getUUID(FIXTURE_TAG);
            var saved = MapLibrary.in(level).get(id);
            if (saved == null || saved.placement == null) throw new IllegalStateException("The mount record was lost after saving");
            aimAtFarEnd(player, far);
            return new Fixture(anchor, id, far, true);
        }
        for (int x = 0; x < WIDTH; x += 16) {
            if (level.getChunkSource().getChunkNow((anchor.getX() + x) >> 4, anchor.getZ() >> 4) == null) return null;
        }
        for (int x = 0; x < WIDTH; x++) {
            for (int z = 0; z < HEIGHT; z++) {
                level.setBlock(anchor.offset(x, 0, z), Blocks.SPRUCE_PLANKS.defaultBlockState(), 3);
            }
        }
        player.setGameMode(GameType.CREATIVE);
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
        player.teleportTo(anchor.getX() + 0.5, anchor.getY() + 2.5, anchor.getZ() + 0.5);
        player.setYRot(180);
        player.setShiftKeyDown(true);
        var map = MapDocument.create(player.getUUID(), PirateMaps.dimension(level), anchor.getX(), anchor.getZ());
        map.expandTo(map.paper.expand(0, 0, WIDTH - 1, HEIGHT - 1));
        var sea = new MapDocument.Terrain("minecraft:warm_ocean", "water", 62);
        var forest = new MapDocument.Terrain("minecraft:forest", "taiga", 80);
        int middle = (map.paper.minX() + map.paper.maxX()) / 2;
        for (int x = map.paper.minX(); x < map.paper.maxX(); x++) {
            if (Math.abs(x - middle) > 96 && x >= map.paper.minX() + 64
                    && x < map.paper.maxX() - 18 * MapDocument.CELLS_PER_PAPER_BLOCK) continue;
            for (int z = 0; z < 64; z++) {
                map.terrain.put(new MapDocument.Cell(x, map.paper.minZ() + z, MapDocument.SURFACE),
                        z < 29 + 9 * Math.sin(x * 0.048) ? sea : forest);
            }
        }
        var trail = java.util.List.of(new PaperShape.Point(map.paper.maxX() - 81, map.paper.minZ() + 44),
                new PaperShape.Point(map.paper.maxX() - 41, map.paper.minZ() + 29),
                new PaperShape.Point(map.paper.maxX() - 15, map.paper.minZ() + 16));
        map.notes.put(new ChartNotes.Note(UUID.randomUUID(), player.getUUID(), ChartNotes.BRUSH, MapDocument.SURFACE, 14, "",
                trail.getFirst(), ChartNotes.paint(ChartNotes.BRUSH, 2, "", trail)));
        MapLibrary.in(level).add(map);
        var stack = new ItemStack(PirateMaps.CHART.get());
        PirateMaps.assignId(stack, map.id);
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        var hit = new BlockHitResult(Vec3.atCenterOf(anchor).add(0, 0.5, 0), Direction.UP, anchor, false);
        NeoForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND, anchor, hit));
        player.setShiftKeyDown(false);
        if (!stack.isEmpty()) throw new IllegalStateException("The sheet did not place on the deck");
        level.setDayTime(6000);
        player.getPersistentData().putUUID(FIXTURE_TAG, map.id);
        aimAtFarEnd(player, far);
        return new Fixture(anchor, map.id, far, false);
    }

    private static void aimAtFarEnd(ServerPlayer player, Vec3 far) {
        player.teleportTo(far.x, far.y + 1.85, far.z - 2);
        player.lookAt(EntityAnchorArgument.Anchor.EYES, far);
    }

    private record Fixture(BlockPos anchor, UUID chart, Vec3 target, boolean reopened) {}
}
