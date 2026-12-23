package br.com.toin.piratemaps;

import com.mojang.logging.LogUtils;
import java.util.HashSet;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.LodestoneTracker;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

final class RecoveryCompass extends Item {
    private static final String STATE = "pirate_maps_recovery";
    private static final String SESSION = "session";
    private static final String OWNER = "owner";
    private static final String BODY = "body";
    private static final String DONE = "done";
    private static final String DIMENSION = "dimension";
    private static final String POSITION = "position";
    private static final String TIME = "time";
    private static final double ARRIVAL_DISTANCE = 4;
    private static boolean lookedUpCorpse;
    private static CorpseApi corpseApi;
    private static final org.slf4j.Logger LOGGER = LogUtils.getLogger();

    RecoveryCompass(Properties properties) { super(properties); }

    static void register() {
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, RecoveryCompass::rememberDeath);
        NeoForge.EVENT_BUS.addListener(RecoveryCompass::copyToNewPlayer);
        NeoForge.EVENT_BUS.addListener(RecoveryCompass::respawn);
        NeoForge.EVENT_BUS.addListener(RecoveryCompass::bindBody);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, RecoveryCompass::openBody);
    }

    private static void rememberDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var last = begin(player, player.blockPosition());
        var library = MapLibrary.in(player.serverLevel());
        var ids = new HashSet<UUID>();
        var bag = player.getInventory();
        for (int slot = 0; slot < bag.getContainerSize(); slot++) {
            UUID id = PirateMaps.mapId(bag.getItem(slot));
            if (id == null || !ids.add(id)) continue;
            var map = library.get(id);
            var pos = player.blockPosition();
            if (map != null && !map.readOnly && map.dimension.equals(PirateMaps.dimension(player.level()))
                    && map.sheet().contains((double) pos.getX() / MapDocument.CELL_SIZE, (double) pos.getZ() / MapDocument.CELL_SIZE)) {
                String marker = player.getUUID() + "/" + last.getUUID(SESSION);
                if (map.addLandmark("death", marker, pos, MapDocument.SURFACE)) library.setDirty();
            }
        }
    }

    static CompoundTag begin(ServerPlayer player, BlockPos target) {
        var last = new CompoundTag();
        last.putUUID(SESSION, UUID.randomUUID());
        last.putString(DIMENSION, PirateMaps.dimension(player.level()));
        last.putLong(POSITION, target.asLong());
        last.putLong(TIME, System.currentTimeMillis());
        player.getPersistentData().put(STATE, last);
        return last;
    }

    private static CompoundTag find(ServerPlayer player) { return player.getPersistentData().getCompound(STATE); }

    private static void copyToNewPlayer(PlayerEvent.Clone event) {
        if (!(event.getOriginal() instanceof ServerPlayer old) || !(event.getEntity() instanceof ServerPlayer player)) return;
        var last = find(old);
        if (last.hasUUID(SESSION)) player.getPersistentData().put(STATE, last.copy());
    }

    private static void respawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!event.isEndConquered() && event.getEntity() instanceof ServerPlayer player) issue(player);
    }

    static void issue(ServerPlayer player) {
        var last = find(player);
        if (!last.hasUUID(SESSION) || last.getBoolean(DONE)) return;
        var dimension = ResourceLocation.tryParse(last.getString(DIMENSION));
        if (dimension == null) return;
        removeCompasses(player);
        var stack = new ItemStack(PirateMaps.RECOVERY_COMPASS.get());
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            tag.putUUID(OWNER, player.getUUID());
            tag.putUUID(SESSION, last.getUUID(SESSION));
        });
        setTarget(stack, ResourceKey.create(Registries.DIMENSION, dimension), BlockPos.of(last.getLong(POSITION)));
        if (!player.getInventory().add(stack)) {
            var drop = player.drop(stack, false);
            if (drop != null) drop.setTarget(player.getUUID());
        }
    }

    private static void setTarget(ItemStack stack, ResourceKey<Level> dimension, BlockPos target) {
        var tracker = new LodestoneTracker(Optional.of(GlobalPos.of(dimension, target)), false);
        if (!tracker.equals(stack.get(DataComponents.LODESTONE_TRACKER))) stack.set(DataComponents.LODESTONE_TRACKER, tracker);
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        if (!(entity instanceof ServerPlayer player) || player.tickCount % 10 != 0) return;
        var last = find(player);
        var ticket = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (!ticket.hasUUID(OWNER) || !ticket.hasUUID(SESSION) || !player.getUUID().equals(ticket.getUUID(OWNER))
                || !last.hasUUID(SESSION) || last.getBoolean(DONE) || !last.getUUID(SESSION).equals(ticket.getUUID(SESSION))) {
            stack.setCount(0);
            return;
        }
        if (!last.getString(DIMENSION).equals(PirateMaps.dimension(level))) return;
        BlockPos death = BlockPos.of(last.getLong(POSITION));
        Entity body = last.hasUUID(BODY) ? player.serverLevel().getEntity(last.getUUID(BODY)) : null;
        if (body != null && body.isAlive()) {
            setTarget(stack, level.dimension(), BlockPos.containing(SableCharts.toWorld(level, body.position())));
            return;
        }
        if (player.distanceToSqr(Vec3.atCenterOf(death)) > ARRIVAL_DISTANCE * ARRIVAL_DISTANCE) return;
        var matches = player.serverLevel().getEntities((Entity) null, new AABB(death).inflate(24), candidate -> belongs(candidate, player, last));
        if (!matches.isEmpty()) {
            matches.sort(java.util.Comparator.comparingLong(candidate -> timestampDifference(candidate, last)));
            last.putUUID(BODY, matches.getFirst().getUUID());
            setTarget(stack, level.dimension(), BlockPos.containing(SableCharts.toWorld(level, matches.getFirst().position())));
        } else {
            complete(player, last);
            stack.setCount(0);
        }
    }

    private static void bindBody(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof net.minecraft.server.level.ServerLevel level)) return;
        CorpseApi api = findCorpse();
        if (api == null || !api.type.isInstance(event.getEntity())) return;
        try {
            Object death = api.death.invoke(event.getEntity());
            if (death == null) return;
            var player = level.getServer().getPlayerList().getPlayer((UUID) api.owner.invoke(death));
            if (player == null) return;
            var last = find(player);
            if (belongs(event.getEntity(), player, last)) last.putUUID(BODY, event.getEntity().getUUID());
        } catch (ReflectiveOperationException | LinkageError failure) {
            warn(api, failure);
        }
    }

    private static void openBody(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.isSpectator()) return;
        var last = find(player);
        if (belongs(event.getTarget(), player, last)) complete(player, last);
    }

    private static boolean belongs(Entity target, ServerPlayer player, CompoundTag last) {
        if (!last.hasUUID(SESSION) || last.getBoolean(DONE) || !last.getString(DIMENSION).equals(PirateMaps.dimension(target.level()))) return false;
        if (last.hasUUID(BODY)) return last.getUUID(BODY).equals(target.getUUID());
        CorpseApi api = findCorpse();
        if (api == null || !api.type.isInstance(target)) return false;
        try {
            Object death = api.death.invoke(target);
            return death != null && player.getUUID().equals(api.owner.invoke(death))
                    && BlockPos.of(last.getLong(POSITION)).distSqr((BlockPos) api.position.invoke(death)) <= 4
                    && Math.abs(last.getLong(TIME) - (long) api.time.invoke(death)) <= 5000;
        } catch (ReflectiveOperationException | LinkageError failure) {
            warn(api, failure);
            return false;
        }
    }

    private static long timestampDifference(Entity target, CompoundTag last) {
        CorpseApi api = findCorpse();
        try {
            return Math.abs(last.getLong(TIME) - (long) api.time.invoke(api.death.invoke(target)));
        } catch (ReflectiveOperationException | LinkageError failure) {
            warn(api, failure);
            return Long.MAX_VALUE;
        }
    }

    private static void complete(ServerPlayer player, CompoundTag state) {
        state.putBoolean(DONE, true);
        removeCompasses(player);
    }

    private static void removeCompasses(ServerPlayer player) {
        var bag = player.getInventory();
        for (int slot = 0; slot < bag.getContainerSize(); slot++) {
            if (bag.getItem(slot).is(PirateMaps.RECOVERY_COMPASS.get())) bag.setItem(slot, ItemStack.EMPTY);
        }
    }

    private static CorpseApi findCorpse() {
        if (lookedUpCorpse) return corpseApi;
        lookedUpCorpse = true;
        if (ModList.get().isLoaded("corpse")) {
            try { corpseApi = new CorpseApi(); }
            catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                LOGGER.warn("Pirate Maps could not link to the installed Corpse API", failure);
            }
        }
        return corpseApi;
    }

    private static void warn(CorpseApi api, Throwable failure) {
        if (api.warned) return;
        api.warned = true;
        LOGGER.warn("Pirate Maps could not read a corpse", failure);
    }

    private static final class CorpseApi {
        final Class<?> type;
        final java.lang.reflect.Method death, owner, time, position;
        boolean warned;
        CorpseApi() throws ReflectiveOperationException {
            type = Class.forName("de.maxhenkel.corpse.entities.CorpseEntity");
            death = type.getMethod("getDeath");
            owner = death.getReturnType().getMethod("getPlayerUUID");
            time = death.getReturnType().getMethod("getTimestamp");
            position = death.getReturnType().getMethod("getBlockPos");
        }
    }
}
