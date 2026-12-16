package br.com.toin.piratemaps;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

final class ChartShipNetwork {
    private static final int SHIPS_PER_PAGE = 32;
    private static final int RUNS_PER_PAGE = 4096;
    static Consumer<Page> receive = page -> {};

    static void register(PayloadRegistrar registrar) {
        registrar.playToClient(Page.TYPE, Page.CODEC, (page, context) -> context.enqueueWork(() -> receive.accept(page)));
    }

    static void send(ServerPlayer player, MapDocument map, MapDocument.Bounds view, boolean mounted) {
        var dimension = ResourceLocation.tryParse(map.dimension);
        var world = dimension == null ? null : player.serverLevel().getServer().getLevel(ResourceKey.create(Registries.DIMENSION, dimension));
        var ships = world != null && view != null ? SableCharts.visible(world, view) : List.<SableCharts.Silhouette>of();
        sendPages(new View(map.id, mounted), ships, page -> PacketDistributor.sendToPlayer(player, page));
    }

    static void sendPages(View view, List<SableCharts.Silhouette> ships, Consumer<Page> output) {
        var contents = new ArrayList<SableCharts.Silhouette>();
        int runs = 0;
        boolean first = true;
        for (var ship : ships) {
            if (contents.size() == SHIPS_PER_PAGE || runs + ship.runs().size() > RUNS_PER_PAGE) {
                output.accept(new Page(view, first, false, List.copyOf(contents)));
                first = false;
                contents.clear();
                runs = 0;
            }
            contents.add(ship);
            runs += ship.runs().size();
        }
        output.accept(new Page(view, first, true, List.copyOf(contents)));
    }

    record View(UUID chart, boolean mounted) {}

    record Page(View view, boolean first, boolean last, List<SableCharts.Silhouette> ships) implements CustomPacketPayload {
        static final Type<Page> TYPE = new Type<>(PirateMaps.key("ship_page"));
        static final StreamCodec<FriendlyByteBuf, Page> CODEC = StreamCodec.of(Page::write, Page::read);

        @Override public Type<Page> type() { return TYPE; }

        private static void write(FriendlyByteBuf out, Page page) {
            out.writeUUID(page.view.chart());
            out.writeBoolean(page.view.mounted());
            out.writeBoolean(page.first);
            out.writeBoolean(page.last);
            out.writeCollection(page.ships, (buf, ship) -> {
                buf.writeUtf(ship.name(), 64);
                buf.writeDouble(ship.worldX());
                buf.writeDouble(ship.worldZ());
                buf.writeFloat(ship.xx());
                buf.writeFloat(ship.xz());
                buf.writeFloat(ship.yx());
                buf.writeFloat(ship.yz());
                buf.writeFloat(ship.zx());
                buf.writeFloat(ship.zz());
                buf.writeCollection(ship.runs(), (b, run) -> {
                    b.writeInt(run.x());
                    b.writeInt(run.y());
                    b.writeInt(run.z());
                    b.writeVarInt(run.width());
                    b.writeVarInt(run.depth());
                });
            });
        }

        private static Page read(FriendlyByteBuf in) {
            var view = new View(in.readUUID(), in.readBoolean());
            boolean first = in.readBoolean(), last = in.readBoolean();
            var ships = in.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, SHIPS_PER_PAGE),
                    buf -> new SableCharts.Silhouette(buf.readUtf(64), buf.readDouble(), buf.readDouble(), buf.readFloat(), buf.readFloat(),
                            buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(),
                            buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, SableCharts.MAX_HULL_RUNS),
                                    b -> new SableCharts.Run(b.readInt(), b.readInt(), b.readInt(), b.readVarInt(), b.readVarInt()))));
            if (ships.stream().mapToInt(ship -> ship.runs().size()).sum() > RUNS_PER_PAGE) {
                throw new io.netty.handler.codec.DecoderException("Too many hull runs in the chart page");
            }
            return new Page(view, first, last, ships);
        }
    }

    /** Ordered within each connection, independently of which chart requested the page. */
    static final class Assembly {
        private final List<SableCharts.Silhouette> pending = new ArrayList<>();
        private View current;

        List<SableCharts.Silhouette> receive(Page page) {
            if (page.first) {
                reset();
                current = page.view;
            }
            if (!page.view.equals(current)) return null;
            pending.addAll(page.ships);
            if (!page.last) return null;
            var complete = List.copyOf(pending);
            reset();
            return complete;
        }

        void reset() {
            current = null;
            pending.clear();
        }
    }
}
