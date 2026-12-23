package br.com.toin.piratemaps;

import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.ItemStack;

final class ChartNoteCommands {
    static final int PLACE = 0;
    static final int REVISE = 1;
    static final int ERASE = 2;
    static final int UNDO = 3;
    static final int REDO = 4;

    static boolean edit(ServerPlayer player, MapDocument map, MapNetwork.EditNote command) {
        if (command.layer() != MapDocument.SURFACE || player.isSpectator() || !map.ownership.canEdit(player.getUUID())) return false;
        var author = player.getUUID();
        if (command.action() == UNDO) return map.notes.undo(author, command.layer());
        if (command.action() == REDO) return map.notes.redo(author, command.layer());
        var target = map.notes.entries.get(command.note());
        if (command.action() == ERASE) {
            if (target == null || target.layer() != command.layer()) return false;
            map.notes.erase(target.id());
            if (target.tool() == ChartNotes.PIN && !player.isCreative()) {
                var pin = new ItemStack(PirateMaps.MAP_PIN.get());
                if (!target.label().isBlank()) pin.set(DataComponents.CUSTOM_NAME, Component.literal(target.label()));
                pin.set(DataComponents.DYED_COLOR, new net.minecraft.world.item.component.DyedItemColor(ChartArtwork.pigment(target.color()), false));
                if (!player.getInventory().add(pin)) player.drop(pin, false);
            }
            return true;
        }

        int tool = command.tool();
        if (tool < ChartNotes.PIN || tool > ChartNotes.CLUE || command.color() > 15 || command.width() < 0
                || command.width() > (tool == ChartNotes.QUILL ? ChartNotes.SIZES.length - 1 : 2)) return false;
        if (command.action() == REVISE && (target == null || target.layer() != command.layer()
                || tool != target.tool() || tool == ChartNotes.BRUSH || tool == ChartNotes.STAMP)) return false;
        if (command.action() != PLACE && command.action() != REVISE) return false;

        var points = command.points();
        if (points.isEmpty() || (tool != ChartNotes.BRUSH && points.size() != 1)) return false;
        var anchor = command.action() == REVISE && tool != ChartNotes.QUILL ? target.anchor() : points.getFirst();
        for (var point : points) {
            if (Math.abs(point.x() - command.centerX()) > 38 || Math.abs(point.z() - command.centerZ()) > 38) return false;
        }
        if ((command.action() == PLACE || tool == ChartNotes.QUILL) && !map.sheet().contains(anchor.x(), anchor.z())) return false;

        String label = command.label().replaceAll("[\\p{Cc}\\p{Cf}]", "").strip();
        if ((tool == ChartNotes.QUILL || tool == ChartNotes.CLUE) && label.isBlank()) return false;
        if (label.length() > (tool == ChartNotes.CLUE ? ChartNotes.CLUE_LENGTH : ChartNotes.LABEL_LENGTH)) return false;
        if (tool == ChartNotes.STAMP) label = "";
        var toolItem = switch (tool) {
            case ChartNotes.PIN -> PirateMaps.MAP_PIN.get();
            case ChartNotes.BRUSH -> PirateMaps.MAP_BRUSH.get();
            default -> PirateMaps.MAP_QUILL.get();
        };
        ItemStack stack = find(player, item -> item.is(toolItem));
        if (!player.isCreative() && stack.isEmpty() && (tool != ChartNotes.PIN || command.action() == PLACE)) {
            player.displayClientMessage(Component.translatable("screen.pirate_maps.need_tool", toolItem.getDescription()), true);
            return false;
        }
        if (tool == ChartNotes.PIN && command.action() == PLACE && label.isBlank() && stack.has(DataComponents.CUSTOM_NAME)) {
            String name = stack.getHoverName().getString();
            label = name.substring(0, Math.min(name.length(), ChartNotes.LABEL_LENGTH));
        }
        var painted = ChartNotes.paint(tool, command.width(), label, tool == ChartNotes.BRUSH ? points : java.util.List.of(anchor))
                .intersect(map.sheet());
        if (painted.isEmpty()) {
            if (tool != ChartNotes.PIN) return false;
            painted = target == null ? painted : target.ink();
        }
        if (!player.isCreative()) {
            if (tool == ChartNotes.PIN && command.action() == PLACE) stack.shrink(1);
            int ink = tool == ChartNotes.STAMP ? 6 : label.codePointCount(0, label.length());
            if ((tool == ChartNotes.QUILL || tool == ChartNotes.CLUE || tool == ChartNotes.STAMP) && !spend(player, "quill", ink, 72,
                    item -> item.is(PirateMaps.INK))) return false;
            if (tool == ChartNotes.BRUSH) {
                int color = command.color();
                int units = 1;
                for (int i = 1; i < points.size(); i++) {
                    var a = points.get(i - 1);
                    var b = points.get(i);
                    units += (int) Math.ceil(Math.hypot(b.x() - a.x(), b.z() - a.z()) * 4 * (command.width() + 1));
                }
                if (!spend(player, "brush_" + color, units, 144,
                        item -> item.is(DyeItem.byColor(DyeColor.byId(color))))) return false;
            }
        }
        UUID noteId = command.action() == PLACE ? UUID.randomUUID() : target.id();
        int color = tool == ChartNotes.PIN && command.action() == REVISE ? target.color() : command.color();
        map.notes.put(new ChartNotes.Note(noteId, target == null ? author : target.author(), tool, command.layer(), color,
                label, anchor, painted, tool == ChartNotes.QUILL ? command.width() : 0));
        return true;
    }

    private static boolean spend(ServerPlayer player, String type, int units, int perItem, Predicate<ItemStack> matches) {
        var state = player.getPersistentData();
        String key = "pirate_maps_art_" + type;
        int credit = state.getInt(key);
        int required = Math.ceilDiv(Math.max(0, units - credit), perItem);
        var inventory = player.getInventory();
        int available = 0;
        for (int slot = 0; required > available && slot < inventory.getContainerSize(); slot++) {
            var stack = inventory.getItem(slot);
            if (matches.test(stack)) available += stack.getCount();
        }
        if (available < required) {
            player.displayClientMessage(Component.translatable("screen.pirate_maps.need_pigment"), true);
            return false;
        }
        int remaining = required;
        for (int slot = 0; remaining > 0 && slot < inventory.getContainerSize(); slot++) {
            var stack = inventory.getItem(slot);
            if (!matches.test(stack)) continue;
            int used = Math.min(remaining, stack.getCount());
            stack.shrink(used);
            remaining -= used;
        }
        state.putInt(key, credit + required * perItem - units);
        return true;
    }

    private static ItemStack find(ServerPlayer player, Predicate<ItemStack> matches) {
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (matches.test(stack)) return stack;
        }
        return ItemStack.EMPTY;
    }
}
