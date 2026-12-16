package br.com.toin.piratemaps;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

final class ChartOverlayNetwork {
    private static final int MAX_PRIVATE_MARKS = 512;
    private static final String LAST_REQUEST = "pirate_maps_last_overlay_request";
    static Consumer<Overlay> receive = packet -> {};

    static void register(PayloadRegistrar registrar) {
        registrar.playToServer(Request.TYPE, Request.CODEC, (query, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) send(player, query);
        }));
        registrar.playToClient(Overlay.TYPE, Overlay.CODEC, (overlay, context) -> context.enqueueWork(() -> receive.accept(overlay)));
    }

    private static void send(ServerPlayer player, Request request) {
        if (request.left() >= request.right() || request.top() >= request.bottom()) return;
        if (!(player.serverLevel().getEntity(request.mount()) instanceof MountedChart mounted)
                || !request.id().equals(mounted.chartId()) || !ChartMounts.withinDistance(player, mounted, 128)) return;
        var tags = player.getPersistentData();
        long tick = player.serverLevel().getServer().overworld().getGameTime();
        if (tags.contains(LAST_REQUEST) && tick - tags.getLong(LAST_REQUEST) < 2) return;
        tags.putLong(LAST_REQUEST, tick);
        var map = MapLibrary.in(player.serverLevel()).get(request.id());
        if (!mounted.current(map)) return;
        var requested = new MapDocument.Bounds(request.left(), request.top(), request.right(), request.bottom());
        var view = map.paper.intersection(requested);
        if (view.isEmpty()) return;
        var active = view.get();
        var deaths = map.landmarks.values().stream().filter(marker -> marker.layer() == MapDocument.SURFACE
                && marker.icon().equals("death") && marker.type().startsWith(player.getUUID() + "/")
                && active.contains(Math.floorDiv(marker.x(), MapDocument.CELL_SIZE), Math.floorDiv(marker.z(), MapDocument.CELL_SIZE)))
                .limit(MAX_PRIVATE_MARKS).toList();
        PacketDistributor.sendToPlayer(player, new Overlay(request.mount(), deaths, ChartPositions.visible(player, map, active)));
        ChartShipNetwork.send(player, map, active, true);
    }

    record Request(UUID id, int mount, int left, int top, int right, int bottom) implements CustomPacketPayload {
        static final Type<Request> TYPE = new Type<>(PirateMaps.key("overlay_request"));
        static final StreamCodec<FriendlyByteBuf, Request> CODEC = StreamCodec.of((buf, packet) -> {
            buf.writeUUID(packet.id);
            buf.writeVarInt(packet.mount);
            buf.writeInt(packet.left);
            buf.writeInt(packet.top);
            buf.writeInt(packet.right);
            buf.writeInt(packet.bottom);
        }, buf -> new Request(buf.readUUID(), buf.readVarInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt()));
        @Override public Type<Request> type() { return TYPE; }
    }

    record Overlay(int mount, List<MapDocument.Landmark> deaths,
                   List<ChartPositions.Mark> players) implements CustomPacketPayload {
        static final Type<Overlay> TYPE = new Type<>(PirateMaps.key("overlay"));
        static final StreamCodec<FriendlyByteBuf, Overlay> CODEC = StreamCodec.of((buf, packet) -> {
            buf.writeVarInt(packet.mount);
            buf.writeCollection(packet.deaths, (out, marker) -> {
                out.writeUtf(marker.type(), 300);
                out.writeInt(marker.x());
                out.writeInt(marker.z());
            });
            ChartPositions.writeMarks(buf, packet.players);
        }, buf -> new Overlay(buf.readVarInt(), buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, MAX_PRIVATE_MARKS),
                in -> new MapDocument.Landmark("death", in.readUtf(300), in.readInt(), in.readInt(), MapDocument.SURFACE)),
                ChartPositions.readMarks(buf)));
        @Override public Type<Overlay> type() { return TYPE; }
    }
}
