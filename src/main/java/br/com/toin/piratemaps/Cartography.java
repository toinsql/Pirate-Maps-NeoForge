package br.com.toin.piratemaps;

import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

final class Cartography {
    static final int MAP_CELL_LIMIT = 2_000_000; // Covers the Minecraft world border at 16 blocks per cell.
    private static final String SESSION = "pirate_maps_cartography";

    static void begin(ServerPlayer player, MapDocument map, BlockPos table) {
        var session = new CompoundTag();
        session.putUUID("map", map.id);
        session.putLong("table", table.asLong());
        session.putString("dimension", PirateMaps.dimension(player.level()));
        player.getPersistentData().put(SESSION, session);
    }

    static boolean atTable(ServerPlayer player, UUID map) {
        var session = player.getPersistentData().getCompound(SESSION);
        if (!session.hasUUID("map") || !map.equals(session.getUUID("map")) || player.isSpectator()) return false;
        if (!session.getString("dimension").equals(PirateMaps.dimension(player.level()))) return false;
        var table = BlockPos.of(session.getLong("table"));
        return player.position().distanceToSqr(Vec3.atCenterOf(table)) <= 36
                && player.serverLevel().getBlockState(table).is(Blocks.CARTOGRAPHY_TABLE);
    }

    static boolean expand(ServerPlayer player, MapDocument map, MapNetwork.Resize change) {
        if (!atTable(player, map.id) || !map.ownership.canEdit(player.getUUID()) || !map.paper.equals(change.before())) return false;
        int a = change.left(), b = change.top(), c = change.right(), d = change.bottom();
        if (a < 0 || b < 0 || c < 0 || d < 0 || a > MAP_CELL_LIMIT || b > MAP_CELL_LIMIT || c > MAP_CELL_LIMIT || d > MAP_CELL_LIMIT) return false;
        var shape = map.paper.expand(a, b, c, d);
        if (shape.minX() < -MAP_CELL_LIMIT || shape.minZ() < -MAP_CELL_LIMIT
                || shape.maxX() > MAP_CELL_LIMIT || shape.maxZ() > MAP_CELL_LIMIT) return false;
        long paper = shape.paperArea() - map.paper.paperArea();
        long slime = Math.ceilDiv(paper, 4L);
        if (paper <= 0) return false;
        if (!player.isCreative() && (count(player, Items.PAPER) < paper || count(player, Items.SLIME_BALL) < slime)) {
            player.displayClientMessage(Component.translatable("screen.pirate_maps.need_materials", paper, slime), false);
            return false;
        }
        if (!player.isCreative()) {
            consume(player, Items.PAPER, (int) paper);
            consume(player, Items.SLIME_BALL, (int) slime);
        }
        map.expandTo(shape);
        MapLibrary.in(player.serverLevel()).setDirty();
        return true;
    }

    static boolean editPaper(ServerPlayer player, MapDocument map, MapNetwork.EditPaper edit) {
        if (!atTable(player, map.id) || !map.ownership.canEdit(player.getUUID()) || edit.revision() != map.revision) return false;
        if (edit.points().stream().anyMatch(p -> Math.abs((long) p.x()) > MAP_CELL_LIMIT || Math.abs((long) p.z()) > MAP_CELL_LIMIT)) return false;
        if (edit.action() == MapNetwork.CUT) return cut(player, map, edit.points());
        if (edit.points().size() != 2) return false;
        var a = edit.points().getFirst();
        var b = edit.points().getLast();
        if (a.x() == b.x() || a.z() == b.z()) return false;
        var selection = new MapDocument.Bounds(Math.min(a.x(), b.x()), Math.min(a.z(), b.z()), Math.max(a.x(), b.x()), Math.max(a.z(), b.z()));
        var overlap = map.paper.intersection(selection);
        if (overlap.isEmpty()) return false;
        int paperCost = (int) Math.min(Integer.MAX_VALUE, overlap.get().paperArea());
        if (edit.action() == MapNetwork.COPY) {
            int inkCost = Math.ceilDiv(paperCost, 4);
            if (!hasMaterials(player, paperCost, inkCost)) return false;
            var copy = map.copyTerrain(player.getUUID(), overlap.get());
            spendMaterials(player, paperCost, inkCost);
            give(player, copy);
            return true;
        }
        if (edit.action() != MapNetwork.FILL || !hasMaterials(player, paperCost, 0)) return false;
        if (!map.fill(PaperShape.rectangle(overlap.get()))) return false;
        spendMaterials(player, paperCost, 0);
        MapLibrary.in(player.serverLevel()).setDirty();
        return true;
    }

