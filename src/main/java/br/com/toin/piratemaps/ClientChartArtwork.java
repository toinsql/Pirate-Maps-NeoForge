package br.com.toin.piratemaps;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

final class ClientChartArtwork {
    private static final int CACHE_SIZE = 128;
    private static final int MAX_PENDING = 128;
    private static final LinkedHashMap<Section, Texture> READY = new LinkedHashMap<>(64, 0.75F, true);
    private static final LinkedHashMap<Section, ArtworkNetwork.Request> REQUESTED = new LinkedHashMap<>();
    private static final LinkedHashMap<Section, Integer> SENT_AT = new LinkedHashMap<>();
    private static final java.util.Map<UUID, ChartOverlayNetwork.Request> SCENE_REQUESTS = new LinkedHashMap<>();
    private static final java.util.Map<UUID, Integer> SCENE_TICKS = new LinkedHashMap<>();
    private static final java.util.Map<UUID, ChartOverlayNetwork.Overlay> SCENES = new LinkedHashMap<>();
    private static final ChartShipNetwork.Assembly SHIP_PAGES = new ChartShipNetwork.Assembly();
    private record Sighting(int tick, List<SableCharts.Silhouette> ships) {}
    private static final LinkedHashMap<ChartShipNetwork.View, Sighting> SHIPS = new LinkedHashMap<>(16, 0.75F, true);
    private static int tick;

    static Texture get(UUID chart, int mount, int x, int z, long revision, long notes) {
        return get(chart, mount, new ChartTile(x, z, 0), revision, notes);
    }

    static Texture get(UUID chart, int mount, ChartTile tile, long revision, long notes) {
        var section = new Section(chart, tile);
        Texture texture = READY.get(section);
        if (texture == null || texture.revision() < revision || texture.notes() < notes) {
            if (tick - SENT_AT.getOrDefault(section, -100) >= 10) {
                var queued = REQUESTED.get(section);
                long raster = texture == null ? 0 : texture.raster();
                if (mount == 0 && (queued == null || queued.mount() != 0)) {
                    REQUESTED.putFirst(section, new ArtworkNetwork.Request(chart, mount, tile, raster));
                } else if (queued == null) {
                    REQUESTED.put(section, new ArtworkNetwork.Request(chart, mount, tile, raster));
                }
                if (REQUESTED.size() > MAX_PENDING) REQUESTED.pollLastEntry();
            }
        }
        return texture;
    }

    static void tick(Minecraft client) {
        ++tick;
        if (client.level == null) {
            clearTextures(client);
            SCENE_REQUESTS.clear();
            SCENE_TICKS.clear();
            SCENES.clear();
            SHIP_PAGES.reset();
            SHIPS.clear();
            return;
        }
        SENT_AT.values().removeIf(last -> tick - last > 40);
        for (int i = 0; i < 3 && !REQUESTED.isEmpty(); i++) {
            var entry = REQUESTED.pollFirstEntry();
            PacketDistributor.sendToServer(entry.getValue());
            SENT_AT.put(entry.getKey(), tick);
        }
        var next = SCENE_REQUESTS.entrySet().iterator();
        if (tick % 2 == 0 && next.hasNext()) {
            var entry = next.next();
            PacketDistributor.sendToServer(entry.getValue());
            SCENE_TICKS.put(entry.getKey(), tick);
            next.remove();
        }
        if (tick % 100 == 0) {
            SCENE_TICKS.values().removeIf(last -> tick - last > 100);
            SCENES.keySet().retainAll(SCENE_TICKS.keySet());
            SHIPS.keySet().removeIf(view -> view.mounted() && !SCENE_TICKS.containsKey(view.chart()));
            SCENE_REQUESTS.values().removeIf(request -> client.level.getEntity(request.mount()) == null);
        }
    }

    static void clearTextures(Minecraft client) {
        READY.values().forEach(texture -> client.getTextureManager().release(texture.location()));
        READY.clear();
        REQUESTED.clear();
        SENT_AT.clear();
    }

    static ChartOverlayNetwork.Overlay scene(UUID chart, int mount, int left, int top, int right, int bottom) {
        if (tick - SCENE_TICKS.getOrDefault(chart, -100) >= 12) {
            SCENE_REQUESTS.putIfAbsent(chart, new ChartOverlayNetwork.Request(chart, mount, left, top, right, bottom));
        }
        return SCENES.get(chart);
    }

    static void receiveOverlay(ChartOverlayNetwork.Overlay overlay) {
        var level = Minecraft.getInstance().level;
        if (level != null && level.getEntity(overlay.mount()) instanceof MountedChart mount && mount.artwork() != null) {
            SCENES.put(mount.artwork().id(), overlay);
        }
    }

    static void receiveShips(ChartShipNetwork.Page page) {
        var complete = SHIP_PAGES.receive(page);
        if (complete == null) return;
        if (complete.isEmpty()) SHIPS.remove(page.view());
        else {
            SHIPS.put(page.view(), new Sighting(tick, complete));
            if (SHIPS.size() > CACHE_SIZE) SHIPS.pollFirstEntry();
        }
    }

    static List<SableCharts.Silhouette> ships(UUID chart, boolean mounted) {
        var sighting = SHIPS.get(new ChartShipNetwork.View(chart, mounted));
        return sighting != null && tick - sighting.tick <= 15 ? sighting.ships : List.of();
    }

    static void forgetOpenShips(UUID chart) {
        SHIPS.remove(new ChartShipNetwork.View(chart, false));
    }

    static void receive(ArtworkNetwork.Picture packet) {
        Minecraft client = Minecraft.getInstance();
        var tile = packet.tile();
        if (!tile.valid()) return;
        var section = new Section(packet.id(), tile);
        Texture newer = READY.get(section);
        if (newer != null && (newer.revision() > packet.revision() || newer.notes() > packet.notes())) return;
        SENT_AT.remove(section);
        if (packet.image().length == 0) {
            if (newer != null && newer.raster() == packet.raster()) {
                READY.put(section, new Texture(newer.location(), packet.revision(), packet.notes(), packet.raster(),
                        packet.pins(), newer.fingerprint()));
            }
            return;
        }
        var location = location(packet.id(), tile);
        try {
            NativeImage image = NativeImage.read(new ByteArrayInputStream(packet.image()));
            int size = ChartArtwork.textureSize(tile.level());
            if (image.getWidth() != size || image.getHeight() != size) {
                image.close();
                return;
            }
            ClientChartPalette.tint(image);
            if (newer != null) client.getTextureManager().release(location);
            var texture = new DynamicTexture(image);
            texture.setFilter(false, false);
            client.getTextureManager().register(location, texture);
            READY.put(section, new Texture(location, packet.revision(), packet.notes(), packet.raster(),
                    packet.pins(), java.util.Arrays.hashCode(packet.image())));
            if (READY.size() > CACHE_SIZE) client.getTextureManager().release(READY.pollFirstEntry().getValue().location());
        } catch (IOException error) {
            com.mojang.logging.LogUtils.getLogger().warn("Could not read pirate chart artwork", error);
        }
    }

    static ResourceLocation location(UUID chart, ChartTile tile) {
        return PirateMaps.key("chart/" + chart + "/" + tile.level() + "/" + tile.x() + "/" + tile.z());
    }

    private record Section(UUID chart, ChartTile tile) {}
    record Texture(ResourceLocation location, long revision, long notes, long raster, List<ArtworkNetwork.Pin> pins, int fingerprint) {}
}
