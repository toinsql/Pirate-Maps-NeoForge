package br.com.toin.piratemaps;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

final class ArtworkNetwork {
    private static final int MAX_IMAGE_BYTES = 800_000;
    private static final int MAX_PINS = 8192;
    private static final String LAST_TICK = "pirate_maps_artwork_tick";
    private static final String REQUESTS = "pirate_maps_artwork_requests";
    private static final int REQUESTS_PER_TICK = 4;
    private static final byte[] UNCHANGED = new byte[0];
    private static final AtomicLong RASTER_IDS = new AtomicLong();
    private static final WeakHashMap<MinecraftServer, LinkedHashMap<Section, Raster>> TEXTURES = new WeakHashMap<>();
    static Consumer<Picture> receive = packet -> {};

    static Consumer<Held> receiveHeld = packet -> {};

    record Held(UUID id, MapDocument.Bounds paper, long revision, long notes, String dimension) implements CustomPacketPayload {
        static final Type<Held> TYPE = new Type<>(PirateMaps.key("held_chart"));
        static final StreamCodec<FriendlyByteBuf, Held> CODEC = StreamCodec.of((buf, packet) -> {
            buf.writeUUID(packet.id);
            buf.writeInt(packet.paper.minX()).writeInt(packet.paper.minZ());
            buf.writeInt(packet.paper.maxX()).writeInt(packet.paper.maxZ());
            buf.writeLong(packet.revision).writeLong(packet.notes);
            buf.writeUtf(packet.dimension);
        }, buf -> new Held(buf.readUUID(), new MapDocument.Bounds(buf.readInt(), buf.readInt(), buf.readInt(),
                buf.readInt()), buf.readLong(), buf.readLong(), buf.readUtf()));
        @Override public Type<Held> type() { return TYPE; }
    }

