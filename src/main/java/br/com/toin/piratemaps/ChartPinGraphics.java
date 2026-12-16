package br.com.toin.piratemaps;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

final class ChartPinGraphics {
    static final ResourceLocation BASE = PirateMaps.key("textures/item/map_pin_base.png");
    static final ResourceLocation HEAD = PirateMaps.key("textures/item/map_pin_head.png");
    static final float TIP = 14F / 16F;
    static final float VIEW_SCALE = 1.6F;
    static final float MOUNT_SCALE = 3.3F;

    static void draw(GuiGraphics gui, int x, int y, int size, int color) {
        int left = x - Math.round(size * TIP);
        int top = y - Math.round(size * TIP);
        gui.blit(BASE, left, top, size, size, 0F, 0F, 16, 16, 16, 16);
        int rgb = ChartArtwork.pigment(color);
        gui.setColor(((rgb >> 16) & 255) / 255F, ((rgb >> 8) & 255) / 255F, (rgb & 255) / 255F, 1);
        gui.blit(HEAD, left, top, size, size, 0F, 0F, 16, 16, 16, 16);
        gui.setColor(1, 1, 1, 1);
    }
}
