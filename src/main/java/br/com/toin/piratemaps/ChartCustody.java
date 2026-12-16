package br.com.toin.piratemaps;

import java.util.HashSet;
import java.util.UUID;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

final class ChartCustody {
    private static final String CUSTODY = "pirate_maps_custody";

    static void pickUp(ItemEntityPickupEvent.Post event) {
        if (!(event.getPlayer() instanceof ServerPlayer player)) return;
        UUID id = PirateMaps.mapId(event.getOriginalStack());
        if (id == null) return;
        var library = MapLibrary.in(player.serverLevel());
        var map = library.get(id);
        if (map == null || !map.ownership.pickUp(player.getUUID())) return;
        library.setDirty();
        if (player.getUUID().equals(map.ownership.claimant)) {
            // A player can move the chart to a container before the next inventory tick.
            var tag = NbtUtils.createUUID(id);
            var tracked = player.getPersistentData().getList(CUSTODY, Tag.TAG_INT_ARRAY);
            if (!tracked.contains(tag)) tracked.add(tag);
            player.getPersistentData().put(CUSTODY, tracked);
        }
    }

    static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.isSpectator()) return;
        reconcile(player, true);
    }

    static void logOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) reconcile(player, false);
    }

    private static void reconcile(ServerPlayer player, boolean advanceClock) {
        var current = new HashSet<UUID>();
        var library = MapLibrary.in(player.serverLevel());
        var inventory = player.getInventory();
        var data = player.getPersistentData();
        ListTag previous = data.getList(CUSTODY, Tag.TAG_INT_ARRAY);
        UUID holder = player.getUUID();

        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            UUID id = PirateMaps.mapId(inventory.getItem(slot));
            if (id == null || current.contains(id)) continue;
            var map = library.get(id);
            if (map == null || !holder.equals(map.ownership.claimant)) continue;
            if (advanceClock && map.ownership.tickPossession(holder)) library.setDirty();
            if (map.ownership.claimant != null) current.add(id);
        }

        for (Tag entry : previous) {
            UUID id = NbtUtils.loadUUID(entry);
            if (current.contains(id)) continue;
            var map = library.get(id);
            if (map != null && map.ownership.leaveInventory(holder)) library.setDirty();
        }

        if (current.isEmpty()) data.remove(CUSTODY);
        else {
            var serialized = new ListTag();
            for (UUID id : current) serialized.add(NbtUtils.createUUID(id));
            data.put(CUSTODY, serialized);
        }
    }

    static void giveChart(PlayerInteractEvent.EntityInteract event) {
        if (!event.getEntity().isShiftKeyDown() || !(event.getTarget() instanceof net.minecraft.world.entity.player.Player)) return;
        var item = event.getItemStack();
        if (!item.is(PirateMaps.CHART.get())) return;
        if (event.getEntity() instanceof ServerPlayer sender && event.getTarget() instanceof ServerPlayer receiver
                && !sender.isSpectator() && !receiver.isSpectator() && sender.distanceToSqr(receiver) <= 16) {
            var map = PirateMaps.openDocument(sender, item);
            if (map != null && map.ownership.owner.equals(sender.getUUID()) && receiver.getInventory().add(item.copy())) {
                item.shrink(1);
                map.ownership.transfer(sender.getUUID(), receiver.getUUID());
                MapLibrary.in(sender.serverLevel()).setDirty();
                receiver.inventoryMenu.broadcastChanges();
            }
        }
        event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide()));
        event.setCanceled(true);
    }
}