    static void register(PayloadRegistrar registrar) {
        registrar.playToClient(Held.TYPE, Held.CODEC, (held, context) -> context.enqueueWork(() -> receiveHeld.accept(held)));
        registrar.playToServer(Request.TYPE, Request.CODEC, (request, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) send(player, request);
        }));
        registrar.playToClient(Picture.TYPE, Picture.CODEC, (picture, context) -> context.enqueueWork(() -> receive.accept(picture)));
    }

    private static void send(ServerPlayer player, Request request) {
        var tile = request.tile();
        if (!tile.valid()) return;
        if (request.mount() == 0) {
            if (!MapNetwork.hasChart(player, request.id()) && ChartMounts.nearbyChart(player, request.id()) == null) return;
        } else {
            if (!(player.serverLevel().getEntity(request.mount()) instanceof MountedChart entity)
                    || !request.id().equals(entity.chartId())
                    || !ChartMounts.withinDistance(player, entity, 128)
                    || !entity.current(MapLibrary.in(player.serverLevel()).get(request.id()))) return;
        }
        var tag = player.getPersistentData();
        long tick = player.serverLevel().getServer().overworld().getGameTime();
        if (tag.getLong(LAST_TICK) != tick) {
            tag.putLong(LAST_TICK, tick);
            tag.putInt(REQUESTS, 0);
        }
        int requests = tag.getInt(REQUESTS);
        if (requests >= REQUESTS_PER_TICK) return;
        tag.putInt(REQUESTS, requests + 1);
        var map = MapLibrary.in(player.serverLevel()).get(request.id());
        if (map == null) return;
        var bounds = tile.bounds();
        if (map.paper.intersection(bounds).isEmpty()) return;
        var key = new Section(map.id, tile);
        Raster raster;
        synchronized (TEXTURES) {
            var cache = TEXTURES.computeIfAbsent(player.getServer(), ignored -> new LinkedHashMap<>(64, 0.75F, true));
            raster = refresh(map, tile, cache.get(key));
            cache.put(key, raster);
            if (cache.size() > 192) cache.pollFirstEntry();
        }
        var pins = new ArrayList<Pin>();
        for (var note : map.notes.entries.values()) {
            if (note.tool() != ChartNotes.PIN || note.layer() != MapDocument.SURFACE) continue;
            if (!bounds.contains((int) Math.floor(note.anchor().x()), (int) Math.floor(note.anchor().z()))) continue;
            pins.add(new Pin(note.anchor().x(), note.anchor().z(), note.color()));
            if (pins.size() >= MAX_PINS) break;
        }
        byte[] image = request.raster() == raster.id() ? UNCHANGED : raster.image();
        PacketDistributor.sendToPlayer(player, new Picture(map.id, tile, map.revision, map.notes.revision,
                raster.id(), image, pins));
    }

    static Raster refresh(MapDocument map, int x, int z, Raster prior) {
        return refresh(map, new ChartTile(x, z, 0), prior);
    }

    static Raster refresh(MapDocument map, ChartTile tile, Raster prior) {
        long terrain = map.revision, notes = map.notes.revision;
        if (prior != null && prior.revision() == terrain && prior.notes() == notes) return prior;
        var inputs = tile.level() <= 3 ? ChartArtwork.inputs(map, tile) : null;
        if (prior != null && inputs != null && inputs.equals(prior.inputs())) {
            return new Raster(prior.id(), terrain, notes, inputs, prior.image());
        }
        return new Raster(RASTER_IDS.incrementAndGet(), terrain, notes, inputs, ChartArtwork.section(map, tile));
    }

    private record Section(UUID id, ChartTile tile) {}

    record Raster(long id, long revision, long notes, ChartArtwork.Inputs inputs, byte[] image) {}

    record Pin(double x, double z, int color) {}

    private static void writeTile(FriendlyByteBuf buf, ChartTile tile) {
        buf.writeInt(tile.x());
        buf.writeInt(tile.z());
        buf.writeByte(tile.level());
    }

    private static ChartTile readTile(FriendlyByteBuf buf) {
        return new ChartTile(buf.readInt(), buf.readInt(), buf.readUnsignedByte());
    }

    record Request(UUID id, int mount, ChartTile tile, long raster) implements CustomPacketPayload {
        static final Type<Request> TYPE = new Type<>(PirateMaps.key("artwork_request"));
        static final StreamCodec<FriendlyByteBuf, Request> CODEC = StreamCodec.of((buf, packet) -> {
            buf.writeUUID(packet.id);
            buf.writeVarInt(packet.mount);
            writeTile(buf, packet.tile);
            buf.writeVarLong(packet.raster);
        }, buf -> new Request(buf.readUUID(), buf.readVarInt(), readTile(buf), buf.readVarLong()));
        @Override public Type<Request> type() { return TYPE; }
    }

    record Picture(UUID id, ChartTile tile, long revision, long notes, long raster, byte[] image, List<Pin> pins) implements CustomPacketPayload {
        static final Type<Picture> TYPE = new Type<>(PirateMaps.key("artwork_picture"));
        static final StreamCodec<FriendlyByteBuf, Picture> CODEC = StreamCodec.of((buf, packet) -> {
            buf.writeUUID(packet.id);
            writeTile(buf, packet.tile);
            buf.writeLong(packet.revision);
            buf.writeLong(packet.notes);
            buf.writeVarLong(packet.raster);
            buf.writeByteArray(packet.image);
            buf.writeCollection(packet.pins, (out, pin) -> {
                out.writeDouble(pin.x());
                out.writeDouble(pin.z());
                out.writeByte(pin.color());
            });
        }, buf -> new Picture(buf.readUUID(), readTile(buf), buf.readLong(), buf.readLong(), buf.readVarLong(),
                buf.readByteArray(MAX_IMAGE_BYTES), buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, MAX_PINS),
                        in -> new Pin(in.readDouble(), in.readDouble(), in.readUnsignedByte()))));
        @Override public Type<Picture> type() { return TYPE; }
    }
}
