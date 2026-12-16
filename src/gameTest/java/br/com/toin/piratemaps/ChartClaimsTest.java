package br.com.toin.piratemaps;

import com.mojang.logging.LogUtils;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

@EventBusSubscriber(modid = PirateMaps.ID, value = Dist.CLIENT)
final class ChartClaimsTest {
    private static final boolean ENABLED = Boolean.getBoolean("pirate_maps.claims_qa");
    private static int ticks;

    @SubscribeEvent
    static void tick(ClientTickEvent.Post event) {
        if (!ENABLED) return;
        var client = Minecraft.getInstance();
        var server = client.getSingleplayerServer();
        if (server == null || client.player == null || ++ticks != 24) return;
        UUID id = client.player.getUUID();
        try {
            server.submit(() -> {
                try {
                    checkTerritory(server.getPlayerList().getPlayer(id));
                } catch (ReflectiveOperationException failure) {
                    throw new IllegalStateException("Could not set up Open Parties and Claims test", failure);
                }
            }).join();
            LogUtils.getLogger().info("Pirate Maps claims QA PASS: placement, attack and support break respect the whole footprint");
        } finally {
            client.stop();
        }
    }

    private static void checkTerritory(ServerPlayer cartographer) throws ReflectiveOperationException {
        var level = cartographer.serverLevel();
        var origin = cartographer.blockPosition().atY(170);
        var anchor = new BlockPos(origin.getX() | 15, origin.getY(), origin.getZ());
        var other = anchor.east();
        level.getChunkAt(other);
        level.setBlockAndUpdate(anchor, Blocks.SPRUCE_PLANKS.defaultBlockState());
        level.setBlockAndUpdate(other, Blocks.SPRUCE_PLANKS.defaultBlockState());
        cartographer.setPos(Vec3.atBottomCenterOf(anchor.above()));
        cartographer.setYRot(180);
        cartographer.setShiftKeyDown(true);
        var map = MapDocument.create(cartographer.getUUID(), PirateMaps.dimension(level), anchor.getX(), anchor.getZ());
        map.expandTo(map.paper.expand(0, 0, 1, 0));
        MapLibrary.in(level).add(map);
        var stack = new ItemStack(PirateMaps.CHART.get());
        PirateMaps.assignId(stack, map.id);
        cartographer.setItemInHand(InteractionHand.MAIN_HAND, stack);
        var surface = ChartSurface.find(level, anchor, Direction.UP, cartographer.getDirection(), 2, 1);
        require(surface != null && surface.supportAt(1, 0).equals(other), "The paper must cross the chunk boundary");

        Class<?> serverApi = Class.forName("xaero.pac.common.server.api.OpenPACServerAPI");
        Object api = serverApi.getMethod("get", MinecraftServer.class).invoke(null, level.getServer());
        var getter = serverApi.getMethod("getServerClaimsManager");
        Object claims = getter.invoke(api);
        var claim = getter.getReturnType().getMethod("claim", ResourceLocation.class, UUID.class, int.class, int.class, int.class, boolean.class);
        var unclaim = getter.getReturnType().getMethod("unclaim", ResourceLocation.class, int.class, int.class);
        var dimension = level.dimension().location();
        int chunkX = other.getX() >> 4;
        int chunkZ = other.getZ() >> 4;
        try {
            require(claim.invoke(claims, dimension, UUID.randomUUID(), 0, chunkX, chunkZ, false) != null,
                    "Open Parties and Claims registered the far chunk");
            click(cartographer, anchor);
            require(stack.getCount() == 1 && level.getEntitiesOfClass(MountedChart.class, surface.bounds()).isEmpty(),
                    "Clicking the wilderness side cannot place paper over someone else's claim");
            unclaim.invoke(claims, dimension, chunkX, chunkZ);
            click(cartographer, anchor);
            var charts = level.getEntitiesOfClass(MountedChart.class, surface.bounds());
            require(stack.isEmpty() && charts.size() == 2 && charts.stream().allMatch(chart -> map.id.equals(chart.chartId())),
                    "The unclaimed footprint tracks each half of the same chart");
            var chart = charts.getFirst();
            claim.invoke(claims, dimension, UUID.randomUUID(), 0, chunkX, chunkZ, false);
            var attack = cartographer.damageSources().playerAttack(cartographer);
            require(!chart.hurt(attack, 1) && chart.isAlive(), "Owning the chart cannot bypass the claim covering its far side");
            var support = new BlockEvent.BreakEvent(level, anchor, level.getBlockState(anchor), cartographer);
            NeoForge.EVENT_BUS.post(support);
            require(support.isCanceled(), "The wilderness support cannot be used to detach a paper crossing the claim");
            unclaim.invoke(claims, dimension, chunkX, chunkZ);
            claim.invoke(claims, dimension, cartographer.getUUID(), 0, chunkX, chunkZ, false);
            require(chart.hurt(attack, 1) && charts.stream().allMatch(MountedChart::isRemoved),
                    "A player who controls both chart and claim can recover the whole sheet");
        } finally {
            unclaim.invoke(claims, dimension, chunkX, chunkZ);
            level.setBlockAndUpdate(anchor, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(other, Blocks.AIR.defaultBlockState());
        }
    }

    private static void click(ServerPlayer player, BlockPos anchor) {
        var hit = new BlockHitResult(Vec3.atCenterOf(anchor).add(0, 0.5, 0), Direction.UP, anchor, false);
        NeoForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND, anchor, hit));
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
