package br.com.toin.piratemaps;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.DyeColor;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

final class ChartWaypoints {
    static final int INPUT_LIMIT = 256;
    private static final String PREFIX = "xaero-waypoint:";
    private static final DyeColor[] DYES = {
            DyeColor.BLACK, DyeColor.BLUE, DyeColor.GREEN, DyeColor.CYAN,
            DyeColor.RED, DyeColor.PURPLE, DyeColor.ORANGE, DyeColor.LIGHT_GRAY,
            DyeColor.GRAY, DyeColor.BLUE, DyeColor.LIME, DyeColor.LIGHT_BLUE,
            DyeColor.RED, DyeColor.MAGENTA, DyeColor.YELLOW, DyeColor.WHITE
    };
    static Consumer<Reply> receive = reply -> {};

    static void register(PayloadRegistrar registrar) {
        registrar.playToServer(Request.TYPE, Request.CODEC, (request, context) -> context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            var result = Result.ACCESS;
            if (MapNetwork.hasChart(player, request.chart()) || ChartMounts.nearbyChart(player, request.chart()) != null) {
                var library = MapLibrary.in(player.serverLevel());
                var map = library.get(request.chart());
                if (map != null) {
                    result = importWaypoint(player, map, request.text());
                    if (result == Result.DONE) library.setDirty();
                }
            }
            PacketDistributor.sendToPlayer(player, new Reply(request.chart(), result));
        }));
        registrar.playToClient(Reply.TYPE, Reply.CODEC, (reply, context) -> context.enqueueWork(() -> receive.accept(reply)));
    }

    static Result importWaypoint(ServerPlayer player, MapDocument map, String text) {
        if (player.isSpectator() || !map.ownership.canEdit(player.getUUID())) return Result.ACCESS;
        var waypoint = parse(text, PirateMaps.dimension(player.level()));
        if (waypoint == null) return Result.FORMAT;
        if (!map.dimension.equals(waypoint.dimension())) return Result.DIMENSION;
        var point = new PaperShape.Point((waypoint.x() + 0.5) / MapDocument.CELL_SIZE,
                (waypoint.z() + 0.5) / MapDocument.CELL_SIZE);
        if (!map.sheet().contains(point.x(), point.z())) return Result.OUTSIDE;
        if (map.notes.entries.values().stream().anyMatch(note -> note.tool() == ChartNotes.PIN
                && note.layer() == MapDocument.SURFACE && note.anchor().equals(point) && note.label().equals(waypoint.name()))) {
            return Result.DUPLICATE;
        }
        var command = new MapNetwork.EditNote(map.id, ChartNoteCommands.PLACE, null, ChartNotes.PIN, waypoint.color(),
                0, waypoint.name(), MapDocument.SURFACE, Math.floorDiv(waypoint.x(), MapDocument.CELL_SIZE),
                Math.floorDiv(waypoint.z(), MapDocument.CELL_SIZE), List.of(point));
        return ChartNoteCommands.edit(player, map, command) ? Result.DONE : Result.NEED_PIN;
    }

    static Waypoint parse(String text, String currentDimension) {
        if (text.length() > INPUT_LIMIT) return null;
        text = text.strip().replaceFirst("^x%[a-z]+:", "");
        if (!text.startsWith(PREFIX)) return null;
        var fields = text.substring(PREFIX.length()).split(":", 9);
        if (fields.length < 8) return null;
        String name = fields[0].replace("^col^", ":").replaceAll("[\\p{Cc}\\p{Cf}]", "").strip();
        if (name.isBlank() || name.length() > ChartNotes.LABEL_LENGTH) return null;
        try {
            int x = Integer.parseInt(fields[2]);
            if (!fields[3].equals("~")) Integer.parseInt(fields[3]);
            int z = Integer.parseInt(fields[4]);
            if (Math.abs((long) x) >= 30_000_000 || Math.abs((long) z) >= 30_000_000) return null;
            int color = Integer.parseInt(fields[5]);
            var dimension = fields.length == 8 || fields[8].isBlank() ? currentDimension : dimension(fields[8]);
            return dimension == null ? null : new Waypoint(name, x, z, DYES[Math.floorMod(Math.max(0, color), 16)].getId(), dimension);
        } catch (NumberFormatException error) {
            return null;
        }
    }

    private static String dimension(String name) {
        if (!name.startsWith("Internal-")) return null;
        String key = name.substring("Internal-".length());
        if (key.endsWith("-waypoints")) key = key.substring(0, key.length() - "-waypoints".length());
        return switch (key) {
            case "overworld" -> "minecraft:overworld";
            case "the-nether" -> "minecraft:the_nether";
            case "the-end" -> "minecraft:the_end";
            default -> {
                key = key.replace("^col^", ":");
                var id = key.contains(":") ? ResourceLocation.tryParse(key) : null;
                yield id == null ? null : id.toString();
            }
        };
    }

    enum Result { DONE, FORMAT, ACCESS, DIMENSION, OUTSIDE, DUPLICATE, NEED_PIN }

    record Waypoint(String name, int x, int z, int color, String dimension) {}

    record Request(UUID chart, String text) implements CustomPacketPayload {
        static final Type<Request> TYPE = new Type<>(PirateMaps.key("waypoint_import"));
        static final StreamCodec<FriendlyByteBuf, Request> CODEC = StreamCodec.of((buf, packet) -> {
            buf.writeUUID(packet.chart);
            buf.writeUtf(packet.text, INPUT_LIMIT);
        }, buf -> new Request(buf.readUUID(), buf.readUtf(INPUT_LIMIT)));
        @Override public Type<Request> type() { return TYPE; }
    }

    record Reply(UUID chart, Result result) implements CustomPacketPayload {
        static final Type<Reply> TYPE = new Type<>(PirateMaps.key("waypoint_reply"));
        static final StreamCodec<FriendlyByteBuf, Reply> CODEC = StreamCodec.of((buf, packet) -> {
            buf.writeUUID(packet.chart);
            buf.writeEnum(packet.result);
        }, buf -> new Reply(buf.readUUID(), buf.readEnum(Result.class)));
        @Override public Type<Reply> type() { return TYPE; }
    }
}
