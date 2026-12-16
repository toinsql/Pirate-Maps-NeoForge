package br.com.toin.piratemaps;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.BannerBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WallBannerBlock;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.phys.HitResult;

/** Registers a landmark only when the player's unobstructed view ray hits it. */
final class VisibleLandmarks {
    private static final double SIGHT_RANGE = 96;

    static boolean observe(ServerPlayer player, MapDocument map, int layer) {
        ServerLevel level = player.serverLevel();
        var eye = player.getEyePosition();
        var hit = level.clip(new ClipContext(eye, eye.add(player.getLookAngle().scale(SIGHT_RANGE)),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        if (hit.getType() != HitResult.Type.BLOCK) return false;
        BlockPos target = hit.getBlockPos();
        if (!map.sheet().contains((double) target.getX() / MapDocument.CELL_SIZE, (double) target.getZ() / MapDocument.CELL_SIZE)) return false;
        var block = level.getBlockState(target);
        if (block.is(Blocks.NETHER_PORTAL) || block.is(Blocks.END_PORTAL) || block.is(Blocks.END_GATEWAY)) {
            return map.addLandmark("portal", "", target, layer);
        }
        if (block.getBlock() instanceof BannerBlock || block.getBlock() instanceof WallBannerBlock) {
            if (player.distanceToSqr(hit.getLocation()) <= 36) return map.addLandmark("banner", "", target, layer);
        }

        ChunkPos position = new ChunkPos(target);
        var chunk = level.getChunkSource().getChunkNow(position.x, position.z);
        if (chunk == null) return false;
        var structures = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        boolean changed = false;
        for (var entry : chunk.getAllReferences().entrySet()) {
            var type = structures.getKey(entry.getKey());
            if (type == null) continue;
            var iterator = entry.getValue().iterator();
            while (iterator.hasNext()) {
                long ref = iterator.nextLong();
                var startChunk = level.getChunkSource().getChunkNow(ChunkPos.getX(ref), ChunkPos.getZ(ref));
                if (startChunk == null) continue;
                var start = startChunk.getStartForStructure(entry.getKey());
                if (start == null || !start.isValid()) continue;
                if (!start.getBoundingBox().isInside(target)) continue;
                for (StructurePiece piece : start.getPieces()) {
                    if (piece.getBoundingBox().isInside(target)) {
                        // Key by the start chunk, but display at the point the player actually saw.
                        changed |= map.addLandmark("structure", type.toString(), Long.toString(ref), target, layer);
                        break;
                    }
                }
            }
        }
        return changed;
    }
}
