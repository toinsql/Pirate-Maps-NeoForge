package br.com.toin.piratemaps;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

final class ChartCaseScreen extends AbstractContainerScreen<ChartCaseMenu> {
    ChartCaseScreen(ChartCaseMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageHeight = 153;
        titleLabelX = 8;
        titleLabelY = 10;
        inventoryLabelX = 8;
        inventoryLabelY = 56;
    }

    @Override
    public void render(GuiGraphics gui, int mouseX, int mouseY, float tick) {
        super.render(gui, mouseX, mouseY, tick);
        renderTooltip(gui, mouseX, mouseY);
    }

    @Override
    protected void renderLabels(GuiGraphics gui, int mouseX, int mouseY) {
        gui.drawString(font, title, titleLabelX, titleLabelY, 0xFFF0D296, false);
        gui.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, 0xFF4B2C1D, false);
    }

    @Override
    protected void renderBg(GuiGraphics gui, float tick, int mouseX, int mouseY) {
        gui.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, 0xFF301F18);
        gui.renderOutline(leftPos + 1, topPos + 1, imageWidth - 2, imageHeight - 2, 0xFF986745);
        gui.fillGradient(leftPos + 4, topPos + 4, leftPos + imageWidth - 4, topPos + 49, 0xFF62422F, 0xFF422A20);
        gui.fillGradient(leftPos + 4, topPos + 51, leftPos + imageWidth - 4, topPos + imageHeight - 4, 0xFFF2DCAC, 0xFFCBA777);
        for (var slot : menu.slots) {
            int x = leftPos + slot.x - 1, y = topPos + slot.y - 1;
            boolean stored = slot.index < ChartCaseMenu.SIZE;
            gui.fill(x, y, x + 18, y + 18, stored ? 0xFF35231A : 0xFF8E6847);
            gui.fill(x + 1, y + 1, x + 17, y + 17, stored ? 0xFF794F34 : 0xFFDEC093);
        }
        gui.renderItem(PirateMaps.CHART_CASE.get().getDefaultInstance(), leftPos + imageWidth - 23, topPos + 6);
    }
}
