package br.com.toin.piratemaps;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;

final class ChartTab extends Button {
    private final int cloth;
    private final Item icon;

    ChartTab(int x, int y, int cloth, Item icon, Component label, OnPress action) {
        super(x, y, 22, 19, label, action, DEFAULT_NARRATION);
        this.cloth = cloth;
        this.icon = icon;
        setTooltip(Tooltip.create(label));
    }

    static void paint(GuiGraphics gui, int x, int y, int cloth, boolean selected) {
        gui.fill(x + 1, y + 2, x + 23, y + 20, 0x83351A13);
        gui.fill(x, y, x + 22, y + 19, 0xFF492315);
        gui.fillGradient(x + 1, y + 1, x + 21, y + 18, cloth, 0xFF000000 | (cloth & 0xFEFEFE) >> 1);
        gui.renderOutline(x + 2, y + 2, 18, 15, selected ? 0xFFFFDD85 : 0x64FFE5AB);
        for (int i = 3; i < 19; i += 3) {
            gui.fill(x+i, y+1, x+i+2, y+2, 0x80FFDC97);
            gui.fill(x+i, y+17, x+i+2, y+18, 0x80522412);
        }
        if (selected) gui.renderOutline(x, y, 22, 19, 0xFFFFD681);
    }

    @Override
    protected void renderWidget(GuiGraphics gui, int mx, int my, float tick) {
        paint(gui, getX(), getY(), cloth, isHoveredOrFocused());
        gui.renderItem(icon.getDefaultInstance(), getX() + 3, getY() + 1);
    }
}
