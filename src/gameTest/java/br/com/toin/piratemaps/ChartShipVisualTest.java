package br.com.toin.piratemaps;

import com.mojang.logging.LogUtils;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.joml.Vector3d;
import org.joml.Vector3dc;

@EventBusSubscriber(modid = PirateMaps.ID, value = Dist.CLIENT)
final class ChartShipVisualTest {
    private static final boolean ENABLED = Boolean.getBoolean("pirate_maps.ship_qa");
    private static final ClientTestCaptures CAPTURES = new ClientTestCaptures();
    private static final String RUN_ID = LocalDateTime.now().format(DateTimeFormatter.ofPattern("uuuuMMdd-HHmmss"));
    private static Ship fixture;
    private static int ticks;
    private static int artworkReadyTick;
    private static int movementTick;
    private static int clickTick;
    private static boolean handled;
    private static boolean done;

    @SubscribeEvent
    static void tick(ClientTickEvent.Post event) {
        if (!ENABLED || done) return;
        var client = Minecraft.getInstance();
        var server = client.getSingleplayerServer();
        if (server == null || client.player == null) return;
        try {
            drive(client, server);
        } catch (RuntimeException failure) {
            done = true;
            try {
                CAPTURES.take(client, RUN_ID + "-falha-navio.png");
                CAPTURES.await();
            } finally {
                client.stop();
            }
            throw failure;
        }
    }

    private static void drive(Minecraft client, MinecraftServer server) {
        int tick = ++ticks;
        UUID playerId = client.player.getUUID();
        if (tick == 24) {
            if (!ModList.get().isLoaded("sable") || !ModList.get().isLoaded("aeronautics")) {
                throw new IllegalStateException("Ship visual QA needs Sable and Create Aeronautics");
            }
            client.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
            fixture = server.submit(() -> prepare(server.getPlayerList().getPlayer(playerId))).join();
        }
        if (fixture == null) return;
        if (tick > 450) throw new IllegalStateException("Timed out while verifying the moving ship's chart");
        var entity = client.level.getEntity(fixture.chart().getId());
        if (!(entity instanceof MountedChart mounted) || mounted.artwork() == null) return;

        if (movementTick == 0 && tick >= 65 && client.screen == null && artworkReady(client, mounted.artwork())) {
            if (artworkReadyTick == 0) artworkReadyTick = tick;
            if (tick - artworkReadyTick < 4) return;
            client.getToasts().clear();
            CAPTURES.take(client, RUN_ID + "-carta-a-bordo.png");
            server.submit(fixture::startMoving).join();
            movementTick = tick;
            return;
        }

        if (movementTick == 0 || tick - movementTick < 5) return;
        if (clickTick == 0) {
            var center = mounted.getBoundingBox().getCenter();
            client.player.lookAt(EntityAnchorArgument.Anchor.EYES, SableCharts.toWorld(client.level, center));
            client.gameRenderer.pick(1.0F);
            if (client.hitResult instanceof EntityHitResult hit && hit.getEntity() == mounted) {
                server.submit(() -> fixture.logTarget(server.getPlayerList().getPlayer(playerId))).join();
                CAPTURES.take(client, RUN_ID + "-mira-no-navio-em-movimento.png");
                useCrosshairTarget(client);
                clickTick = tick;
            } else if (tick - movementTick >= 19) {
                throw new IllegalStateException("The vanilla crosshair did not pick the moving chart: " + client.hitResult);
            }
            return;
        }

        if (client.screen instanceof ChartScreen chart) {
            if (!handled) {
                server.submit(() -> fixture.verifyClick(server.getPlayerList().getPlayer(playerId))).join();
                handled = true;
            }
            if (chart.artworkReady()) {
                CAPTURES.take(client, RUN_ID + "-carta-do-navio-aberta.png");
                CAPTURES.await();
                server.submit(fixture::cleanup).join();
                done = true;
                LogUtils.getLogger().info("Pirate Maps ship visual QA PASS: real crosshair hit and right click opened the original chart during translation and yaw");
                client.stop();
            }
        } else if (tick - clickTick >= 80) {
            throw new IllegalStateException("Right click hit the chart but the server did not open it");
        }
    }

