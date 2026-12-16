package br.com.toin.piratemaps;

import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

final class ChartPositionScreen extends Screen {
    private static final int START = 52;
    private static final int ROW = 25;
    private int page;
    private int last;
    private int offset;
    private boolean pending = true;
    private List<ChartPositions.Grant> grants = List.of();
    private Button previous;
    private Button next;

    ChartPositionScreen() {
        super(Component.translatable("screen.pirate_maps.position_overview"));
    }

    void update(ChartPositions.Overview overview) {
        if (page != overview.page()) offset = 0;
        page = overview.page();
        last = overview.last();
        grants = overview.grants();
        pending = false;
        offset = Math.min(offset, maxOffset());
    }

    @Override
    protected void init() {
        previous = addRenderableWidget(new ChartButton(width / 2 - 105, height - 31, 35,
                Component.literal("<"), button -> request(page - 1)));
        next = addRenderableWidget(new ChartButton(width / 2 + 70, height - 31, 35,
                Component.literal(">"), button -> request(page + 1)));
        addRenderableWidget(new ChartButton(width / 2 - 49, height - 31, 98,
                Component.translatable("gui.done"), button -> onClose()));
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void render(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        previous.active = !pending && page > 0;
        next.active = !pending && page < last;
        super.render(gui, mouseX, mouseY, partialTick);
        gui.drawCenteredString(font, title, width / 2, 16, 0xFFF3D4A3);
        gui.drawCenteredString(font, Component.translatable("screen.pirate_maps.position_overview_hint"), width / 2, 31, 0xFFCFB694);
        if (grants.isEmpty()) {
            Component message = Component.translatable(pending ? "screen.pirate_maps.position_loading" : "screen.pirate_maps.position_none");
            gui.drawCenteredString(font, message, width / 2, height / 2 - 6, 0xFFF3D4A3);
        }
        for (int i = 0; i < visibleRows() && i + offset < grants.size(); i++) {
            var grant = grants.get(i + offset);
            int top = START + i * ROW;
            int left = panelLeft(), right = width - left;
            gui.fill(left, top, right, top + 22, 0xD6413027);
            String name = grant.dimension() + "  X " + grant.centerX() + "  Z " + grant.centerZ();
            gui.drawString(font, font.plainSubstrByWidth(name, right - left - 82), left + 7, top + 4, 0xFFFFDCAC, false);
            gui.drawString(font, grant.chart().toString().substring(0, 8), left + 7, top + 13, 0xFFC4A283, false);
            boolean hovered = mouseX >= right - 68 && mouseX < right && mouseY >= top && mouseY < top + 22;
            gui.fill(right - 68, top, right, top + 22, hovered ? 0xFF78432D : 0xFF553328);
            gui.drawCenteredString(font, Component.translatable("screen.pirate_maps.crew_revoke"), right - 34, top + 7, 0xFFFFDBAF);
        }
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        int right = width - panelLeft();
        if (!pending && button == GLFW.GLFW_MOUSE_BUTTON_LEFT && x >= right - 68 && x < right && y >= START) {
            int count = (int) y - START;
            int row = count / ROW;
            if (row < visibleRows() && offset + row < grants.size() && count % ROW < 22) {
                PacketDistributor.sendToServer(new ChartPositions.Request(ChartPositions.REVOKE, grants.get(offset + row).chart(), page));
                return true;
            }
        }
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (vertical == 0 || maxOffset() == 0) return false;
        offset = Math.clamp(offset - (int) Math.signum(vertical), 0, maxOffset());
        return true;
    }

    private void request(int target) {
        pending = true;
        PacketDistributor.sendToServer(new ChartPositions.Request(ChartPositions.LIST, null, target));
    }

    private int panelLeft() { return Math.max(9, (width - 320) / 2); }
    private int visibleRows() { return Math.max(0, (height - START - 39) / ROW); }
    private int maxOffset() { return Math.max(0, grants.size() - visibleRows()); }
}
