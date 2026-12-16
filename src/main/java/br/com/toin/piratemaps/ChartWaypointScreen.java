package br.com.toin.piratemaps;

import java.util.Locale;
import java.util.UUID;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

final class ChartWaypointScreen extends Screen {
    private final ChartScreen chart;
    private final UUID id;
    private EditBox code;
    private Button submit;
    private Component status = text("instructions");
    private Component preview = Component.empty();
    private boolean waiting;

    ChartWaypointScreen(ChartScreen chart, UUID id) {
        super(text("title"));
        this.chart = chart;
        this.id = id;
    }

    @Override
    protected void init() {
        int fieldWidth = Math.min(338, width - 40);
        int left = (width - fieldWidth) / 2;
        String prior = code == null ? "" : code.getValue();
        code = addRenderableWidget(new EditBox(font, left, height / 2 - 12, fieldWidth, 20, title));
        code.setMaxLength(ChartWaypoints.INPUT_LIMIT);
        code.setHint(Component.literal("xaero-waypoint:…"));
        code.setValue(prior);
        submit = addRenderableWidget(new ChartButton(width / 2 - 87, height / 2 + 30, 82, text("place"), button -> submit()));
        addRenderableWidget(new ChartButton(width / 2 + 5, height / 2 + 30, 82,
                Component.translatable("gui.back"), button -> onClose()));
        code.setResponder(this::preview);
        preview(prior);
        setInitialFocus(code);
    }

    @Override
    public void render(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        int left = code.getX() - 9;
        int top = height / 2 - 60;
        int panelWidth = code.getWidth() + 18;
        gui.fillGradient(0, 0, width, height, 0xE0281B13, 0xF0150E0A);
        gui.fillGradient(left, top, left + panelWidth, top + 118, 0xFFF0D8A4, 0xFFCE9C63);
        gui.renderOutline(left, top, panelWidth, 118, 0xFFA5774A);
        gui.drawString(font, title, (width - font.width(title)) / 2, top + 11, 0xFF493323, false);
        gui.drawWordWrap(font, status, code.getX(), top + 25, code.getWidth(), 0xFF543A29);
        gui.drawWordWrap(font, preview, code.getX(), height / 2 + 13, code.getWidth(), 0xFF543A29);
        super.render(gui, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if ((key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) && submit.active) {
            submit();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    private void submit() {
        waiting = true;
        submit.active = false;
        PacketDistributor.sendToServer(new ChartWaypoints.Request(id, code.getValue()));
    }

    private void preview(String value) {
        submit.active = !value.isBlank() && !waiting;
        var waypoint = minecraft.level == null ? null : ChartWaypoints.parse(value, PirateMaps.dimension(minecraft.level));
        preview = waypoint == null ? Component.empty() : Component.translatable("screen.pirate_maps.waypoint.preview",
                waypoint.name(), waypoint.x(), waypoint.z());
    }

    void update(ChartWaypoints.Reply reply) {
        if (!id.equals(reply.chart())) return;
        waiting = false;
        if (reply.result() == ChartWaypoints.Result.DONE) {
            chart.waypointImported();
            onClose();
        } else {
            submit.active = !code.getValue().isBlank();
            status = text(reply.result().name().toLowerCase(Locale.ROOT));
        }
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics gui, int x, int y, float tick) {}
    @Override public void onClose() { minecraft.setScreen(chart); }

    static Component text(String key) { return Component.translatable("screen.pirate_maps.waypoint." + key); }
}