    private static void useCrosshairTarget(Minecraft client) {
        try {
            var rightClick = Minecraft.class.getDeclaredMethod("startUseItem");
            rightClick.setAccessible(true);
            rightClick.invoke(client);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Could not call the normal Minecraft right-click handler", failure);
        }
    }

    private static boolean artworkReady(Minecraft client, MountedChart.Artwork artwork) {
        var window = ChartTile.fit(artwork.bounds(), 64);
        for (int z = window.top(); z <= window.bottom(); z++) {
            for (int x = window.left(); x <= window.right(); x++) {
                var texture = ClientChartArtwork.location(artwork.id(), new ChartTile(x, z, window.level()));
                if (!(client.getTextureManager().getTexture(texture, null)
                        instanceof net.minecraft.client.renderer.texture.DynamicTexture)) return false;
            }
        }
        return true;
    }

    private static Ship prepare(ServerPlayer player) {
        var level = player.serverLevel();
        var spawn = level.getSharedSpawnPos();
        var start = new BlockPos(spawn.getX(), Math.max(103, spawn.getY() + 24), spawn.getZ());
        try {
            Class<?> physicsType = Class.forName("dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem");
            Object physics = physicsType.getMethod("require", Level.class).invoke(null, level);
            var pause = physicsType.getMethod("setPaused", boolean.class);
            pause.invoke(physics, true);

            var deck = new ArrayList<BlockPos>();
            for (int z = -2; z <= 2; z++) {
                int trim = Math.abs(z) == 2 ? 1 : 0;
                for (int x = -2 + trim; x <= 3 - trim; x++) {
                    var block = start.offset(x, 0, z);
                    deck.add(block);
                    level.setBlockAndUpdate(block, Blocks.SPRUCE_PLANKS.defaultBlockState());
                }
            }
            var mast = start.offset(2, 1, 1);
            for (int y = 0; y < 3; y++) {
                deck.add(mast.above(y));
                level.setBlockAndUpdate(mast.above(y), Blocks.STRIPPED_SPRUCE_LOG.defaultBlockState());
            }
            var map = chartDocument(player, start);
            var geometry = ChartSurface.find(level, start, Direction.UP, Direction.NORTH, 2, 1);
            if (geometry == null || !ChartMounts.placeParts(level, map, geometry)) {
                throw new IllegalStateException("The deck did not support the chart");
            }
            var hull = SableChartGameTests.assemble(level, start, deck);
            var parts = ChartMounts.parts(level, map.placement);
            if (hull == null || parts.isEmpty() || parts.stream().anyMatch(part -> SableCharts.containing(level, part.position()) != hull)) {
                throw new IllegalStateException("The existing chart did not move into the assembled hull");
            }
            var chart = parts.getFirst();
            Class<?> hullType = Class.forName("dev.ryanhcode.sable.sublevel.ServerSubLevel");
            Object body = physicsType.getMethod("getPhysicsHandle", hullType).invoke(physics, hull);
            var impulse = body.getClass().getMethod("addLinearAndAngularVelocity", Vector3dc.class, Vector3dc.class);

            player.setGameMode(GameType.CREATIVE);
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
            player.getInventory().setItem(player.getInventory().selected, ItemStack.EMPTY);
            player.getInventory().offhand.set(0, ItemStack.EMPTY);
            level.setDayTime(6000);
            level.setWeatherParameters(6000, 0, false, false);
            Vec3 center = SableCharts.toWorld(level, chart.getBoundingBox().getCenter());
            player.teleportTo(center.x - 0.3, center.y + 1.55, center.z - 2.1);
            player.lookAt(EntityAnchorArgument.Anchor.EYES, center);
            return new Ship(level, map.id, chart, hull, body, physics, pause, impulse, center, worldRight(level, chart));
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Could not prepare the Sable physics test", failure);
        }
    }

