package br.com.toin.piratemaps;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class MountedChart extends Entity {
    private static final EntityDataAccessor<Integer> FACE = SynchedEntityData.defineId(MountedChart.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> RIGHT = SynchedEntityData.defineId(MountedChart.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> WIDTH = SynchedEntityData.defineId(MountedChart.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> HEIGHT = SynchedEntityData.defineId(MountedChart.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<CompoundTag> ARTWORK = SynchedEntityData.defineId(MountedChart.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> PART = SynchedEntityData.defineId(MountedChart.class, EntityDataSerializers.COMPOUND_TAG);
    private BlockPos anchor = BlockPos.ZERO;
    private UUID chartId;
    private UUID placement;
    private ChartMountPart part;
    private boolean legacy;
    private double inset = 1;
    private long checkIndex;
    private long lastRevision = Long.MIN_VALUE;
    private long lastNotesRevision = Long.MIN_VALUE;
    private Artwork artwork;

    MountedChart(EntityType<? extends MountedChart> type, Level level) {
        super(type, level);
        setNoGravity(true);
    }

    void mount(MapDocument chart, ChartSurface surface) {
        mount(chart, surface, null, null);
    }

    void mount(MapDocument chart, ChartSurface surface, UUID placement, ChartMountPart part) {
        chartId = chart.id;
        this.placement = placement;
        setPart(part);
        attachTo(surface);
        syncArtwork(chart);
    }

    private void setPart(ChartMountPart part) {
        this.part = part;
        entityData.set(PART, part == null ? new CompoundTag() : part.save());
    }

    void attachTo(ChartSurface surface) {
        anchor = surface.anchor();
        inset = surface.inset();
        entityData.set(FACE, surface.face().get3DDataValue());
        entityData.set(RIGHT, surface.right().get3DDataValue());
        entityData.set(WIDTH, surface.width());
        entityData.set(HEIGHT, surface.height());
        setPos(surface.origin().add(positionOffset()));
    }

    UUID chartId() { return chartId; }
    UUID placement() { return placement; }
    boolean current(MapDocument map) { return map != null && (placement == null || placement.equals(map.placement)); }
    Direction face() { return Direction.from3DDataValue(entityData.get(FACE)); }
    Direction right() { return Direction.from3DDataValue(entityData.get(RIGHT)); }
    int paperWidth() { return entityData.get(WIDTH); }
    int paperHeight() { return entityData.get(HEIGHT); }
    Artwork artwork() { return artwork; }
    ChartSurface surface() { return new ChartSurface(anchor, face(), right(), paperWidth(), paperHeight(), inset); }
    ChartSurface localSurface() { return part == null ? surface() : part.on(surface()); }
    ChartMountPart part() { return part == null ? new ChartMountPart(0, 0, paperWidth(), paperHeight()) : part; }

    Vec3 sheetOrigin() { return position().subtract(positionOffset()); }

    private Vec3 positionOffset() {
        if (part == null) return Vec3.ZERO;
        Direction right = right();
        Direction down = face() == Direction.UP ? right.getClockWise() : Direction.DOWN;
        return Vec3.atLowerCornerOf(right.getNormal()).scale(part.left() + part.width() * 0.5)
                .add(Vec3.atLowerCornerOf(down.getNormal()).scale(part.top() + part.height() * 0.5));
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(FACE, Direction.UP.get3DDataValue());
        builder.define(RIGHT, Direction.EAST.get3DDataValue());
        builder.define(WIDTH, 1);
        builder.define(HEIGHT, 1);
        builder.define(ARTWORK, new CompoundTag());
        builder.define(PART, new CompoundTag());
    }

    @Override
    protected AABB makeBoundingBox() {
        if (entityData == null) return super.makeBoundingBox();
        var region = part();
        Direction right = right();
        Direction down = face() == Direction.UP ? right.getClockWise() : Direction.DOWN;
        Vec3 origin = sheetOrigin().add(Vec3.atLowerCornerOf(right.getNormal()).scale(region.left()))
                .add(Vec3.atLowerCornerOf(down.getNormal()).scale(region.top()));
        return ChartSurface.bounds(origin, face(), right, region.width(), region.height());
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (key.equals(ARTWORK)) {
            var data = entityData.get(ARTWORK);
            if (data.hasUUID("chart")) artwork = new Artwork(data.getUUID("chart"),
                    new MapDocument.Bounds(data.getInt("x0"), data.getInt("z0"), data.getInt("x1"), data.getInt("z1")),
                    data.getString("dimension"), data.getLong("revision"), data.getLong("notes"));
        } else {
            if (key.equals(PART)) part = ChartMountPart.load(entityData.get(PART));
            setBoundingBox(makeBoundingBox());
        }
    }

    @Override
    public void onAddedToLevel() {
        super.onAddedToLevel();
        if (level() instanceof ServerLevel server && chartId != null) ChartMounts.index(server, this);
    }

    @Override
    public void onRemovedFromLevel() {
        if (level() instanceof ServerLevel server) ChartMounts.unindex(server, this);
        super.onRemovedFromLevel();
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel server)) return;
        if (chartId == null) { discard(); return; }
        var map = MapLibrary.in(server).get(chartId);
        if (!current(map)) { discard(); return; }
        var surface = surface();
        // Keep the support index current when another mod moves the chart entity.
        BlockPos relocated = surface.supportAnchorAt(sheetOrigin());
        if (!relocated.equals(anchor)) {
            anchor = relocated;
            ChartMounts.index(server, this);
        }
        if (legacy && server.getEntity(getUUID()) == this) {
            legacy = false;
            if (ChartMounts.migrate(server, map, surface())) {
                discard();
                return;
            }
        }
        surface = localSurface();
        long cells = (long) surface.width() * surface.height();
        for (int index = 0; index < Math.min(cells, 32); index++) {
            long cell = Math.floorMod(checkIndex++, cells);
            BlockPos support = surface.supportAt((int) (cell % surface.width()), (int) (cell / surface.width()));
            if (server.hasChunkAt(support) && !surface.isSupport(server, support)) {
                recover(server, map);
                return;
            }
        }
        if ((map.revision != lastRevision || map.notes.revision != lastNotesRevision) && tickCount % 10 == 0) syncArtwork(map);
    }

    @Override
    public boolean isPickable() { return isAlive(); }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) { return distance < 128 * 128; }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer server && chartId != null) {
            var map = MapLibrary.in(server.serverLevel()).get(chartId);
            if (current(map)) MapNetwork.openMounted(server, map, this);
        }
        return InteractionResult.sidedSuccess(level().isClientSide());
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (level().isClientSide() || !(source.getDirectEntity() instanceof ServerPlayer player) || chartId == null) return false;
        var map = MapLibrary.in(player.serverLevel()).get(chartId);
        if (!current(map) || !map.ownership.canEdit(player.getUUID()) || !player.mayInteract(level(), localSurface().anchor())
                || ChartClaims.blocks(player, surface(), true)) return false;
        recover(player.serverLevel(), map);
        return true;
    }

    private void recover(ServerLevel level, MapDocument map) {
        if (isRemoved()) return;
        var stack = map.mountedItem == null ? ItemStack.EMPTY : ItemStack.parseOptional(level.registryAccess(), map.mountedItem);
        if (!stack.is(PirateMaps.CHART.get())) stack = new ItemStack(PirateMaps.CHART.get());
        map.mountedItem = null;
        PirateMaps.assignId(stack, chartId);
        spawnAtLocation(stack);
        if (placement == null) discard();
        else ChartMounts.release(level, map, placement);
    }

    private void syncArtwork(MapDocument chart) {
        var bounds = chart.paper;
        var data = new CompoundTag();
        data.putUUID("chart", chart.id);
        data.putString("dimension", chart.dimension);
        data.putInt("x0", bounds.minX());
        data.putInt("z0", bounds.minZ());
        data.putInt("x1", bounds.maxX());
        data.putInt("z1", bounds.maxZ());
        data.putLong("revision", chart.revision);
        data.putLong("notes", chart.notes.revision);
        entityData.set(ARTWORK, data);
        lastRevision = chart.revision;
        lastNotesRevision = chart.notes.revision;
    }

    record Artwork(UUID id, MapDocument.Bounds bounds, String dimension, long revision, long notes) {}

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        chartId = tag.hasUUID("chart") ? tag.getUUID("chart") : null;
        placement = tag.hasUUID("placement") ? tag.getUUID("placement") : null;
        legacy = placement == null;
        anchor = BlockPos.of(tag.getLong("anchor"));
        inset = tag.getDouble("inset");
        entityData.set(FACE, tag.getInt("face"));
        entityData.set(RIGHT, tag.getInt("right"));
        entityData.set(WIDTH, Math.max(1, tag.getInt("width")));
        entityData.set(HEIGHT, Math.max(1, tag.getInt("height")));
        setPart(ChartMountPart.load(tag.getCompound("part")));
        setBoundingBox(makeBoundingBox());
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        if (chartId != null) tag.putUUID("chart", chartId);
        if (placement != null) tag.putUUID("placement", placement);
        if (part != null) tag.put("part", part.save());
        tag.putLong("anchor", anchor.asLong());
        tag.putDouble("inset", inset);
        tag.putInt("face", face().get3DDataValue());
        tag.putInt("right", right().get3DDataValue());
        tag.putInt("width", paperWidth());
        tag.putInt("height", paperHeight());
    }
}
