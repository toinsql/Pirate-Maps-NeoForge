package br.com.toin.piratemaps;

import java.awt.image.BufferedImage;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.MapDecorations;
import net.minecraft.world.level.material.MapColor;

/** Import on receipt, leaving the original map saved data and merchant offers intact. */
final class VanillaCharts {
    record Print(int x, int z, int scale, byte[] colors, PaperShape mask) {
        Print crop(PaperShape area) { return new Print(x, z, scale, colors, mask.intersect(area)); }

        BufferedImage image() {
            var image = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
            for (int i = 0; i < colors.length; i++) {
                int abgr = MapColor.getColorFromPackedId(colors[i] & 255);
                image.setRGB(i % 128, i / 128, (abgr & 0xff00ff00) | (abgr & 255) << 16 | (abgr >> 16 & 255));
            }
            return image;
        }
    }

    static void receive(ServerPlayer player) {
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            var old = inventory.getItem(i);
            if (!old.is(Items.MAP) && !old.is(Items.FILLED_MAP)) continue;
            // Do not unpack a whole stack into every available slot. Split one when selected.
            if (old.getCount() > 1 && old != player.getMainHandItem() && old != player.getOffhandItem()) continue;
            int slot = old.getCount() == 1 ? i : inventory.getFreeSlot();
            if (slot < 0) continue;
            var chart = convert(player, old);
            if (chart.isEmpty()) continue;
            if (slot != i) {
                old.shrink(1);
                inventory.setItem(slot, old);
            }
            inventory.setItem(i, chart);
            inventory.setChanged();
        }
    }

    static ItemStack convert(ServerPlayer player, ItemStack old) {
        if (old.is(Items.MAP)) return old.transmuteCopy(PirateMaps.CHART.get(), 1);
        var id = old.get(DataComponents.MAP_ID);
        if (id == null) return ItemStack.EMPTY;
        var data = player.serverLevel().getMapData(id);
        if (data == null || data.colors.length != 16384 || data.scale < 0 || data.scale > 4) return ItemStack.EMPTY;
        int radius = 64 << data.scale;
        var bounds = new MapDocument.Bounds(Math.floorDiv(data.centerX - radius, 16),
                Math.floorDiv(data.centerZ - radius, 16), Math.ceilDiv(data.centerX + radius, 16),
                Math.ceilDiv(data.centerZ + radius, 16));
        var map = new MapDocument(UUID.randomUUID(), player.getUUID(), data.dimension.location().toString(), bounds);
        var targets = old.getOrDefault(DataComponents.MAP_DECORATIONS, MapDecorations.EMPTY).decorations();
        map.readOnly = data.locked || !targets.isEmpty()
                || !java.util.Objects.equals(old.get(DataComponents.MAP_COLOR), old.getPrototype().get(DataComponents.MAP_COLOR))
                || old.has(DataComponents.ITEM_NAME);
        map.prints.add(new Print(data.centerX - radius, data.centerZ - radius, data.scale, data.colors.clone(), map.sheet()));
        targets.forEach((key, target) -> {
            String type = target.type().unwrapKey().map(k -> k.location().getPath()).orElse(key);
            map.addLandmark(type.equals("red_x") ? "treasure" : "destination", type, key,
                    BlockPos.containing(target.x(), 0, target.z()), MapDocument.SURFACE);
        });
        for (var banner : data.getBanners()) map.addLandmark("banner", banner.color().getName(),
                banner.pos(), MapDocument.SURFACE);
        var result = old.transmuteCopy(PirateMaps.CHART.get(), 1);
        PirateMaps.assignId(result, map.id);
        MapLibrary.in(player.serverLevel()).add(map);
        return result;
    }
}