    private static MapDocument chartDocument(ServerPlayer player, BlockPos start) {
        var map = MapDocument.create(player.getUUID(), PirateMaps.dimension(player.level()), start.getX(), start.getZ());
        map.expandTo(map.paper.expand(0, 0, 1, 0));
        var sea = new MapDocument.Terrain("minecraft:warm_ocean", "water", 62);
        var forest = new MapDocument.Terrain("minecraft:forest", "forest", 74);
        var sand = new MapDocument.Terrain("minecraft:beach", "sand", 64);
        for (int z = 1; z < 15; z++) {
            for (int x = 1; x < 31; x++) {
                double coast = Math.hypot((x - 12.0) / 9, (z - 8.0) / 5) + Math.sin((x + z) * 0.65) * 0.09;
                var terrain = coast < 0.87 ? forest : coast < 1.13 ? sand : sea;
                map.terrain.put(new MapDocument.Cell(map.paper.minX() + x, map.paper.minZ() + z, MapDocument.SURFACE), terrain);
            }
        }
        var harbor = new PaperShape.Point(map.paper.minX() + 13, map.paper.minZ() + 10);
        var pin = ChartNotes.paint(ChartNotes.PIN, 0, "Porto da Vigia", List.of(harbor));
        map.notes.put(new ChartNotes.Note(UUID.randomUUID(), player.getUUID(), ChartNotes.PIN, MapDocument.SURFACE, 14,
                "Porto da Vigia", harbor, pin));
        MapLibrary.in(player.serverLevel()).add(map);
        return map;
    }

    private static Vec3 worldRight(Level level, MountedChart chart) {
        return SableCharts.toWorld(level, chart.position().add(chart.right().getStepX(), 0, chart.right().getStepZ()))
                .subtract(SableCharts.toWorld(level, chart.position()));
    }

    private record Ship(net.minecraft.server.level.ServerLevel level, UUID document, MountedChart chart, Object hull,
                        Object body, Object physics, java.lang.reflect.Method pause, java.lang.reflect.Method impulse,
                        Vec3 initialCenter, Vec3 initialRight) {
        void startMoving() {
            try {
                impulse.invoke(body, new Vector3d(1.1, 0, 0), new Vector3d(0, 0.8, 0));
                pause.invoke(physics, false);
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException("Could not start the fixture's movement", failure);
            }
        }

        void verifyClick(ServerPlayer player) {
            var center = SableCharts.toWorld(level, chart.getBoundingBox().getCenter());
            double translation = Math.hypot(center.x - initialCenter.x, center.z - initialCenter.z);
            double turn = worldRight(level, chart).distanceTo(initialRight);
            if (translation < 0.05 || turn < 0.025) {
                throw new IllegalStateException("The ship was not translating and turning: " + translation + ", " + turn);
            }
            if (MapNetwork.hasChart(player, document) || ChartMounts.nearbyChart(player, document) != chart) {
                throw new IllegalStateException("The server did not open the mounted chart through its physical access");
            }
            try {
                pause.invoke(physics, true);
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException("Could not hold the ship in place for the screenshot", failure);
            }
            LogUtils.getLogger().info("Pirate Maps moving chart clicked after {} blocks of translation and {} change in its right axis",
                    translation, turn);
        }

        void logTarget(ServerPlayer player) {
            LogUtils.getLogger().info("Pirate Maps ship click probe: indexed={}, plot={}, inside border={}, vanilla reach={}, paper reach={}",
                    level.getEntity(chart.getId()) == chart, chart.blockPosition(), level.getWorldBorder().isWithinBounds(chart.blockPosition()),
                    player.canInteractWithEntity(chart.getBoundingBox(), 1), ChartMounts.withinDistance(player, chart, 6));
        }

        void cleanup() {
            chart.discard();
            try {
                SableChartGameTests.removeHull(level, hull, "REMOVED");
                pause.invoke(physics, false);
            } catch (Throwable failure) {
                throw new IllegalStateException("Could not remove the disposable ship", failure);
            }
        }
    }
}
