package br.com.toin.piratemaps;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

final class ChartButton extends Button {
    ChartButton(int x, int y, int width, Component label, OnPress onPress) {
        super(x, y, width, 20, label, onPress, DEFAULT_NARRATION);
    }

    @Override
    protected void renderWidget(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        int left = getX(), top = getY(), right = left + getWidth(), bottom = top + getHeight();
        boolean selected = active && isHoveredOrFocused();
        gui.fill(left - 1, top + 1, right + 1, bottom + 1, 0xB51B110C);
        int edge = selected ? 0xFFE8BE7F : active ? 0xFFAB7850 : 0xFF665041;
        gui.fillGradient(left, top, right, bottom, selected ? 0xFF91613D : 0xFF68462F, 0xFF38241C);
        gui.renderOutline(left, top, getWidth(), getHeight(), edge);
        gui.hLine(left + 2, right - 3, top + 2, selected ? 0xFFA87548 : 0xFF795235);
        gui.hLine(left + 2, right - 3, bottom - 3, 0xFF2F2019);
        renderString(gui, Minecraft.getInstance().font, active ? 0xFFFFDFAC : 0xFFD4B798);
    }
}
