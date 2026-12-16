package br.com.toin.piratemaps;

import java.util.List;
import java.util.UUID;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

final class ChartCrewScreen extends Screen {
    private static final int ROW = 23;
    private static final int FIRST_ROW = 79;
    private final ChartScreen parent;
    private final UUID chart;
    private List<ChartCrew.Editor> editors;
    private EditBox name;
    private int first;

    ChartCrewScreen(ChartScreen parent, ChartCrew.Members members) {
        super(Component.translatable("screen.pirate_maps.crew"));
        this.parent = parent;
        chart = members.chart();
        editors = members.editors();
    }

    void update(ChartCrew.Members members) {
        if (!chart.equals(members.chart())) return;
        editors = members.editors();
        first = Math.min(first, maxScroll());
    }

    @Override
    protected void init() {
        int left = left();
        name = new EditBox(font, left + 10, 35, Math.max(60, panelWidth() - 100), 20,
                Component.translatable("screen.pirate_maps.crew_name"));
        name.setMaxLength(16);
        name.setHint(Component.translatable("screen.pirate_maps.crew_name"));
        addRenderableWidget(name);
        addRenderableWidget(new ChartButton(left + panelWidth() - 80, 35, 70,
                Component.translatable("screen.pirate_maps.crew_grant"), button -> grant()));
        addRenderableWidget(new ChartButton(left + (panelWidth() - 96) / 2, height - 33, 96,
                Component.translatable("gui.done"), button -> onClose()));
        setInitialFocus(name);
    }

    @Override
    public void render(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        super.render(gui, mouseX, mouseY, partialTick);
        int left = left();
        gui.drawCenteredString(font, title, width / 2, 17, 0xFFF2D7A4);
        if (editors.isEmpty()) {
            gui.drawCenteredString(font, Component.translatable("screen.pirate_maps.crew_empty"), width / 2, 78, 0xFFCBB08C);
            return;
        }
        for (int index = 0; index < rows() && first + index < editors.size(); index++) {
            int top = FIRST_ROW + index * ROW;
            var editor = editors.get(first + index);
            gui.fill(left + 10, top, left + panelWidth() - 10, top + 20, 0xCE362418);
            gui.drawString(font, font.plainSubstrByWidth(editor.name(), panelWidth() - 110),
                    left + 17, top + 6, 0xFFFFDEB0, false);
            int right = left + panelWidth() - 10;
            boolean hover = mouseX >= right - 69 && mouseX < right && mouseY >= top && mouseY < top + 20;
            gui.fill(right - 69, top, right, top + 20, hover ? 0xFF704332 : 0xFF543226);
            gui.drawCenteredString(font, Component.translatable("screen.pirate_maps.crew_revoke"),
                    right - 34, top + 6, 0xFFFFDBAF);
        }
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        int right = left() + panelWidth() - 10;
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && x >= right - 69 && x < right && y >= FIRST_ROW) {
            int row = ((int) y - FIRST_ROW) / ROW;
            if (row < rows() && first + row < editors.size() && ((int) y - FIRST_ROW) % ROW < 20) {
                PacketDistributor.sendToServer(new ChartCrew.Request(chart, ChartCrew.REVOKE, "", editors.get(first + row).id()));
                return true;
            }
        }
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (vertical == 0 || maxScroll() == 0) return false;
        first = Math.clamp(first - (int) Math.signum(vertical), 0, maxScroll());
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (name.isFocused() && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
            grant();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public void onClose() { if (minecraft != null) minecraft.setScreen(parent); }

    @Override
    public boolean isPauseScreen() { return false; }

    private void grant() {
        String player = name.getValue().strip();
        if (!player.isEmpty()) PacketDistributor.sendToServer(new ChartCrew.Request(chart, ChartCrew.GRANT, player, null));
    }

    private int left() { return (width - panelWidth()) / 2; }
    private int panelWidth() { return Math.min(width - 12, 290); }
    private int rows() { return Math.max(0, (height - FIRST_ROW - 41) / ROW); }
    private int maxScroll() { return Math.max(0, editors.size() - rows()); }
}