    static JoinResult join(ServerPlayer player, MapDocument map, UUID fragmentId) {
        if (!atTable(player, map.id) || !map.ownership.canEdit(player.getUUID()) || map.id.equals(fragmentId)) return JoinResult.UNAVAILABLE;
        ItemStack fragmentItem;
        if (map.id.equals(PirateMaps.mapId(player.getMainHandItem()))) fragmentItem = player.getOffhandItem();
        else if (map.id.equals(PirateMaps.mapId(player.getOffhandItem()))) fragmentItem = player.getMainHandItem();
        else return JoinResult.HANDS;
        if (!fragmentId.equals(PirateMaps.mapId(fragmentItem))) return JoinResult.HANDS;
        var library = MapLibrary.in(player.serverLevel());
        var fragment = library.get(fragmentId);
        // Joining consumes a chart, so the person holding it must control it independently of the base chart.
        if (fragment == null || !fragment.ownership.controller().equals(player.getUUID())) return JoinResult.UNAVAILABLE;
        if (!map.canJoin(fragment)) return JoinResult.EDGES;
        if (!player.isCreative() && count(player, Items.SLIME_BALL) < 1) return JoinResult.SLIME;
        if (!player.isCreative()) consume(player, Items.SLIME_BALL, 1);
        map.join(fragment);
        fragmentItem.shrink(1);
        library.consume(fragment);
        return JoinResult.DONE;
    }

    enum JoinResult { UNAVAILABLE, HANDS, EDGES, SLIME, DONE }

    private static boolean cut(ServerPlayer player, MapDocument map, java.util.List<MapNetwork.Vertex> vertices) {
        if (vertices.size() < 3) return false;
        var outline = GridCut.trace(vertices);
        if (outline.isEmpty()) {
            player.displayClientMessage(Component.translatable("screen.pirate_maps.cut_too_complex"), false);
            return false;
        }
        if (outline.size() < 3) return false;
        ItemStack shears = find(player, item -> item.is(Items.SHEARS));
        if (!player.isCreative() && shears.isEmpty()) {
            player.displayClientMessage(Component.translatable("screen.pirate_maps.need_shears"), false);
            return false;
        }
        var polygon = PaperShape.polygon(outline.stream().map(v -> new PaperShape.Point(v.x(), v.z())).toList());
        var fragment = map.cut(player.getUUID(), polygon);
        if (fragment.isEmpty()) return false;
        if (!player.isCreative()) shears.hurtAndBreak(1, player.serverLevel(), player, ignored -> {});
        give(player, fragment.get());
        return true;
    }

    private static boolean hasMaterials(ServerPlayer player, int paper, int ink) {
        if (player.isCreative()) return true;
        if (count(player, Items.PAPER) >= paper && count(player, stack -> stack.is(PirateMaps.INK)) >= ink) return true;
        player.displayClientMessage(Component.translatable("screen.pirate_maps.need_ink_paper", paper, ink), false);
        return false;
    }

    private static void spendMaterials(ServerPlayer player, int paper, int ink) {
        if (player.isCreative()) return;
        consume(player, Items.PAPER, paper);
        consume(player, stack -> stack.is(PirateMaps.INK), ink);
    }

    private static void give(ServerPlayer player, MapDocument map) {
        MapLibrary.in(player.serverLevel()).add(map);
        var item = new ItemStack(PirateMaps.CHART.get());
        PirateMaps.assignId(item, map.id);
        if (!player.getInventory().add(item)) player.drop(item, false);
    }

    private static ItemStack find(ServerPlayer player, Predicate<ItemStack> matches) {
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) if (matches.test(inventory.getItem(i))) return inventory.getItem(i);
        return ItemStack.EMPTY;
    }

    private static int count(ServerPlayer player, Item item) {
        return count(player, stack -> stack.is(item));
    }

    private static int count(ServerPlayer player, Predicate<ItemStack> matches) {
        var inventory = player.getInventory();
        int total = 0;
        for (int i = 0; i < inventory.getContainerSize(); i++) if (matches.test(inventory.getItem(i))) total += inventory.getItem(i).getCount();
        return total;
    }

    private static void consume(ServerPlayer player, Item item, int amount) {
        consume(player, stack -> stack.is(item), amount);
    }

    private static void consume(ServerPlayer player, Predicate<ItemStack> matches, int amount) {
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize() && amount > 0; i++) {
            var stack = inventory.getItem(i);
            if (!matches.test(stack)) continue;
            int spent = Math.min(amount, stack.getCount());
            stack.shrink(spent);
            amount -= spent;
        }
    }
}
