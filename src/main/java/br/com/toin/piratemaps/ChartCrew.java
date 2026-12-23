package br.com.toin.piratemaps;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

final class ChartCrew {
    static final int VIEW = 0;
    static final int GRANT = 1;
    static final int REVOKE = 2;
    private static final int NAME_LENGTH = 16;
    private static final int MAX_ENTRIES = 2048;
    private static final String LAST_REQUEST = "pirate_maps_crew_request";
    static Consumer<Members> receive = ignored -> {};

    static void register(PayloadRegistrar registrar) {
        registrar.playToServer(Request.TYPE, Request.CODEC, (request, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) handle(player, request);
        }));
        registrar.playToClient(Members.TYPE, Members.CODEC, (members, context) -> context.enqueueWork(() -> receive.accept(members)));
    }

    private static void handle(ServerPlayer player, Request request) {
        if (player.isSpectator()) return;
        if (!MapNetwork.hasChart(player, request.chart()) && ChartMounts.nearbyChart(player, request.chart()) == null) return;
        var library = MapLibrary.in(player.serverLevel());
        var map = library.get(request.chart());
        if (map == null || map.readOnly || !map.ownership.controller().equals(player.getUUID())) return;
        var playerData = player.getPersistentData();
        long now = player.serverLevel().getServer().overworld().getGameTime();
        if (playerData.contains(LAST_REQUEST) && now - playerData.getLong(LAST_REQUEST) < 2) return;
        playerData.putLong(LAST_REQUEST, now);
        if (request.action() == GRANT) {
            var grantee = player.serverLevel().getServer().getPlayerList().getPlayerByName(request.name());
            if (grantee == null) {
                player.displayClientMessage(Component.translatable("screen.pirate_maps.crew_unavailable"), false);
            } else if (map.ownership.changeEditor(player.getUUID(), grantee.getUUID(), true)) {
                library.setDirty();
            }
        } else if (request.action() == REVOKE && request.member() != null) {
            if (map.ownership.changeEditor(player.getUUID(), request.member(), false)) library.setDirty();
        } else if (request.action() != VIEW) return;

        var server = player.serverLevel().getServer();
        var editors = map.ownership.activeEditors().stream().sorted().limit(MAX_ENTRIES).map(id -> {
            var online = server.getPlayerList().getPlayer(id);
            if (online != null) return new Editor(id, online.getGameProfile().getName());
            var profiles = server.getProfileCache();
            String name = profiles == null ? id.toString() : profiles.get(id).map(profile -> profile.getName()).orElse(id.toString());
            return new Editor(id, name);
        }).sorted(java.util.Comparator.comparing(Editor::name, String.CASE_INSENSITIVE_ORDER)).toList();
        PacketDistributor.sendToPlayer(player, new Members(map.id, editors));
    }

    record Request(UUID chart, int action, String name, UUID member) implements CustomPacketPayload {
        static final Type<Request> TYPE = new Type<>(PirateMaps.key("crew_request"));
        static final StreamCodec<FriendlyByteBuf, Request> CODEC = StreamCodec.of((out, packet) -> {
            out.writeUUID(packet.chart);
            out.writeByte(packet.action);
            out.writeUtf(packet.name, NAME_LENGTH);
            out.writeNullable(packet.member, (buffer, id) -> buffer.writeUUID(id));
        }, in -> new Request(in.readUUID(), in.readUnsignedByte(), in.readUtf(NAME_LENGTH),
                in.readNullable(buffer -> buffer.readUUID())));
        @Override public Type<Request> type() { return TYPE; }
    }

    record Editor(UUID id, String name) {}

    record Members(UUID chart, List<Editor> editors) implements CustomPacketPayload {
        static final Type<Members> TYPE = new Type<>(PirateMaps.key("crew_members"));
        static final StreamCodec<FriendlyByteBuf, Members> CODEC = StreamCodec.of((out, packet) -> {
            out.writeUUID(packet.chart);
            out.writeCollection(packet.editors, (buffer, editor) -> {
                buffer.writeUUID(editor.id);
                buffer.writeUtf(editor.name, 36);
            });
        }, in -> new Members(in.readUUID(), in.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, MAX_ENTRIES),
                buffer -> new Editor(buffer.readUUID(), buffer.readUtf(36)))));
        @Override public Type<Members> type() { return TYPE; }
    }
}
