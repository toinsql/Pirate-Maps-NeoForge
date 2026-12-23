package br.com.toin.piratemaps;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.UnaryOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

final class ChartMounts {
    private static final String ACCESS = "pirate_maps_mounted_session";
    private static final Map<ServerLevel, Index> INDEXES = new WeakHashMap<>();

    static void place(PlayerInteractEvent.RightClickBlock event) {
        if (event.isCanceled() || !event.getEntity().isShiftKeyDown() || !event.getItemStack().is(PirateMaps.CHART.get())) return;
        if (event.getEntity() instanceof ServerPlayer player && !player.isSpectator()) {
            var chart = PirateMaps.openDocument(player, event.getItemStack());
            Direction face = event.getHitVec().getDirection();
            if (face != Direction.DOWN && chart != null && chart.ownership.canEdit(player.getUUID())
                    && tryPlace(player, chart, event.getPos(), face)) {
                chart.mountedItem = (CompoundTag) event.getItemStack().copyWithCount(1).save(player.registryAccess());
                event.getItemStack().shrink(1); // The physical chart owns the document while it is placed, including in creative.
            } else {
                player.displayClientMessage(Component.translatable("mount.pirate_maps.invalid"), true);
            }
        }
        event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide()));
        event.setCanceled(true);
    }

    private static boolean tryPlace(ServerPlayer player, MapDocument chart, BlockPos anchor, Direction face) {
        ServerLevel level = player.serverLevel();
        int width = Math.ceilDiv(chart.paper.maxX() - chart.paper.minX(), MapDocument.CELLS_PER_PAPER_BLOCK);
        int height = Math.ceilDiv(chart.paper.maxZ() - chart.paper.minZ(), MapDocument.CELLS_PER_PAPER_BLOCK);
        var mount = ChartSurface.find(level, anchor, face, player.getDirection(), width, height);
        if (mount == null) return false;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                BlockPos block = mount.supportAt(x, y);
                if (!player.mayInteract(level, block)) return false;
            }
        }
        if (ChartClaims.blocks(player, mount, false)) return false;
        if (chart.placement != null || !level.noCollision(null, mount.bounds())
                || !level.getEntitiesOfClass(MountedChart.class, mount.bounds()).isEmpty()) return false;
        if (!placeParts(level, chart, mount)) return false;
        chart.ownership.leaveInventory(player.getUUID());
        return true;
    }

    static boolean placeParts(ServerLevel level, MapDocument chart, ChartSurface mount) {
        var placement = UUID.randomUUID();
        if (addParts(level, chart, mount, placement).isEmpty()) return false;
        chart.placement = placement;
        MapLibrary.in(level).setDirty();
        return true;
    }

    static boolean migrate(ServerLevel level, MapDocument map, ChartSurface surface) {
        return map.placement == null && ChartMountPart.divide(surface).size() > 1 && placeParts(level, map, surface);
    }

    private static List<MountedChart> addParts(ServerLevel level, MapDocument chart, ChartSurface mount, UUID placement) {
        var placed = new ArrayList<MountedChart>();
        for (var part : ChartMountPart.divide(mount)) {
            var entity = PirateMaps.MOUNTED_CHART.get().create(level);
            if (entity != null) {
                entity.mount(chart, mount, placement, part);
                if (level.addFreshEntity(entity)) {
                    placed.add(entity);
                    continue;
                }
            }
            placed.forEach(MountedChart::discard);
            return List.of();
        }
        return placed;
    }

    static void release(ServerLevel level, MapDocument map, UUID placement) {
        map.placement = null;
        MapLibrary.in(level).setDirty();
        for (var entity : parts(level, placement)) entity.discard();
    }

    static List<MountedChart> parts(ServerLevel level, UUID placement) {
        var index = INDEXES.get(level);
        if (index == null) return List.of();
        var group = index.placements.get(placement);
        if (group == null) return List.of();
        var result = new ArrayList<MountedChart>();
        for (var id : group) {
            if (level.getEntity(id) instanceof MountedChart entity) result.add(entity);
        }
        return result;
    }

    static void protectSupport(BlockEvent.BreakEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer player)) return;
        ServerLevel level = player.serverLevel();
        var index = INDEXES.get(level);
        if (index == null) return;
        var mounts = index.byChunk.get(ChunkPos.asLong(event.getPos()));
        if (mounts == null) return;
        for (UUID id : mounts) {
            if (!(level.getEntity(id) instanceof MountedChart entity) || entity.chartId() == null
                    || !supportsChart(level, entity.localSurface(), event.getPos())) continue;
            var map = MapLibrary.in(level).get(entity.chartId());
            if (entity.current(map) && (!map.ownership.canEdit(player.getUUID()) || ChartClaims.blocks(player, entity.surface(), true))) {
                event.setCanceled(true);
                return;
            }
        }
    }

    private static boolean supportsChart(ServerLevel level, ChartSurface surface, BlockPos pos) {
        if (surface.containsSupport(pos)) return true;
        var above = pos.above();
        if (surface.face() != Direction.UP || !surface.containsSupport(above)) return false;
        var layer = level.getBlockState(above).getBlock();
        return layer instanceof CarpetBlock || layer instanceof SnowLayerBlock;
    }

    static void index(ServerLevel level, MountedChart chart) {
        var index = INDEXES.computeIfAbsent(level, ignored -> new Index());
        unindex(level, chart);
        var surface = chart.localSurface();
        BlockPos last = surface.supportAt(surface.width() - 1, surface.height() - 1);
        BlockPos first = surface.anchor();
        int minX = Math.min(first.getX(), last.getX()) >> 4;
        int minZ = Math.min(first.getZ(), last.getZ()) >> 4;
        int maxX = Math.max(first.getX(), last.getX()) >> 4;
        int maxZ = Math.max(first.getZ(), last.getZ()) >> 4;
        var coverage = new ChunkCoverage(minX, minZ, maxX, maxZ);
        UUID id = chart.getUUID();
        for (int z = minZ; z <= maxZ; z++) for (int x = minX; x <= maxX; x++) {
            index.byChunk.computeIfAbsent(ChunkPos.asLong(x, z), ignored -> new HashSet<>()).add(id);
        }
        index.byChart.put(id, coverage);
        if (chart.placement() != null) index.placements.computeIfAbsent(chart.placement(), ignored -> new HashSet<>()).add(id);
    }

    static void moveWithStructure(ServerLevel level, Iterable<BlockPos> blocks, Rotation rotation, UnaryOperator<BlockPos> transform) {
        var index = INDEXES.get(level);
        if (index == null || index.byChart.isEmpty()) return;
        var moved = new HashSet<BlockPos>();
        var candidates = new HashSet<UUID>();
        for (BlockPos block : blocks) {
            var nearby = index.byChunk.get(ChunkPos.asLong(block));
            if (nearby == null) continue;
            moved.add(block.immutable());
            candidates.addAll(nearby);
        }
        var movedPlacements = new HashSet<UUID>();
        for (UUID id : candidates) {
            if (!(level.getEntity(id) instanceof MountedChart entity) || !entity.isAlive()) continue;
            var placement = entity.placement();
            if (placement != null && !movedPlacements.add(placement)) continue;
            var support = entity.surface();
            if (!allSupportsMoved(support, moved)) continue;
            var destination = new ChartSurface(transform.apply(support.anchor()), rotation.rotate(support.face()),
                    rotation.rotate(support.right()), support.width(), support.height(), support.inset());
            if (placement != null) {
                var map = MapLibrary.in(level).get(entity.chartId());
                if (!entity.current(map)) continue;
                var old = parts(level, placement);
                var existing = new HashSet<>(old.stream().map(MountedChart::part).toList());
                var divided = new HashSet<>(ChartMountPart.divide(destination));
                if (!existing.equals(divided) && !addParts(level, map, destination, placement).isEmpty()) {
                    old.forEach(MountedChart::discard);
                    continue;
                }
                for (var part : old) {
                    part.attachTo(destination);
                    index(level, part);
                }
            } else {
                entity.attachTo(destination);
                index(level, entity);
            }
        }
    }

    private static boolean allSupportsMoved(ChartSurface surface, Set<BlockPos> moved) {
        for (int row = 0; row < surface.height(); row++) {
            for (int column = 0; column < surface.width(); column++) {
                if (!moved.contains(surface.supportAt(column, row))) return false;
            }
        }
        return true;
    }

    static void unindex(ServerLevel level, MountedChart chart) {
        var index = INDEXES.get(level);
        if (index == null) return;
        UUID id = chart.getUUID();
        var coverage = index.byChart.remove(id);
        if (coverage == null) return;
        var group = index.placements.get(chart.placement());
        if (group != null && group.remove(id) && group.isEmpty()) index.placements.remove(chart.placement());
        for (int z = coverage.minZ; z <= coverage.maxZ; z++) for (int x = coverage.minX; x <= coverage.maxX; x++) {
            long key = ChunkPos.asLong(x, z);
            var mounts = index.byChunk.get(key);
            if (mounts != null && mounts.remove(id) && mounts.isEmpty()) index.byChunk.remove(key);
        }
    }

    private static final class Index {
        final Map<Long, Set<UUID>> byChunk = new HashMap<>();
        final Map<UUID, ChunkCoverage> byChart = new HashMap<>();
        final Map<UUID, Set<UUID>> placements = new HashMap<>();
    }

    private record ChunkCoverage(int minX, int minZ, int maxX, int maxZ) {}

    static void remember(ServerPlayer player, MountedChart entity) {
        var tag = new CompoundTag();
        tag.putUUID("entity", entity.getUUID());
        tag.putString("dimension", PirateMaps.dimension(player.level()));
        player.getPersistentData().put(ACCESS, tag);
    }

    static MountedChart nearbyChart(ServerPlayer player, UUID chart) {
        var tag = player.getPersistentData().getCompound(ACCESS);
        if (!tag.hasUUID("entity") || !PirateMaps.dimension(player.level()).equals(tag.getString("dimension"))) return null;
        var entity = player.serverLevel().getEntity(tag.getUUID("entity"));
        if (!(entity instanceof MountedChart mounted) || !mounted.isAlive() || !chart.equals(mounted.chartId())
                || !mounted.current(MapLibrary.in(player.serverLevel()).get(chart))) return null;
        return withinDistance(player, mounted, 6) ? mounted : null;
    }

    static boolean withinDistance(ServerPlayer player, MountedChart mounted, double range) {
        AABB box = mounted.getBoundingBox();
        Object frame = SableCharts.containing(player.level(), mounted.position());
        var eye = SableCharts.toPlot(frame, SableCharts.toWorld(player.level(), player.getEyePosition()));
        double dx = Math.max(box.minX - eye.x, Math.max(0, eye.x - box.maxX));
        double dy = Math.max(box.minY - eye.y, Math.max(0, eye.y - box.maxY));
        double dz = Math.max(box.minZ - eye.z, Math.max(0, eye.z - box.maxZ));
        return dx * dx + dy * dy + dz * dz <= range * range;
    }
}
