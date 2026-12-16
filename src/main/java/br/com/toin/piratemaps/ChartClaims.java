package br.com.toin.piratemaps;

import com.mojang.logging.LogUtils;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

/** Optional Open Parties and Claims protection for the parts of a sheet outside the clicked block. */
final class ChartClaims {
    private static final org.slf4j.Logger LOGGER = LogUtils.getLogger();

    static boolean blocks(ServerPlayer player, ChartSurface surface, boolean removing) {
        var api = Installed.API;
        if (api == null) return false;
        var level = player.serverLevel();
        try {
            Object serverApi = api.server.invoke(null, level.getServer());
            Object protection = api.protection.invoke(serverApi);
            boolean moving = SableCharts.containing(level, surface.anchor()) != null;
            var check = new Check(api, protection, player, surface.face(), removing);
            boolean positive = surface.face().getAxisDirection() == Direction.AxisDirection.POSITIVE;
            boolean atBlockBoundary = surface.inset() == (positive ? 1 : 0);
            if (!moving) return blocksStaticFootprint(check, surface, atBlockBoundary);
            var checked = new HashSet<Long>();
            for (int row = 0; row < surface.height(); row++) {
                for (int column = 0; column < surface.width(); column++) {
                    BlockPos support = surface.supportAt(column, row);
                    if (check.deniedMoving(support, checked)
                            || (atBlockBoundary && check.deniedMoving(support.relative(surface.face()), checked))) return true;
                }
            }
            return false;
        } catch (ReflectiveOperationException | RuntimeException failure) {
            LOGGER.warn("Could not check Open Parties and Claims protection for a mounted chart", failure);
            return true;
        }
    }

    private static boolean blocksStaticFootprint(Check check, ChartSurface surface, boolean atBlockBoundary)
            throws ReflectiveOperationException {
        BlockPos start = surface.anchor();
        BlockPos end = surface.supportAt(surface.width() - 1, surface.height() - 1);
        int faceX = atBlockBoundary ? surface.face().getStepX() : 0;
        int faceZ = atBlockBoundary ? surface.face().getStepZ() : 0;
        int minX = Math.min(start.getX(), end.getX()) + Math.min(0, faceX);
        int maxX = Math.max(start.getX(), end.getX()) + Math.max(0, faceX);
        int minZ = Math.min(start.getZ(), end.getZ()) + Math.min(0, faceZ);
        int maxZ = Math.max(start.getZ(), end.getZ()) + Math.max(0, faceZ);
        for (int z = minZ >> 4; z <= maxZ >> 4; z++) {
            for (int x = minX >> 4; x <= maxX >> 4; x++) {
                if (check.denied(new BlockPos(Math.max(minX, x << 4), start.getY(), Math.max(minZ, z << 4)))) return true;
            }
        }
        return false;
    }

    private record Check(Api api, Object protection, ServerPlayer player, Direction face,
            boolean removing) {
        boolean deniedMoving(BlockPos part, Set<Long> checked) throws ReflectiveOperationException {
            var position = BlockPos.containing(SableCharts.toWorld(player.serverLevel(), Vec3.atCenterOf(part)));
            return checked.add(ChunkPos.asLong(position)) && denied(position);
        }

        boolean denied(BlockPos position) throws ReflectiveOperationException {
            ServerLevel level = player.serverLevel();
            if (removing) return (boolean) api.remove.invoke(protection, player, InteractionHand.MAIN_HAND,
                    ItemStack.EMPTY, level, position, face, true, false, false);
            return (boolean) api.place.invoke(protection, player, level, position);
        }
    }

    private static final class Installed {
        static final Api API = load();

        private static Api load() {
            if (!ModList.get().isLoaded("openpartiesandclaims")) return null;
            try {
                Class<?> server = Class.forName("xaero.pac.common.server.api.OpenPACServerAPI");
                Method protection = server.getMethod("getChunkProtection");
                Class<?> rules = protection.getReturnType();
                return new Api(server.getMethod("get", MinecraftServer.class), protection,
                        rules.getMethod("onEntityPlaceBlock", Entity.class, ServerLevel.class, BlockPos.class),
                        rules.getMethod("onBlockInteraction", Entity.class, InteractionHand.class, ItemStack.class,
                                ServerLevel.class, BlockPos.class, Direction.class, boolean.class, boolean.class, boolean.class));
            } catch (ReflectiveOperationException | LinkageError failure) {
                LOGGER.warn("Open Parties and Claims does not expose its expected chart protection API", failure);
                return null;
            }
        }
    }

    private record Api(Method server, Method protection, Method place, Method remove) {}
}
