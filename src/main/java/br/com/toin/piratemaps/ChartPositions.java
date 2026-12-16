package br.com.toin.piratemaps;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

final class ChartPositions {
    static final int LIST = 0;
    static final int ENABLE = 1;
    static final int REVOKE = 2;
    private static final int LIST_SIZE = 48;
    private static final int MAX_MARKS = 512;
    private static final String LAST_REQUEST = "pirate_maps_positions_request";
    private static final String OFFER = "pirate_maps_position_offer";
    static Consumer<Overview> receive = packet -> {};
    static Consumer<Offer> confirm = packet -> {};

    static void register(PayloadRegistrar registrar) {
        registrar.playToServer(Request.TYPE, Request.CODEC, (request, context) -> context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            var state = player.getPersistentData();
            long now = player.serverLevel().getServer().overworld().getGameTime();
            if (state.contains(LAST_REQUEST) && now - state.getLong(LAST_REQUEST) < 2) return;
            state.putLong(LAST_REQUEST, now);
            var library = MapLibrary.in(player.serverLevel());
            if (request.action() == LIST) {
                send(player, library, request.page());
                return;
            }
            var map = library.get(request.chart());
            if (map == null) return;
            if (request.action() == ENABLE) {
                change(player, library, map, true);
            } else if (request.action() == REVOKE) {
                change(player, library, map, false);
                send(player, library, request.page());
            }
        }));
        registrar.playToClient(Overview.TYPE, Overview.CODEC, (packet, context) -> context.enqueueWork(() -> receive.accept(packet)));
        registrar.playToClient(Offer.TYPE, Offer.CODEC, (packet, context) -> context.enqueueWork(() -> confirm.accept(packet)));
    }

    static boolean change(ServerPlayer player, MapLibrary library, MapDocument map, boolean enable) {
        UUID id = player.getUUID();
        if (enable && !canEnable(player, map.id)) return false;
        boolean changed = enable ? map.positionShares.add(id) : map.positionShares.remove(id);
        if (changed) library.setDirty();
        if (enable) player.getPersistentData().remove(OFFER);
        return changed;
    }

    static boolean canEnable(ServerPlayer player, UUID chart) {
        if (player.isSpectator()) return false;
        if (holds(player, chart) || ChartMounts.nearbyChart(player, chart) != null) return true;
        var pending = player.getPersistentData().getCompound(OFFER);
        if (!pending.hasUUID("chart") || !chart.equals(pending.getUUID("chart")) || !pending.hasUUID("holder")) return false;
        long now = player.serverLevel().getServer().overworld().getGameTime();
        if (now > pending.getLong("expires")) return false;
        var holder = player.serverLevel().getServer().getPlayerList().getPlayer(pending.getUUID("holder"));
        return holder != null && !holder.isSpectator() && nearby(player, holder) && holds(holder, chart);
    }

    static void offerHeld(PlayerInteractEvent.EntityInteract event) {
        if (!event.getItemStack().isEmpty() || event.getEntity().isSpectator()
                || !(event.getTarget() instanceof Player holder) || holder.isSpectator() || !nearby(event.getEntity(), holder)) return;
        UUID chart = PirateMaps.mapId(holder.getMainHandItem());
        if (chart == null) chart = PirateMaps.mapId(holder.getOffhandItem());
        if (chart == null) return;
        if (event.getEntity() instanceof ServerPlayer player && holder instanceof ServerPlayer) {
            var map = MapLibrary.in(player.serverLevel()).get(chart);
            if (map == null || map.positionShares.contains(player.getUUID())) return;
            var pending = new CompoundTag();
            pending.putUUID("chart", chart);
            pending.putUUID("holder", holder.getUUID());
            pending.putLong("expires", player.serverLevel().getServer().overworld().getGameTime() + 30 * 20);
            player.getPersistentData().put(OFFER, pending);
            PacketDistributor.sendToPlayer(player, new Offer(chart, holder.getGameProfile().getName()));
        }
        event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide()));
        event.setCanceled(true);
    }

    private static boolean nearby(Player guest, Player holder) {
        if (guest.level() != holder.level() || guest == holder) return false;
        var origin = SableCharts.toWorld(guest.level(), guest.getEyePosition());
        var target = SableCharts.toWorld(holder.level(), holder.getEyePosition());
        return origin.distanceToSqr(target) <= 16;
    }

    private static boolean holds(Player player, UUID chart) {
        return chart.equals(PirateMaps.mapId(player.getMainHandItem())) || chart.equals(PirateMaps.mapId(player.getOffhandItem()));
    }

    static List<Mark> visible(ServerPlayer viewer, MapDocument map, MapDocument.Bounds view) {
        return visible(viewer, map, view, viewer.serverLevel().getServer().getPlayerList()::getPlayer);
    }

    static List<Mark> visible(ServerPlayer viewer, MapDocument map, MapDocument.Bounds view, Function<UUID, ServerPlayer> online) {
        if (map.positionShares.isEmpty()) return List.of();
        var visible = new ArrayList<Mark>();
        for (UUID allowed : map.positionShares) {
            if (viewer.getUUID().equals(allowed)) continue;
            var player = online.apply(allowed);
            if (player == null || !player.isAlive() || player.isSpectator() || !map.dimension.equals(PirateMaps.dimension(player.level()))) continue;
            var position = SableCharts.toWorld(player.level(), player.position());
            double x = position.x() / MapDocument.CELL_SIZE, z = position.z() / MapDocument.CELL_SIZE;
            if (!view.contains((int) Math.floor(x), (int) Math.floor(z)) || !map.sheet().contains(x, z)) continue;
            visible.add(new Mark(player.getGameProfile().getName(), position.x(), position.z(), player.getYRot()));
            if (visible.size() == MAX_MARKS) break;
        }
        return visible;
    }

    static void writeMarks(FriendlyByteBuf out, List<Mark> marks) {
        out.writeCollection(marks, (buffer, mark) -> {
            buffer.writeUtf(mark.name(), 16);
            buffer.writeDouble(mark.x());
            buffer.writeDouble(mark.z());
            buffer.writeFloat(mark.yaw());
        });
    }

    static List<Mark> readMarks(FriendlyByteBuf in) {
        return in.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, MAX_MARKS),
                buffer -> new Mark(buffer.readUtf(16), buffer.readDouble(), buffer.readDouble(), buffer.readFloat()));
    }

    private static void send(ServerPlayer player, MapLibrary library, int requestedPage) {
        var maps = library.sharingPosition(player.getUUID()).sorted(Comparator.comparing(map -> map.id)).toList();
        int last = maps.isEmpty() ? 0 : (maps.size() - 1) / LIST_SIZE;
        int page = Math.clamp(requestedPage, 0, last);
        int start = page * LIST_SIZE;
        var rows = maps.subList(start, Math.min(maps.size(), start + LIST_SIZE)).stream().map(map -> {
            var bounds = map.paper;
            int x = (bounds.minX() + (bounds.maxX() - bounds.minX()) / 2) * MapDocument.CELL_SIZE;
            int z = (bounds.minZ() + (bounds.maxZ() - bounds.minZ()) / 2) * MapDocument.CELL_SIZE;
            return new Grant(map.id, map.dimension, x, z);
        }).toList();
        PacketDistributor.sendToPlayer(player, new Overview(page, last, rows));
    }

    record Mark(String name, double x, double z, float yaw) {}
    record Grant(UUID chart, String dimension, int centerX, int centerZ) {}

    record Request(int action, UUID chart, int page) implements CustomPacketPayload {
        static final Type<Request> TYPE = new Type<>(PirateMaps.key("position_request"));
        static final StreamCodec<FriendlyByteBuf, Request> CODEC = StreamCodec.of((out, packet) -> {
            out.writeByte(packet.action);
            out.writeNullable(packet.chart, (buffer, id) -> buffer.writeUUID(id));
            out.writeVarInt(packet.page);
        }, in -> new Request(in.readUnsignedByte(), in.readNullable(buffer -> buffer.readUUID()), in.readVarInt()));
        @Override public Type<Request> type() { return TYPE; }
    }

    record Offer(UUID chart, String holder) implements CustomPacketPayload {
        static final Type<Offer> TYPE = new Type<>(PirateMaps.key("position_offer"));
        static final StreamCodec<FriendlyByteBuf, Offer> CODEC = StreamCodec.of((out, packet) -> {
            out.writeUUID(packet.chart);
            out.writeUtf(packet.holder, 16);
        }, in -> new Offer(in.readUUID(), in.readUtf(16)));
        @Override public Type<Offer> type() { return TYPE; }
    }

    record Overview(int page, int last, List<Grant> grants) implements CustomPacketPayload {
        static final Type<Overview> TYPE = new Type<>(PirateMaps.key("position_overview"));
        static final StreamCodec<FriendlyByteBuf, Overview> CODEC = StreamCodec.of((out, packet) -> {
            out.writeVarInt(packet.page);
            out.writeVarInt(packet.last);
            out.writeCollection(packet.grants, (buffer, grant) -> {
                buffer.writeUUID(grant.chart());
                buffer.writeUtf(grant.dimension(), 300);
                buffer.writeInt(grant.centerX());
                buffer.writeInt(grant.centerZ());
            });
        }, in -> new Overview(in.readVarInt(), in.readVarInt(),
                in.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, LIST_SIZE),
                        buffer -> new Grant(buffer.readUUID(), buffer.readUtf(300), buffer.readInt(), buffer.readInt()))));
        @Override public Type<Overview> type() { return TYPE; }
    }
}
