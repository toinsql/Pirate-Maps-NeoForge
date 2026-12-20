package br.com.toin.piratemaps;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.client.renderer.item.CompassItemPropertyFunction;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.core.component.DataComponents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = PirateMaps.ID, value = Dist.CLIENT)
final class ChartClient {
    private static final java.util.Map<java.util.UUID, ArtworkNetwork.Held> HELD = new java.util.HashMap<>();

    @SubscribeEvent
    static void renderHand(net.neoforged.neoforge.client.event.RenderHandEvent event) {
        var held = HELD.get(PirateMaps.mapId(event.getItemStack()));
        if (held != null && Minecraft.getInstance().screen == null && MountedChartRenderer.drawHeld(event, held))
            event.setCanceled(true);
    }

    private static final KeyMapping OPEN = new KeyMapping("key.pirate_maps.open", InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_M, "key.categories.pirate_maps");
    private static final KeyMapping PRIVACY = new KeyMapping("key.pirate_maps.privacy", InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_H, "key.categories.pirate_maps");

    @EventBusSubscriber(modid = PirateMaps.ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    static final class ModEvents {
        @SubscribeEvent
        static void registerChartPalette(RegisterClientReloadListenersEvent event) {
            event.registerReloadListener(new ClientChartPalette());
        }

        @SubscribeEvent
        static void registerScreens(RegisterMenuScreensEvent event) {
            event.register(PirateMaps.CASE_MENU.get(), ChartCaseScreen::new);
        }

        @SubscribeEvent
        static void pinColor(RegisterColorHandlersEvent.Item event) {
            event.register((stack, layer) -> layer == 0 ? -1 : net.minecraft.world.item.component.DyedItemColor.getOrDefault(stack,
                    ChartArtwork.pigment(net.minecraft.world.item.DyeColor.RED.getId())), PirateMaps.MAP_PIN.get());
        }

        @SubscribeEvent
        static void compass(FMLClientSetupEvent event) {
            event.enqueueWork(() -> ItemProperties.register(PirateMaps.RECOVERY_COMPASS.get(), PirateMaps.key("needle"),
                    new CompassItemPropertyFunction((level, stack, entity) -> {
                        var tracker = stack.get(DataComponents.LODESTONE_TRACKER);
                        return tracker == null ? null : tracker.target().orElse(null);
                    })));
        }

        @SubscribeEvent
        static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(PirateMaps.MOUNTED_CHART.get(), MountedChartRenderer::new);
        }

        @SubscribeEvent
        static void registerKey(RegisterKeyMappingsEvent event) {
            event.register(OPEN);
            event.register(PRIVACY);
            MapNetwork.receiveSnapshot = ChartClient::receive;
            MapNetwork.receiveJoinStatus = packet -> {
                if (Minecraft.getInstance().screen instanceof ChartScreen chart) chart.showJoinResult(packet);
            };
            ArtworkNetwork.receiveHeld = held -> HELD.put(held.id(), held);
            ArtworkNetwork.receive = ClientChartArtwork::receive;
            ChartWaypoints.receive = reply -> {
                if (Minecraft.getInstance().screen instanceof ChartWaypointScreen screen) screen.update(reply);
            };
            ChartOverlayNetwork.receive = ClientChartArtwork::receiveOverlay;
            ChartShipNetwork.receive = ClientChartArtwork::receiveShips;
            ChartCrew.receive = packet -> {
                var screen = Minecraft.getInstance().screen;
                if (screen instanceof ChartCrewScreen crew) crew.update(packet);
                else if (screen instanceof ChartScreen chart) chart.showCrew(packet);
            };
            ChartPositions.receive = packet -> {
                if (Minecraft.getInstance().screen instanceof ChartPositionScreen positions) positions.update(packet);
            };
            ChartPositions.confirm = offer -> {
                var client = Minecraft.getInstance();
                if (client.screen != null) return;
                client.setScreen(new ConfirmScreen(share -> {
                    client.setScreen(null);
                    if (share) PacketDistributor.sendToServer(new ChartPositions.Request(ChartPositions.ENABLE, offer.chart(), 0));
                }, Component.translatable("screen.pirate_maps.share_position"),
                        Component.translatable("screen.pirate_maps.position_offer", offer.holder())));
            };
            MapNetwork.receiveNotes = packet -> {
                if (Minecraft.getInstance().screen instanceof ChartScreen screen) screen.updateNotes(packet);
            };
        }
    }

    @SubscribeEvent
    static void tick(ClientTickEvent.Post event) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null) HELD.clear();
        else if (!HELD.isEmpty()) HELD.keySet().removeIf(id -> !id.equals(PirateMaps.mapId(client.player.getMainHandItem()))
                && !id.equals(PirateMaps.mapId(client.player.getOffhandItem())));
        ClientChartArtwork.tick(client);
        while (PRIVACY.consumeClick()) {
            if (client.screen == null && client.player != null) {
                client.setScreen(new ChartPositionScreen());
                PacketDistributor.sendToServer(new ChartPositions.Request(ChartPositions.LIST, null, 0));
            }
        }
        while (OPEN.consumeClick()) {
            if (client.screen == null && client.player != null && !PirateMaps.selectedChart(client.player).isEmpty()) {
                PacketDistributor.sendToServer(new MapNetwork.OpenHeld());
            }
        }
    }

    private static void receive(MapNetwork.Snapshot packet) {
        Minecraft client = Minecraft.getInstance();
        if (packet.open()) client.setScreen(new ChartScreen(packet));
        else if (client.screen instanceof ChartScreen screen) screen.update(packet);
    }
}
