package br.com.toin.piratemaps;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

final class MapNetwork {
    private static final int MAX_RADIUS = 36;
    private static final int MAX_VISIBLE_MARKERS = 512;
    static final int COPY = 0;
    static final int CUT = 1;
    static final int FILL = 2;
    static final int MAX_VERTICES = 128;
    private static final int MAX_COORDINATE = 2_000_000;
    private static final String LAST_VIEW_REQUEST = "pirate_maps_last_view_request";
    static Consumer<Snapshot> receiveSnapshot = packet -> {};
    static Consumer<NotesBatch> receiveNotes = packet -> {};
    static Consumer<JoinStatus> receiveJoinStatus = packet -> {};
    private static final java.util.Map<ServerPlayer, NoteWindow> NOTE_WINDOWS = new java.util.WeakHashMap<>();

    static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("18");
        ArtworkNetwork.register(registrar);
        ChartOverlayNetwork.register(registrar);
        ChartShipNetwork.register(registrar);
        ChartCrew.register(registrar);
        ChartPositions.register(registrar);
        ChartWaypoints.register(registrar);
        registrar.playToServer(OpenHeld.TYPE, OpenHeld.CODEC, (packet, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player && canRequest(player)) {
                var map = PirateMaps.openDocument(player, PirateMaps.selectedChart(player));
                if (map != null) open(player, map);
            }
        }));
        registrar.playToServer(View.TYPE, View.CODEC, (packet, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player && canRequest(player)
                    && (hasChart(player, packet.id()) || ChartMounts.nearbyChart(player, packet.id()) != null)) {
                var map = MapLibrary.in(player.serverLevel()).get(packet.id());
                if (map != null) send(player, map, packet.x(), packet.z(), packet.layer(), false,
                        Cartography.atTable(player, map.id), packet.visible(), packet.cursor());
            }
        }));
        registrar.playToServer(EraseDeath.TYPE, EraseDeath.CODEC, (packet, ctx) -> ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player) || player.isSpectator() || !packet.marker().startsWith(player.getUUID() + "/")) return;
            if (!hasChart(player, packet.id()) && ChartMounts.nearbyChart(player, packet.id()) == null) return;
            var library = MapLibrary.in(player.serverLevel());
            var map = library.get(packet.id());
            if (map != null && !map.readOnly && map.landmarks.values().removeIf(marker -> marker.icon().equals("death") && packet.marker().equals(marker.type()))) {
                map.revision++;
                library.setDirty();
            }
        }));
        registrar.playToServer(Resize.TYPE, Resize.CODEC, (packet, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player && hasChart(player, packet.id())) {
                var map = MapLibrary.in(player.serverLevel()).get(packet.id());
                if (map != null && Cartography.expand(player, map, packet)) {
                    player.playNotifySound(SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 0.6F, 0.87F);
                    send(player, map, packet.centerX(), packet.centerZ(), packet.layer(), false, true);
                }
            }
        }));
        registrar.playToServer(EditPaper.TYPE, EditPaper.CODEC, (packet, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player && hasChart(player, packet.id())) {
                var map = MapLibrary.in(player.serverLevel()).get(packet.id());
                if (map != null && Cartography.editPaper(player, map, packet)) {
                    var sound = packet.action() == CUT ? SoundEvents.SHEEP_SHEAR : SoundEvents.BOOK_PAGE_TURN;
                    player.playNotifySound(sound, SoundSource.PLAYERS, 0.55F, 1.05F);
                    send(player, map, packet.centerX(), packet.centerZ(), packet.layer(), false, true);
                }
            }
        }));
        registrar.playToServer(JoinPaper.TYPE, JoinPaper.CODEC, (packet, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) {
                var map = MapLibrary.in(player.serverLevel()).get(packet.id());
                if (map == null) return;
                var result = Cartography.join(player, map, packet.fragment());
                if (result == Cartography.JoinResult.DONE) {
                    player.playNotifySound(SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 0.6F, 0.77F);
                    send(player, map, packet.x(), packet.z(), MapDocument.SURFACE, false, true);
                }
                PacketDistributor.sendToPlayer(player, new JoinStatus(map.id, result));
            }
        }));
        registrar.playToServer(EditNote.TYPE, EditNote.CODEC, (packet, ctx) -> ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player) || Math.abs((long) packet.centerX()) > MAX_COORDINATE
                    || Math.abs((long) packet.centerZ()) > MAX_COORDINATE) return;
            if (!hasChart(player, packet.id()) && ChartMounts.nearbyChart(player, packet.id()) == null) return;
            var library = MapLibrary.in(player.serverLevel());
            var map = library.get(packet.id());
            if (map != null && ChartNoteCommands.edit(player, map, packet)) {
                if ((packet.action() == ChartNoteCommands.PLACE || packet.action() == ChartNoteCommands.REVISE)
                        && packet.tool() >= ChartNotes.BRUSH && packet.tool() <= ChartNotes.CLUE) {
                    float pitch = packet.tool() == ChartNotes.BRUSH ? 0.94F : 1.65F;
                    player.playNotifySound(SoundEvents.BRUSH_GENERIC, SoundSource.PLAYERS, 0.43F, pitch);
                }
                library.setDirty();
                sendNotes(player, map, packet.centerX(), packet.centerZ(), packet.layer(), true);
            }
        }));
        registrar.playToClient(Snapshot.TYPE, Snapshot.CODEC, (packet, ctx) -> ctx.enqueueWork(() -> receiveSnapshot.accept(packet)));
        registrar.playToClient(NotesBatch.TYPE, NotesBatch.CODEC, (packet, ctx) -> ctx.enqueueWork(() -> receiveNotes.accept(packet)));
        registrar.playToClient(JoinStatus.TYPE, JoinStatus.CODEC, (packet, ctx) -> ctx.enqueueWork(() -> receiveJoinStatus.accept(packet)));
    }

    private static boolean canRequest(ServerPlayer player) {
        long now = player.serverLevel().getServer().overworld().getGameTime();
        var tag = player.getPersistentData();
        if (tag.contains(LAST_VIEW_REQUEST) && now - tag.getLong(LAST_VIEW_REQUEST) < 4) return false;
        tag.putLong(LAST_VIEW_REQUEST, now);
        return true;
    }

    static boolean hasChart(ServerPlayer player, UUID id) {
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); ++slot) {
            if (id.equals(PirateMaps.mapId(inventory.getItem(slot)))) return true;
        }
        return false;
    }

    static void open(ServerPlayer player, MapDocument map) {
        open(player, map, false);
    }

    static void openBench(ServerPlayer player, MapDocument map, BlockPos table) {
        Cartography.begin(player, map, table);
        open(player, map, true);
    }

    static void openMounted(ServerPlayer player, MapDocument map, MountedChart entity) {
        ChartMounts.remember(player, entity);
        open(player, map, false);
    }

    private static void open(ServerPlayer player, MapDocument map, boolean bench) {
        boolean sameDimension = map.dimension.equals(PirateMaps.dimension(player.level()));
        int x = Math.floorDiv(player.getBlockX(), MapDocument.CELL_SIZE);
        int z = Math.floorDiv(player.getBlockZ(), MapDocument.CELL_SIZE);
        if (!sameDimension || !map.paper.contains(x, z)) {
            x = map.paper.minX() + (map.paper.maxX() - map.paper.minX()) / 2;
            z = map.paper.minZ() + (map.paper.maxZ() - map.paper.minZ()) / 2;
        }
        player.playNotifySound(SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 0.56F, 1.02F);
        send(player, map, x, z, MapDocument.SURFACE, true, bench);
    }

    private static void send(ServerPlayer player, MapDocument map, int x, int z, int layer, boolean open, boolean bench) {
        send(player, map, x, z, layer, open, bench, null, null);
    }

    private static void send(ServerPlayer player, MapDocument map, int x, int z, int layer, boolean open, boolean bench,
                             MapDocument.Bounds visible, Vertex cursor) {
        if (layer != MapDocument.SURFACE || x < -MAX_COORDINATE || x > MAX_COORDINATE || z < -MAX_COORDINATE || z > MAX_COORDINATE) return;
        var paper = map.paper;
        var viewport = paper.intersection(visible == null
                ? new MapDocument.Bounds(x - MAX_RADIUS, z - MAX_RADIUS, x + MAX_RADIUS, z + MAX_RADIUS) : visible);
        List<MapDocument.Landmark> landmarks = viewport.map(bounds -> visibleLandmarks(player, map, bounds)).orElseGet(List::of);
        List<ChartPositions.Mark> players = viewport.isPresent() ? ChartPositions.visible(player, map, viewport.get()) : List.of();
        boolean editor = map.writable(player.getUUID());
        PacketDistributor.sendToPlayer(player, new Snapshot(map.id, open, bench && editor,
                editor && !player.isSpectator(), !map.readOnly && !player.isSpectator() && map.ownership.controller().equals(player.getUUID()),
                ChartPositions.canEnable(player, map.id), map.positionShares.contains(player.getUUID()),
                map.dimension, paper, map.revision, map.notes.revision, x, z, layer,
                biomeUnderCursor(map, viewport.orElse(null), cursor), landmarks, players));
        ChartShipNetwork.send(player, map, viewport.orElse(null), false);
        sendNotes(player, map, x, z, layer, open);
    }

    static CursorBiome biomeUnderCursor(MapDocument map, MapDocument.Bounds viewport, Vertex cursor) {
        if (cursor == null || viewport == null || !viewport.contains(cursor.x(), cursor.z())) return null;
        var cell = new MapDocument.Cell(cursor.x(), cursor.z(), MapDocument.SURFACE);
        var seen = map.covers(cell) ? map.terrain.get(cell) : null;
        return new CursorBiome(cursor, seen == null ? "" : seen.biome());
    }

    static List<MapDocument.Landmark> visibleLandmarks(ServerPlayer player, MapDocument map, MapDocument.Bounds bounds) {
        return map.landmarks.values().stream().filter(marker -> marker.layer() == MapDocument.SURFACE
                && (!marker.icon().equals("death") || marker.type().startsWith(player.getUUID() + "/"))
                && bounds.contains(Math.floorDiv(marker.x(), MapDocument.CELL_SIZE), Math.floorDiv(marker.z(), MapDocument.CELL_SIZE)))
                .limit(MAX_VISIBLE_MARKERS).toList();
    }

    private static void sendNotes(ServerPlayer player, MapDocument map, int x, int z, int layer, boolean force) {
        var window = new NoteWindow(map.id, Math.floorDiv(x, 8), Math.floorDiv(z, 8), layer, map.notes.revision);
        if (window.equals(NOTE_WINDOWS.put(player, window)) && !force) return;
        int range = MAX_RADIUS + 8;
        var visible = new MapDocument.Bounds(window.x() * 8 - range, window.z() * 8 - range,
                window.x() * 8 + range, window.z() * 8 + range);
        var group = new ArrayList<ChartNotes.Note>();
        boolean first = true;
        for (var note : map.notes.entries.values()) {
            if (note.layer() != layer || note.ink().isEmpty() || note.ink().bounds().intersection(visible).isEmpty()) continue;
            group.add(note);
            if (group.size() < NotesBatch.SIZE) continue;
            PacketDistributor.sendToPlayer(player, new NotesBatch(map.id, layer, first, List.copyOf(group)));
            group.clear();
            first = false;
        }
        if (first || !group.isEmpty()) PacketDistributor.sendToPlayer(player, new NotesBatch(map.id, layer, first, group));
    }

    private record NoteWindow(UUID id, int x, int z, int layer, long revision) {}

    record EditNote(UUID id, int action, UUID note, int tool, int color, int width, String label, int layer,
                    int centerX, int centerZ, List<PaperShape.Point> points) implements CustomPacketPayload {
        static final Type<EditNote> TYPE = new Type<>(PirateMaps.key("edit_note"));
        static final StreamCodec<FriendlyByteBuf, EditNote> CODEC = StreamCodec.of((buf, packet) -> {
            buf.writeUUID(packet.id);
            buf.writeByte(packet.action);
            buf.writeNullable(packet.note, (out, value) -> out.writeUUID(value));
            buf.writeByte(packet.tool);
            buf.writeByte(packet.color);
            buf.writeByte(packet.width);
            buf.writeUtf(packet.label, ChartNotes.CLUE_LENGTH);
            buf.writeInt(packet.layer);
            buf.writeInt(packet.centerX);
            buf.writeInt(packet.centerZ);
            buf.writeCollection(packet.points, (out, point) -> {
                out.writeInt((int) Math.round(point.x() * 256));
                out.writeInt((int) Math.round(point.z() * 256));
            });
        }, buf -> new EditNote(buf.readUUID(), buf.readUnsignedByte(), buf.readNullable(in -> in.readUUID()),
                buf.readUnsignedByte(), buf.readUnsignedByte(), buf.readUnsignedByte(), buf.readUtf(ChartNotes.CLUE_LENGTH),
                buf.readInt(), buf.readInt(), buf.readInt(), buf.readCollection(
                FriendlyByteBuf.limitValue(ArrayList::new, ChartNotes.MAX_POINTS),
                in -> new PaperShape.Point(in.readInt() / 256.0, in.readInt() / 256.0))));
        @Override public Type<EditNote> type() { return TYPE; }
    }

    record NotesBatch(UUID id, int layer, boolean first, List<ChartNotes.Note> notes) implements CustomPacketPayload {
        private static final int SIZE = 8;
        static final Type<NotesBatch> TYPE = new Type<>(PirateMaps.key("notes_batch"));
        static final StreamCodec<FriendlyByteBuf, NotesBatch> CODEC = StreamCodec.of((buf, packet) -> {
            buf.writeUUID(packet.id);
            buf.writeInt(packet.layer);
            buf.writeBoolean(packet.first);
            var tag = new CompoundTag();
            tag.put("notes", MapLibrary.writeNotes(packet.notes));
            buf.writeNbt(tag);
        }, buf -> {
            UUID id = buf.readUUID();
            int layer = buf.readInt();
            boolean first = buf.readBoolean();
            var tag = buf.readNbt();
            var notes = tag == null ? List.<ChartNotes.Note>of() : MapLibrary.readNotes(tag.getList("notes", Tag.TAG_COMPOUND));
            return new NotesBatch(id, layer, first, notes);
        });
        @Override public Type<NotesBatch> type() { return TYPE; }
    }

    record OpenHeld() implements CustomPacketPayload {
        static final Type<OpenHeld> TYPE = new Type<>(PirateMaps.key("open_held"));
        static final StreamCodec<FriendlyByteBuf, OpenHeld> CODEC = StreamCodec.unit(new OpenHeld());
        @Override public Type<OpenHeld> type() { return TYPE; }
    }

    record View(UUID id, int x, int z, int layer, MapDocument.Bounds visible, Vertex cursor) implements CustomPacketPayload {
        static final Type<View> TYPE = new Type<>(PirateMaps.key("view"));
        static final StreamCodec<FriendlyByteBuf, View> CODEC = StreamCodec.of((buf, packet) -> {
            buf.writeUUID(packet.id);
            buf.writeInt(packet.x);
            buf.writeInt(packet.z);
            buf.writeInt(packet.layer);
            buf.writeNullable(packet.visible, MapNetwork::writeBounds);
            buf.writeNullable(packet.cursor, MapNetwork::writeVertex);
        }, buf -> new View(buf.readUUID(), buf.readInt(), buf.readInt(), buf.readInt(),
                buf.readNullable(MapNetwork::readBounds), buf.readNullable(MapNetwork::readVertex)));
        @Override public Type<View> type() { return TYPE; }
    }

    record EraseDeath(UUID id, String marker) implements CustomPacketPayload {
        static final Type<EraseDeath> TYPE = new Type<>(PirateMaps.key("erase_death"));
        static final StreamCodec<FriendlyByteBuf, EraseDeath> CODEC = StreamCodec.of((buf, packet) -> {
            buf.writeUUID(packet.id);
            buf.writeUtf(packet.marker, 80);
        }, buf -> new EraseDeath(buf.readUUID(), buf.readUtf(80)));
        @Override public Type<EraseDeath> type() { return TYPE; }
    }

    record Tile(int x, int z, String biome, String symbol) {}

    record CursorBiome(Vertex cell, String key) {}

    private static void writeVertex(FriendlyByteBuf buf, Vertex vertex) {
        buf.writeInt(vertex.x());
        buf.writeInt(vertex.z());
    }

    private static Vertex readVertex(FriendlyByteBuf buf) {
        return new Vertex(buf.readInt(), buf.readInt());
    }

    record JoinPaper(UUID id, UUID fragment, int x, int z) implements CustomPacketPayload {
        static final Type<JoinPaper> TYPE = new Type<>(PirateMaps.key("join_paper"));
        static final StreamCodec<FriendlyByteBuf, JoinPaper> CODEC = StreamCodec.of((buf, packet) -> {
            buf.writeUUID(packet.id);
            buf.writeUUID(packet.fragment);
            buf.writeInt(packet.x);
            buf.writeInt(packet.z);
        }, buf -> new JoinPaper(buf.readUUID(), buf.readUUID(), buf.readInt(), buf.readInt()));
        @Override public Type<JoinPaper> type() { return TYPE; }
    }

    record JoinStatus(UUID id, Cartography.JoinResult result) implements CustomPacketPayload {
        static final Type<JoinStatus> TYPE = new Type<>(PirateMaps.key("join_status"));
        static final StreamCodec<FriendlyByteBuf, JoinStatus> CODEC = StreamCodec.of((buf, packet) -> {
            buf.writeUUID(packet.id);
            buf.writeEnum(packet.result);
        }, buf -> new JoinStatus(buf.readUUID(), buf.readEnum(Cartography.JoinResult.class)));
        @Override public Type<JoinStatus> type() { return TYPE; }
    }

    record Vertex(int x, int z) {}

    record EditPaper(UUID id, long revision, int action, List<Vertex> points, int centerX, int centerZ, int layer)
            implements CustomPacketPayload {
        static final Type<EditPaper> TYPE = new Type<>(PirateMaps.key("edit_paper"));
        static final StreamCodec<FriendlyByteBuf, EditPaper> CODEC = StreamCodec.of((buf, packet) -> {
            buf.writeUUID(packet.id);
            buf.writeLong(packet.revision);
            buf.writeByte(packet.action);
            buf.writeCollection(packet.points, (out, point) -> {
                out.writeInt(point.x());
                out.writeInt(point.z());
            });
            buf.writeInt(packet.centerX);
            buf.writeInt(packet.centerZ);
            buf.writeInt(packet.layer);
        }, buf -> new EditPaper(buf.readUUID(), buf.readLong(), buf.readUnsignedByte(),
                buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, MAX_VERTICES), in -> new Vertex(in.readInt(), in.readInt())),
                buf.readInt(), buf.readInt(), buf.readInt()));
        @Override public Type<EditPaper> type() { return TYPE; }
    }

    record Resize(UUID id, MapDocument.Bounds before, int left, int top, int right, int bottom, int centerX,
                  int centerZ, int layer) implements CustomPacketPayload {
        static final Type<Resize> TYPE = new Type<>(PirateMaps.key("resize"));
        static final StreamCodec<FriendlyByteBuf, Resize> CODEC = StreamCodec.of((buf, packet) -> {
            buf.writeUUID(packet.id);
            writeBounds(buf, packet.before);
            buf.writeInt(packet.left);
            buf.writeInt(packet.top);
            buf.writeInt(packet.right);
            buf.writeInt(packet.bottom);
            buf.writeInt(packet.centerX);
            buf.writeInt(packet.centerZ);
            buf.writeInt(packet.layer);
        }, buf -> new Resize(buf.readUUID(), readBounds(buf), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(),
                buf.readInt(), buf.readInt(), buf.readInt()));
        @Override public Type<Resize> type() { return TYPE; }
    }

    private static MapDocument.Bounds readBounds(FriendlyByteBuf buf) {
        return new MapDocument.Bounds(buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt());
    }

    private static void writeBounds(FriendlyByteBuf buf, MapDocument.Bounds bounds) {
        buf.writeInt(bounds.minX());
        buf.writeInt(bounds.minZ());
        buf.writeInt(bounds.maxX());
        buf.writeInt(bounds.maxZ());
    }

    record Snapshot(UUID id, boolean open, boolean bench, boolean editor, boolean manager, boolean canShare, boolean sharing,
                    String dimension, MapDocument.Bounds paper, long revision, long notes, int centerX, int centerZ,
                    int layer, CursorBiome cursor, List<MapDocument.Landmark> landmarks,
                    List<ChartPositions.Mark> players) implements CustomPacketPayload {
        static final Type<Snapshot> TYPE = new Type<>(PirateMaps.key("snapshot"));
        static final StreamCodec<FriendlyByteBuf, Snapshot> CODEC = StreamCodec.of(Snapshot::write, Snapshot::read);
        @Override public Type<Snapshot> type() { return TYPE; }

        private static void write(FriendlyByteBuf buf, Snapshot packet) {
            buf.writeUUID(packet.id);
            buf.writeBoolean(packet.open);
            buf.writeBoolean(packet.bench);
            buf.writeBoolean(packet.editor);
            buf.writeBoolean(packet.manager);
            buf.writeBoolean(packet.canShare);
            buf.writeBoolean(packet.sharing);
            buf.writeUtf(packet.dimension, 300);
            writeBounds(buf, packet.paper);
            buf.writeLong(packet.revision);
            buf.writeLong(packet.notes);
            buf.writeInt(packet.centerX);
            buf.writeInt(packet.centerZ);
            buf.writeInt(packet.layer);
            buf.writeNullable(packet.cursor, (out, cursor) -> {
                writeVertex(out, cursor.cell());
                out.writeUtf(cursor.key(), 300);
            });
            buf.writeCollection(packet.landmarks, (out, marker) -> {
                out.writeUtf(marker.icon(), 32);
                out.writeUtf(marker.type(), 300);
                out.writeInt(marker.x());
                out.writeInt(marker.z());
            });
            ChartPositions.writeMarks(buf, packet.players);
        }

        private static Snapshot read(FriendlyByteBuf buf) {
            UUID id = buf.readUUID();
            boolean open = buf.readBoolean();
            boolean bench = buf.readBoolean();
            boolean editor = buf.readBoolean();
            boolean manager = buf.readBoolean();
            boolean canShare = buf.readBoolean();
            boolean sharing = buf.readBoolean();
            String dimension = buf.readUtf(300);
            var paper = readBounds(buf);
            long revision = buf.readLong();
            long notes = buf.readLong();
            int centerX = buf.readInt();
            int centerZ = buf.readInt();
            int layer = buf.readInt();
            var cursor = buf.readNullable(in -> new CursorBiome(readVertex(in), in.readUtf(300)));
            List<MapDocument.Landmark> landmarks = buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, MAX_VISIBLE_MARKERS),
                    in -> new MapDocument.Landmark(in.readUtf(32), in.readUtf(300), in.readInt(), in.readInt(), layer));
            return new Snapshot(id, open, bench, editor, manager, canShare, sharing, dimension, paper, revision, notes,
                    centerX, centerZ, layer, cursor, landmarks, ChartPositions.readMarks(buf));
        }
    }
}
