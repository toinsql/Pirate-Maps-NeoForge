package br.com.toin.piratemaps;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

final class ChartScreen extends Screen {
    private static final int FRAME = 42;
    private static final int HEADER = 32;
    private static final int PALETTE_LEFT = FRAME + 12;
    private static final int INK = 0xFF493323;
    private static final int PALE_INK = 0xFF755339;
    private static final int PAPER = 0xFFE7CB91;
    private static final int TEXTURE_SIZE = 128;
    private static final net.minecraft.resources.ResourceLocation PARCHMENT = PirateMaps.key("textures/gui/parchment.png");
    private final UUID id;
    private final LinkedHashMap<Long, String> cursorBiomes = new LinkedHashMap<>();
    private List<MapDocument.Landmark> landmarks = List.of();
    private List<ChartPositions.Mark> sharedPlayers = List.of();
    private MapDocument.Bounds paper;
    private final String dimension;
    private final boolean openedAtBench;
    private boolean bench;
    private boolean editor;
    private boolean manager;
    private boolean canShare;
    private boolean sharing;
    private boolean requestCrew;
    private Button crewButton;
    private Button sharingButton;
    private Button importButton;
    private int tool = -1;
    private int color = DyeColor.BLACK.getId();
    private int brushWidth;
    private int stamp;
    private final LinkedHashMap<UUID, ChartNotes.Note> notes = new LinkedHashMap<>();
    private final List<PaperShape.Point> stroke = new ArrayList<>();
    private EditBox noteLabel;
    private int typeSize = 2;
    private ChartNotes.Lettering proof;
    private boolean moving;
    private double gripX, gripZ;
    private int editLeft, editTop, editWidth, editHeight;
    private static final int[] CLOTH = {0xFFC65239, 0xFF338FA5, 0xFFD8A82E, 0xFF679342, 0xFF92548D};
    private static final net.minecraft.resources.ResourceLocation EDGE = PirateMaps.key("textures/gui/torn_chart.png");
    private UUID editingNote;
    private UUID readingClue;
    private PaperShape.Point labelAnchor;
    private long revision;
    private long noteRevision;
    private int operation = -1;
    private long selectionRevision;
    private boolean selecting;
    private final List<MapNetwork.Vertex> selection = new ArrayList<>();
    private List<MapNetwork.Vertex> cutOutline = List.of();
    private Grip grip;
    private Expansion expansion = new Expansion(0, 0, 0, 0);
    private double x;
    private double z;
    private static final int LAYER = MapDocument.SURFACE;
    private int ticks;
    private int lastViewRequest = -10;
    private MapNetwork.Vertex cursorCell;
    private int joinNoticeExpires;
    private Component joinNotice;
    private boolean artworkReady;
    private double zoom = 16;
    private double lastGuiScale;

    ChartScreen(MapNetwork.Snapshot initial) {
        super(Component.translatable("screen.pirate_maps.chart"));
        id = initial.id();
        ClientChartArtwork.forgetOpenShips(id);
        dimension = initial.dimension();
        openedAtBench = initial.bench();
        x = initial.centerX() + 0.5;
        z = initial.centerZ() + 0.5;
        update(initial);
    }

    void update(MapNetwork.Snapshot packet) {
        if (!id.equals(packet.id())) return;
        paper = packet.paper();
        if (revision != packet.revision()) cursorBiomes.clear();
        revision = packet.revision();
        bench = openedAtBench && packet.bench();
        noteRevision = packet.notes();
        editor = packet.editor();
        manager = packet.manager();
        canShare = packet.canShare();
        sharing = packet.sharing();
        if (sharingButton != null) refreshSharingButton();
        if (!editor) tool = -1;
        if (packet.cursor() != null) {
            var cursor = packet.cursor();
            cursorBiomes.put(key(cursor.cell().x(), cursor.cell().z()), cursor.key());
            if (cursorBiomes.size() > 256) cursorBiomes.pollFirstEntry();
        }
        landmarks = packet.landmarks();
        sharedPlayers = packet.players();
    }

    @Override
    protected void init() {
        double guiScale = minecraft.getWindow().getGuiScale();
        zoom = lastGuiScale == 0 ? 2.0 * ChartArtwork.PIXELS_PER_CELL / guiScale
                : zoom * lastGuiScale / guiScale;
        lastGuiScale = guiScale;
        var crewLabel = Component.translatable("screen.pirate_maps.crew");
        int tab = width - FRAME + 11;
        crewButton = addRenderableWidget(new ChartTab(tab, HEADER, 0xFF57933B, Items.WRITABLE_BOOK, crewLabel, button -> {
            requestCrew = true;
            PacketDistributor.sendToServer(new ChartCrew.Request(id, ChartCrew.VIEW, "", null));
        }));
        crewButton.visible = manager;
        sharingButton = addRenderableWidget(new ChartTab(tab, HEADER + 21, 0xFF4893BC, Items.ENDER_EYE, Component.empty(), button -> {
            int action = sharing ? ChartPositions.REVOKE : ChartPositions.ENABLE;
            PacketDistributor.sendToServer(new ChartPositions.Request(action, id, 0));
        }));
        refreshSharingButton();
        importButton = addRenderableWidget(new ChartTab(tab, HEADER + 42, 0xFFC07839, Items.MAP,
                ChartWaypointScreen.text("button"), button -> minecraft.setScreen(new ChartWaypointScreen(this, id))));
        if (noteLabel != null) {
            addRenderableWidget(noteLabel);
            setFocused(noteLabel);
        }
        importButton.setTooltip(Tooltip.create(ChartWaypointScreen.text("hint")));
        importButton.visible = editor && tool < 0 && operation < 0 && noteLabel == null;
    }

    void waypointImported() {
        joinNotice = ChartWaypointScreen.text("done");
        joinNoticeExpires = ticks + 100;
    }

    private void refreshSharingButton() {
        String label = sharing ? "hide_position" : "share_position";
        var message = Component.translatable("screen.pirate_maps." + label);
        sharingButton.setMessage(message);

        sharingButton.setTooltip(Tooltip.create(message.copy().append("\n").append(Component.translatable("screen.pirate_maps." + label + "_hint"))));
        sharingButton.active = sharing || canShare;
    }

    void showCrew(ChartCrew.Members crew) {
        if (!requestCrew || !id.equals(crew.chart()) || minecraft == null) return;
        requestCrew = false;
        minecraft.setScreen(new ChartCrewScreen(this, crew));
    }

    void updateNotes(MapNetwork.NotesBatch packet) {
        if (!id.equals(packet.id())) return;
        if (packet.first()) notes.clear();
        for (var note : packet.notes()) notes.put(note.id(), note);
    }

    void showJoinResult(MapNetwork.JoinStatus packet) {
        if (!id.equals(packet.id())) return;
        joinNotice = Component.translatable("screen.pirate_maps.join_" + packet.result().name().toLowerCase(java.util.Locale.ROOT));
        joinNoticeExpires = ticks + 100;
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void tick() {
        int elapsed = ++ticks - lastViewRequest;
        if (elapsed >= 10 || elapsed >= 4 && cursorCell != null
                && !cursorBiomes.containsKey(key(cursorCell.x(), cursorCell.z()))) requestView();
    }

    private void requestView() {
        lastViewRequest = ticks;
        PacketDistributor.sendToServer(new MapNetwork.View(id, Mth.floor(x), Mth.floor(z), LAYER,
                visiblePaper(FRAME, HEADER, width - FRAME, height - HEADER), cursorCell));
    }

    @Override
    public void render(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        crewButton.visible = manager && tool < 0 && noteLabel == null;
        sharingButton.visible = tool < 0 && noteLabel == null && (canShare || sharing);
        importButton.visible = editor && tool < 0 && operation < 0 && noteLabel == null;
        gui.fillGradient(0, 0, width, height, 0xAA100D0B, 0xD9090706);
        gui.fill(FRAME, HEADER, width - FRAME, height - HEADER, 0xFFEFD19F);
        if (width <= FRAME * 2 || height <= HEADER * 2) return;

        gui.enableScissor(FRAME, HEADER, width - FRAME, height - HEADER);
        int left = screenX(paper.minX());
        int top = screenY(paper.minZ());
        int right = screenX(paper.maxX());
        int bottom = screenY(paper.maxZ());

        drawParchment(gui, left, top, right, bottom);
        drawArtwork(gui, left, top, right, bottom);
        gui.renderOutline(left, top, right - left, bottom - top, 0x6092613B);
        drawShips(gui);
        for (var landmark : landmarks) if (landmark.icon().equals("death")) drawLandmark(gui, landmark);
        drawNotes(gui, mouseX, mouseY);
        for (var marker : sharedPlayers) drawDirection(gui, screenX(marker.x() / MapDocument.CELL_SIZE),
                screenY(marker.z() / MapDocument.CELL_SIZE), marker.yaw(), ChartMarkers.SHARED_PLAYER);
        drawPlayer(gui);
        if (bench && operation < 0 && tool < 0) drawGrips(gui);
        else if (bench) drawSelection(gui, mouseX, mouseY);
        gui.disableScissor();
        drawBinding(gui);
        drawCompass(gui);
        drawNavigation(gui, mouseX, mouseY);
        if (editor && operation < 0) drawTools(gui, mouseX, mouseY);

        Component controls = bench ? Component.translatable(switch (operation) {
            case MapNetwork.COPY -> "screen.pirate_maps.copy";
            case MapNetwork.CUT -> selection.isEmpty() || !cutOutline.isEmpty()
                    ? "screen.pirate_maps.cut" : "screen.pirate_maps.cut_too_complex";
            case MapNetwork.FILL -> "screen.pirate_maps.fill";
            default -> "screen.pirate_maps.expand";
        }) : Component.translatable("screen.pirate_maps.controls");
        if (tool == ChartNotes.CLUE) controls = Component.translatable("screen.pirate_maps.clue_controls");
        else if (tool == ChartNotes.STAMP) controls = Component.translatable("screen.pirate_maps.stamp_controls");
        else if (tool >= 0) controls = Component.translatable("screen.pirate_maps.art_controls");
        if (joinNotice != null && ticks < joinNoticeExpires) controls = joinNotice;
        int controlsRight = width - FRAME - 5;
        if (noteLabel != null) controls = Component.translatable(tool == ChartNotes.QUILL
                ? "screen.pirate_maps.typeset" : "screen.pirate_maps.enter_label");
        if (bench || tool >= 0 || (joinNotice != null && ticks < joinNoticeExpires)) {
            String hint = font.plainSubstrByWidth(controls.getString(), width - 28);
            int half = font.width(hint) / 2 + 5;
            gui.fill(width / 2 - half, height - 13, width / 2 + half, height, 0xF0352119);
            gui.drawCenteredString(font, hint, width / 2, height - 11, 0xFFFFE5B0);
        }
        var cursor = pointAt(mouseX, mouseY);
        int cellX = Mth.floor(cursor.x());
        int cellZ = Mth.floor(cursor.z());
        cursorCell = null;
        if (mouseX >= FRAME && mouseX < width - FRAME && mouseY >= HEADER && mouseY < height - HEADER && paper.contains(cellX, cellZ)) {
            cursorCell = new MapNetwork.Vertex(cellX, cellZ);
            String biomeKey = cursorBiomes.getOrDefault(key(cellX, cellZ), "");
            int worldX = Mth.floor(cursor.x() * MapDocument.CELL_SIZE);
            int worldZ = Mth.floor(cursor.z() * MapDocument.CELL_SIZE);
            Component position = Component.literal("X " + worldX + "  Z " + worldZ);
            if (noteLabel == null) {
                String line = position.getString();
                String[] parts = biomeKey.split(":", 2);
                if (parts.length == 2) {
                    var biome = Component.translatableWithFallback("biome." + parts[0] + "." + parts[1], parts[1].replace('_', ' '));
                    line += "   ·   " + biome.getString();
                }
                int start = FRAME + 78;
                line = font.plainSubstrByWidth(line, Math.max(1, controlsRight - start - 6));
                int end = start + font.width(line) + 5;
                gui.fill(start - 5, height - 30, end, height - 16, 0xFFF4D49C);
                gui.renderOutline(start - 5, height - 30, end - start + 5, 14, 0xFF995A32);
                gui.drawString(font, line, start, height - 27, INK, false);
            }
            for (var landmark : landmarks) {
                int px = screenX((double) landmark.x() / MapDocument.CELL_SIZE);
                int py = screenY((double) landmark.z() / MapDocument.CELL_SIZE);
                if (noteLabel != null || Math.abs(mouseX - px) > 5 || Math.abs(mouseY - py) > 6) continue;
                Component name;
                if (landmark.icon().equals("structure")) {
                    String path = landmark.type().replaceFirst("^[^:]+:", "");
                    name = Component.literal(path.replace('_', ' ').replace('/', ' '));
                } else {
                    name = Component.translatable("screen.pirate_maps.marker." + landmark.icon());
                }
                gui.renderTooltip(font, name, mouseX, mouseY);
                break;
            }
            if (noteLabel == null) for (var mark : sharedPlayers) {
                if (Math.abs(mouseX - screenX(mark.x() / MapDocument.CELL_SIZE)) <= 5
                        && Math.abs(mouseY - screenY(mark.z() / MapDocument.CELL_SIZE)) <= 6) {
                    gui.renderTooltip(font, Component.literal(mark.name()), mouseX, mouseY);
                    break;
                }
            }
        }
        drawClue(gui);
        if (noteLabel != null) drawEditor(gui);
        super.render(gui, mouseX, mouseY, partialTick);
    }

    @Override
    public void renderBackground(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        // The chart draws its own background before the map and the edit box.
    }

    private void drawParchment(GuiGraphics gui, int left, int top, int right, int bottom) {
        int visibleLeft = Math.max(left, FRAME);
        int visibleTop = Math.max(top, HEADER);
        int visibleRight = Math.min(right, width - FRAME);
        int visibleBottom = Math.min(bottom, height - HEADER);
        if (visibleLeft >= visibleRight || visibleTop >= visibleBottom) return;
        gui.enableScissor(visibleLeft, visibleTop, visibleRight, visibleBottom);
        int startX = visibleLeft - Math.floorMod(visibleLeft - left, TEXTURE_SIZE);
        int startY = visibleTop - Math.floorMod(visibleTop - top, TEXTURE_SIZE);
        for (int dy = startY; dy < visibleBottom; dy += TEXTURE_SIZE) {
            for (int dx = startX; dx < visibleRight; dx += TEXTURE_SIZE) {
                gui.blit(PARCHMENT, dx, dy, 0F, 0F, TEXTURE_SIZE, TEXTURE_SIZE, TEXTURE_SIZE, TEXTURE_SIZE);
            }
        }
        gui.disableScissor();
    }

    private void drawTools(GuiGraphics gui, int mouseX, int mouseY) {
        for (int index = ChartNotes.PIN; index <= ChartNotes.CLUE; index++) {
            int left = FRAME - 33, top = HEADER + index * 21;
            boolean hover = mouseX >= left && mouseX < left + 22 && mouseY >= top && mouseY < top + 19;
            ChartTab.paint(gui, left, top, CLOTH[index], index == tool || hover);
            Component label;
            if (index == ChartNotes.STAMP || index == ChartNotes.CLUE) {
                boolean clue = index == ChartNotes.CLUE;
                gui.blit(clue ? ChartStampArt.TREASURE : ChartStampArt.motif(stamp), left + 3, top + 1, 0, 0, 16, 16, 16, 16);
                label = Component.translatable(clue ? "screen.pirate_maps.clue" : "screen.pirate_maps.stamp");
            } else {
                var item = switch (index) {
                    case ChartNotes.PIN -> PirateMaps.MAP_PIN.get();
                    case ChartNotes.BRUSH -> PirateMaps.MAP_BRUSH.get();
                    default -> PirateMaps.MAP_QUILL.get();
                };
                gui.renderItem(item.getDefaultInstance(), left + 3, top + 1);
                label = item.getDescription();
            }
            if (noteLabel == null && hover) {
                gui.renderTooltip(font, label, mouseX, mouseY);
            }
        }
        if (tool < 0 || noteLabel != null) return;
        if (tool == ChartNotes.BRUSH || tool == ChartNotes.PIN || tool == ChartNotes.STAMP) {
            int end = PALETTE_LEFT + (tool == ChartNotes.BRUSH ? 146 : tool == ChartNotes.PIN ? 98 : 61);
            gui.fill(PALETTE_LEFT - 4, 2, end, 29, 0xFF4A281A);
            gui.renderOutline(PALETTE_LEFT - 4, 2, end - PALETTE_LEFT + 4, 27, 0xFFCE904D);
        }
        if (tool == ChartNotes.STAMP) {
            for (int index = 0; index < ChartStampArt.COUNT; index++) {
                int left = PALETTE_LEFT + index * 20;
                gui.fill(left, 5, left + 18, 24, index == stamp ? 0xFF8F613C : 0xFF39271E);
                gui.blit(ChartStampArt.motif(index), left + 1, 6, 0, 0, 16, 16, 16, 16);
                if (mouseX >= left && mouseX < left + 18 && mouseY >= 5 && mouseY < 24) {
                    gui.renderTooltip(font, Component.translatable("screen.pirate_maps.stamp_" + ChartStampArt.name(index)), mouseX, mouseY);
                }
            }
        }
        int limit = tool == ChartNotes.PIN || tool == ChartNotes.BRUSH ? 16 : 0;
        for (int index = 0; index < limit; index++) {
            int px = PALETTE_LEFT + index % 8 * 12;
            int py = 5 + index / 8 * 11;
            gui.fill(px, py, px + 10, py + 9, pigment(index));
            gui.renderOutline(px - 1, py - 1, 12, 11, index == color ? 0xFFFCE7BC : 0xFF17100B);
        }
        if (tool == ChartNotes.BRUSH) {
            for (int index = 0; index < 3; index++) {
                int left = PALETTE_LEFT + 100 + index * 15;
                gui.renderOutline(left, 8, 13, 14, index == brushWidth ? 0xFFFCE7BC : PALE_INK);
                gui.fill(left + 3, 15 - index, left + 10, 16 + index, 0xFFF6DBA3);
            }
        }
    }

    private static int pigment(int color) { return 0xFF000000 | DyeColor.byId(color).getTextureDiffuseColor(); }

    private void drawNotes(GuiGraphics gui, int mouseX, int mouseY) {
        int color = pigment(this.color);
        for (int i = 1; i < stroke.size(); i++) {
            var a = stroke.get(i - 1);
            var b = stroke.get(i);
            drawInkGuide(gui, a, b, color);
        }
        if (!insideMap(mouseX, mouseY)) return;
        var hovered = noteAt(pointAt(mouseX, mouseY));
        if (hovered != null && hovered.tool() == ChartNotes.PIN && !hovered.label().isBlank()) {
            gui.drawString(font, hovered.label(), mouseX + 7, mouseY - 9, INK, false);
        }
    }

    private void drawInkGuide(GuiGraphics gui, PaperShape.Point a, PaperShape.Point b, int color) {
        int ax = screenX(a.x()), ay = screenY(a.z()), bx = screenX(b.x()), by = screenY(b.z());
        int steps = Math.max(1, Math.max(Math.abs(bx - ax), Math.abs(by - ay)));
        for (int i = 0; i <= steps; i++) {
            int px = ax + (bx - ax) * i / steps;
            int py = ay + (by - ay) * i / steps;
            gui.fill(px - brushWidth, py - brushWidth, px + brushWidth + 1, py + brushWidth + 1, color);
        }
    }

    private PaperShape.Point pointAt(double mouseX, double mouseY) {
        return new PaperShape.Point(x + (mouseX - width / 2.0) / zoom, z + (mouseY - height / 2.0) / zoom);
    }

    private ChartNotes.Note noteAt(PaperShape.Point point) {
        for (var note : notes.reversed().values()) {
            if (note.tool() == ChartNotes.PIN) {
                double dx = point.x() - note.anchor().x(), dz = point.z() - note.anchor().z();
                double span = pinSize() / zoom;
                double head = -ChartPinGraphics.TIP * span;
                double tip = (1 - ChartPinGraphics.TIP) * span;
                if (dx >= head && dx <= tip && dz >= head && dz <= tip) return note;
                continue;
            }
            if (note.ink().contains(point.x(), point.z())) return note;
            if (note.tool() == ChartNotes.QUILL && note.ink().bounds().contains(Mth.floor(point.x()), Mth.floor(point.z()))) return note;
        }
        return null;
    }

    private void beginLabel(PaperShape.Point point, ChartNotes.Note note) {
        editingNote = note == null ? null : note.id();
        labelAnchor = tool == ChartNotes.QUILL ? snapped(point) : point;
        if (note != null && tool == ChartNotes.QUILL) typeSize = note.size();
        if (tool == ChartNotes.QUILL && zoom < 16 / minecraft.getWindow().getGuiScale()) {
            zoom = 32 / minecraft.getWindow().getGuiScale();
            x = labelAnchor.x() + Math.min(3, (width / 2.0 - FRAME - 8) / zoom);
            z = labelAnchor.z();
            requestView();
        }
        proof = null;
        int boxWidth = Math.max(32, Math.min(width - PALETTE_LEFT - FRAME, 240));
        boolean clue = tool == ChartNotes.CLUE;
        var label = Component.translatable(clue ? "screen.pirate_maps.clue" : "screen.pirate_maps.label");
        noteLabel = new EditBox(font, FRAME, HEADER, boxWidth, 18, label) {
            @Override
            public void renderWidget(GuiGraphics g, int mx, int my, float partial) {
                if (tool != ChartNotes.QUILL) super.renderWidget(g, mx, my, partial);
            }
        };
        noteLabel.setResponder(value -> proof = null);
        noteLabel.setMaxLength(clue ? ChartNotes.CLUE_LENGTH : ChartNotes.LABEL_LENGTH);
        noteLabel.setHint(label);
        noteLabel.setValue(note == null ? "" : note.label());
        addRenderableWidget(noteLabel);
        setFocused(noteLabel);
    }

    private static PaperShape.Point snapped(PaperShape.Point p) {
        return new PaperShape.Point(Math.round(p.x() * 16) / 16.0, Math.round(p.z() * 16) / 16.0);
    }

    private void resizeText(int direction) {
        typeSize = Math.clamp(typeSize + direction, 0, ChartNotes.SIZES.length - 1);
        proof = null;
    }

    private void drawEditor(GuiGraphics gui) {
        int ax = screenX(labelAnchor.x()), ay = screenY(labelAnchor.z());
        if (tool != ChartNotes.QUILL) {
            noteLabel.setX(Math.clamp(ax - noteLabel.getWidth() / 2, FRAME, width - FRAME - noteLabel.getWidth()));
            noteLabel.setY(Math.clamp(ay + 7, HEADER, height - HEADER - 19));
            if (tool == ChartNotes.PIN) ChartPinGraphics.draw(gui, ax, ay, pinSize(), color);
            return;
        }
        if (proof == null) proof = ChartNotes.lettering(noteLabel.getValue(), typeSize);
        double scale = zoom / 16;
        int[] advances = proof.advances();
        int cursor = Math.min(noteLabel.getCursorPosition(), advances.length - 1);
        editLeft = ax - 3;
        editTop = ay - 3;
        editWidth = Math.max(56, (int) Math.ceil(advances[advances.length - 1] * scale) + 8);
        editHeight = Math.max(12, (int) Math.ceil(proof.height() * scale) + 6);
        if (!moving) {
            int end = Math.min(editWidth, (int) Math.round(advances[cursor] * scale) + 10);
            int right = editLeft + (editWidth < width - 2 * FRAME - 6 ? editWidth : end);
            int offsetX = Math.max(0, right - (width - FRAME - 3));
            if (editLeft + end < FRAME + 8) offsetX = editLeft + end - FRAME - 8;
            int offsetY = Math.max(0, editTop + editHeight - (height - HEADER - 3));
            if (editTop < HEADER) offsetY = editTop - HEADER - 3;
            if (offsetX != 0 || offsetY != 0) {
                x += offsetX / zoom;
                z += offsetY / zoom;
                editLeft -= offsetX;
                ax -= offsetX;
                editTop -= offsetY;
                ay -= offsetY;
            }
        }
        int bar = editorBar(), bx = editorButtons();
        gui.enableScissor(FRAME, HEADER, width - FRAME, height - HEADER);
        gui.fill(editLeft, editTop, editLeft + editWidth, editTop + editHeight, 0xD9F9E2AC);
        gui.renderOutline(editLeft, editTop, editWidth, editHeight, 0xFF99532B);
        if (noteLabel.getValue().isEmpty()) gui.drawString(font, Component.translatable("screen.pirate_maps.label"), ax, ay, PALE_INK, false);
        int selected = noteLabel.getHighlighted().length();
        if (selected > 0) {
            int other = cursor + selected <= advances.length - 1 &&
                    noteLabel.getValue().startsWith(noteLabel.getHighlighted(), cursor) ? cursor + selected : Math.max(0, cursor-selected);
            gui.fill(ax + (int) (advances[Math.min(other,cursor)] * scale), ay,
                    ax + (int) (advances[Math.max(other,cursor)] * scale), ay + editHeight - 6, 0x667CAAAD);
        }
        for (var r : proof.runs()) {
            int l = ax + (int) Math.round(r.left() * scale), t = ay + (int) Math.round(r.row() * scale);
            gui.fill(l, t, Math.max(l+1, ax + (int) Math.round(r.right() * scale)),
                    Math.max(t+1, ay + (int) Math.round((r.row()+1) * scale)), INK);
        }
        if (ticks % 16 < 10) {
            int caret = ax + (int) Math.round(advances[cursor] * scale);
            gui.fill(caret, ay, caret+1, ay + editHeight - 6, 0xFFA23D21);
        }
        gui.disableScissor();
        gui.fill(bx, bar, bx + 78, bar + 15, 0xFF552E1D);
        gui.renderOutline(bx, bar, 78, 15, 0xFFBD8344);
        gui.drawCenteredString(font, "-", bx+8, bar+4, 0xFFFFE3AC);
        gui.drawCenteredString(font, ChartNotes.SIZES[typeSize] + "px", bx+30, bar+4, 0xFFFFE3AC);
        gui.drawCenteredString(font, "+", bx+53, bar+4, 0xFFFFE3AC);
        gui.fill(bx+61,bar+1,bx+77,bar+14,0xFF56723B);
        gui.drawCenteredString(font, "✓", bx+69, bar+4, 0xFFFFF1D1);
    }

    private int editorBar() {
        return Math.clamp(editTop < HEADER + 17 ? editTop + editHeight + 1 : editTop - 16, HEADER, height - HEADER - 15);
    }

    private int editorButtons() {
        return Math.clamp(editLeft, FRAME, width - FRAME - 78);
    }

    private boolean editClick(double mx, double my, int button) {
        if (tool != ChartNotes.QUILL) return super.mouseClicked(mx, my, button);
        if (button != 0) return true;
        int bx = editorButtons(), by = editorBar();
        if (my >= by && my < by + 15 && mx >= bx && mx < bx + 78) {
            if (mx >= bx + 61) return keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0);
            if (mx < bx + 16) resizeText(-1);
            if (mx >= bx + 45) resizeText(1);
            return true;
        }
        if (insideMap(mx, my)) {
            var p = pointAt(mx, my);
            boolean within = mx >= editLeft && mx <= editLeft+editWidth && my >= editTop && my <= editTop+editHeight;
            if (!within) labelAnchor = snapped(p);
            gripX = p.x() - labelAnchor.x();
            gripZ = p.z() - labelAnchor.z();
            moving = true;
            if (within && proof != null) {
                int i = 0;
                double u = (mx - screenX(labelAnchor.x())) * 16 / zoom;
                int[] widths = proof.advances();
                while (i+1 < widths.length && (widths[i] + widths[i+1]) * .5 < u) i++;
                noteLabel.setCursorPosition(i);
                noteLabel.setHighlightPos(i);
            }
        }
        return true;
    }

    private void endLabel() {
        removeWidget(noteLabel);
        setFocused(null);
        noteLabel = null;
        moving = false;
        proof = null;
        editingNote = null;
    }

    private void noteCommand(int action, UUID note, String label, List<PaperShape.Point> points) {
        int variant = tool == ChartNotes.QUILL ? typeSize : tool == ChartNotes.STAMP ? stamp : brushWidth;
        PacketDistributor.sendToServer(new MapNetwork.EditNote(id, action, note, Math.max(0, tool), color, variant,
                label, LAYER, Mth.floor(x), Mth.floor(z), points));
    }

    private void drawClue(GuiGraphics gui) {
        if (readingClue == null || tool >= 0 || noteLabel != null || operation >= 0) return;
        var clue = notes.get(readingClue);
        if (clue == null || clue.tool() != ChartNotes.CLUE) return;
        int boxWidth = Math.min(241, width - 2 * FRAME - 16);
        if (boxWidth <= 32) return;
        var lines = font.split(Component.literal(clue.label()), boxWidth - 20);
        int left = (width - boxWidth) / 2;
        int bottom = height - HEADER - 8;
        int top = bottom - 30 - lines.size() * 11;
        gui.fill(left + 2, top + 2, left + boxWidth + 2, bottom + 2, 0x99412519);
        gui.fillGradient(left, top, left + boxWidth, bottom, 0xFFF0D8A6, 0xFFDEC091);
        gui.renderOutline(left, top, boxWidth, bottom - top, PALE_INK);
        gui.blit(ChartStampArt.TREASURE, left + 7, top + 5, 0, 0, 16, 16, 16, 16);
        gui.drawString(font, Component.translatable("screen.pirate_maps.clue"), left + 26, top + 9, INK, false);
        for (int i = 0; i < lines.size(); i++) gui.drawString(font, lines.get(i), left + 10, top + 24 + i * 11, INK, false);
    }

    private void drawArtwork(GuiGraphics gui, int left, int top, int right, int bottom) {
        artworkReady = true;
        int visibleLeft = Math.max(left, FRAME), visibleTop = Math.max(top, HEADER);
        int visibleRight = Math.min(right, width - FRAME), visibleBottom = Math.min(bottom, height - HEADER);
        if (visibleLeft >= visibleRight || visibleTop >= visibleBottom) return;
        gui.enableScissor(visibleLeft, visibleTop, visibleRight, visibleBottom);
        var visible = visiblePaper(visibleLeft, visibleTop, visibleRight, visibleBottom);
        if (visible == null) {
            gui.disableScissor();
            return;
        }
        var window = ChartTile.fit(visible, 64);
        double screenPitch = zoom * minecraft.getWindow().getGuiScale();
        while (window.level() < 4 && screenPitch * (1 << window.level()) < ChartArtwork.PIXELS_PER_CELL)
            window = ChartTile.atLevel(visible, window.level() + 1);
        int section = ChartTile.cells(window.level()), size = ChartArtwork.SIZE;
        var pins = new ArrayList<ArtworkNetwork.Pin>();
        for (int sz = window.top(); sz <= window.bottom(); sz++) {
            for (int sx = window.left(); sx <= window.right(); sx++) {
                var texture = ClientChartArtwork.get(id, 0, new ChartTile(sx, sz, window.level()), revision, noteRevision);
                if (texture == null || texture.revision() < revision || texture.notes() < noteRevision) artworkReady = false;
                if (texture == null) continue;
                int tileX = screenX(sx * section), tileY = screenY(sz * section);
                int tileW = screenX((sx + 1) * section) - tileX, tileH = screenY((sz + 1) * section) - tileY;
                gui.blit(texture.location(), tileX, tileY, tileW, tileH, ChartArtwork.GUTTER, ChartArtwork.GUTTER,
                        ChartArtwork.CORE, ChartArtwork.CORE, size, size);
                pins.addAll(texture.pins());
            }
        }
        int pinSize = pinSize();
        for (var pin : pins) ChartPinGraphics.draw(gui, screenX(pin.x()), screenY(pin.z()), pinSize, pin.color());
        gui.disableScissor();
    }

    private MapDocument.Bounds visiblePaper(int left, int top, int right, int bottom) {
        if (left >= right || top >= bottom) return null;
        var start = pointAt(left, top);
        var end = pointAt(right - 1, bottom - 1);
        int minX = Math.max(paper.minX(), Mth.floor(start.x())), minZ = Math.max(paper.minZ(), Mth.floor(start.z()));
        int maxX = Math.min(paper.maxX(), Mth.floor(end.x()) + 1), maxZ = Math.min(paper.maxZ(), Mth.floor(end.z()) + 1);
        return minX < maxX && minZ < maxZ ? new MapDocument.Bounds(minX, minZ, maxX, maxZ) : null;
    }

    boolean artworkReady() { return artworkReady; }

    private int pinSize() {
        return Math.clamp((int) Math.round(zoom * ChartPinGraphics.VIEW_SCALE), 15, 34);
    }

    private void drawLandmark(GuiGraphics gui, MapDocument.Landmark landmark) {
        int px = screenX((double) landmark.x() / MapDocument.CELL_SIZE);
        int py = screenY((double) landmark.z() / MapDocument.CELL_SIZE);
        if (landmark.icon().equals("death")) {
            gui.pose().pushPose();
            gui.pose().translate(px, py, 0);
            float scale = (float) (zoom / ChartArtwork.PIXELS_PER_CELL);
            gui.pose().scale(scale, scale, 1);
            for (var pixel : ChartMarkers.DEATH) gui.fill(pixel.left(), pixel.top(), pixel.right(), pixel.bottom(), pixel.color());
            gui.pose().popPose();
        }
    }

    private void drawShips(GuiGraphics gui) {
        double scale = zoom / MapDocument.CELL_SIZE;
        for (var ship : ClientChartArtwork.ships(id, false)) {
            float ux = (float) (ship.xx() * scale), uy = (float) (ship.xz() * scale);
            float vx = (float) (ship.zx() * scale), vy = (float) (ship.zz() * scale);
            boolean flip = ux * vy - uy * vx < 0;
            var transform = new org.joml.Matrix4f().m00(flip ? -ux : ux).m01(flip ? -uy : uy).m10(vx).m11(vy);
            for (var run : ship.runs()) {
                double localX = run.x() + (flip ? run.width() : 0);
                double sw = width / 2.0 + (ship.x(localX, run.y(), run.z()) / MapDocument.CELL_SIZE - x) * zoom;
                double sh = height / 2.0 + (ship.z(localX, run.y(), run.z()) / MapDocument.CELL_SIZE - z) * zoom;
                if (sw < -50 || sw > width + 50 || sh < -50 || sh > height + 50) continue;
                gui.pose().pushPose();
                gui.pose().translate(sw, sh, 0);
                gui.pose().mulPose(transform);
                gui.fill(0, 0, run.width(), run.depth(), 0xFF684331);
                gui.pose().popPose();
            }
        }
    }

    private void drawPlayer(GuiGraphics gui) {
        if (minecraft == null || minecraft.player == null || !dimension.equals(PirateMaps.dimension(minecraft.player.level()))) return;
        var world = SableCharts.toWorld(minecraft.player.level(), minecraft.player.position());
        double playerX = world.x() / MapDocument.CELL_SIZE;
        double playerZ = world.z() / MapDocument.CELL_SIZE;
        int px = Mth.clamp(screenX(playerX), FRAME + 5, width - FRAME - 5);
        int py = Mth.clamp(screenY(playerZ), HEADER + 5, height - HEADER - 5);
        drawDirection(gui, px, py, minecraft.player.getYRot(), ChartMarkers.PLAYER);
    }

    private void drawDirection(GuiGraphics gui, int px, int py, float yaw, List<ChartMarkers.Mark> marker) {
        gui.pose().pushPose();
        gui.pose().translate(px, py, 0);
        gui.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(yaw + 180));
        float scale = (float) (zoom / ChartArtwork.PIXELS_PER_CELL);
        gui.pose().scale(scale, scale, 1);
        for (var pixel : marker) gui.fill(pixel.left(), pixel.top(), pixel.right(), pixel.bottom(), pixel.color());
        gui.pose().popPose();
    }

    private void drawBinding(GuiGraphics gui) {
        // Nine sections keep the torn corners at native resolution on every screen.
        int[] dx = {FRAME - 18, FRAME + 6, width - FRAME - 6, width - FRAME + 18};
        int[] dy = {HEADER - 18, HEADER + 6, height - HEADER - 6, height - HEADER + 18};
        int[] u = {0, 24, 356, 380}, v = {0, 24, 178, 202};
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) {
            if (i == 1 && j == 1) continue;
            gui.blit(EDGE, dx[i], dy[j], dx[i+1]-dx[i], dy[j+1]-dy[j], u[i], v[j],
                    u[i+1]-u[i], v[j+1]-v[j], 380, 202);
        }
    }

    private void drawNavigation(GuiGraphics gui, int mx, int my) {
        int top = height - HEADER;
        for (int i = 0; i < 3; i++) {
            int left = FRAME + i * 23;
            boolean hover = mx >= left && mx < left + 22 && my >= top && my < top + 19;
            ChartTab.paint(gui, left, top, CLOTH[3-i], hover);
            if (i == 1) gui.renderItem(Items.COMPASS.getDefaultInstance(), left + 3, top + 1);
            else {
                gui.fill(left+7, top+9, left+16, top+11, 0xFFFFEEBE);
                if (i == 2) gui.fill(left+10, top+6, left+12, top+14, 0xFFFFEEBE);
            }
            if (hover) gui.renderTooltip(font, Component.translatable("screen.pirate_maps.controls"), mx, my);
        }
    }

    private void drawCompass(GuiGraphics gui) {
        if (width < 150 || height < 110) return;
        int px = width - FRAME - 20;
        int py = HEADER + 22;
        for (int dy = -16; dy <= 16; dy++) {
            int radius = (int) Math.sqrt(256 - dy * dy);
            gui.fill(px - radius, py + dy, px + radius + 1, py + dy + 1, 0xFFCA9150);
            if (radius > 2 && Math.abs(dy) < 15)
                gui.fill(px - radius + 2, py + dy, px + radius - 1, py + dy + 1, 0xFFF3D7A0);
            gui.fill(px - radius, py + dy, px - radius + 1, py + dy + 1, INK);
            gui.fill(px + radius, py + dy, px + radius + 1, py + dy + 1, INK);
        }
        gui.blit(ChartStampArt.motif(1), px - 11, py - 9, 22, 22, 0, 0, 16, 16, 16, 16);
        py += 2;
        gui.hLine(px - 11, px + 11, py, PALE_INK);
        for (int row = 0; row < 9; row++) {
            int span = row / 3;
            gui.fill(px - span, py - 8 + row, px + span + 1, py - 7 + row, 0xFF8C3B29);
            gui.fill(px - span, py + 8 - row, px + span + 1, py + 9 - row, INK);
        }
        gui.fill(px - 1, py - 1, px + 2, py + 2, 0xFFF5C45D);
        gui.drawString(font, "N", px - 3, py - 15, INK, false);
    }

    private void drawGrips(GuiGraphics gui) {
        var display = paper.expand(expansion.left(), expansion.top(), expansion.right(), expansion.bottom());
        int left = screenX(display.minX());
        int top = screenY(display.minZ());
        int right = screenX(display.maxX());
        int bottom = screenY(display.maxZ());
        if (grip != null) gui.renderOutline(left, top, right - left, bottom - top, 0xFFF8DEA6);
        for (int px : new int[] {left, right}) {
            for (int py : new int[] {top, bottom}) {
                gui.fill(px - 4, py - 4, px + 5, py + 5, INK);
                gui.fill(px - 2, py - 2, px + 3, py + 3, 0xFFF6DBA3);
            }
        }
    }

    private void drawSelection(GuiGraphics gui, int mouseX, int mouseY) {
        if (selection.isEmpty()) return;
        int color = operation == MapNetwork.CUT ? 0xFF7F2920 : 0xFF3F685A;
        if (operation == MapNetwork.CUT) {
            for (int i = 1; i < cutOutline.size(); ++i) drawCutEdge(gui, cutOutline.get(i - 1), cutOutline.get(i), color);
            for (var vertex : selection) {
                int px = screenX(vertex.x());
                int py = screenY(vertex.z());
                gui.fill(px - 2, py - 2, px + 3, py + 3, color);
            }
        } else {
            var a = selection.getFirst();
            var b = selecting ? toVertex(mouseX, mouseY) : selection.getLast();
            int left = screenX(Math.min(a.x(), b.x()));
            int top = screenY(Math.min(a.z(), b.z()));
            int right = screenX(Math.max(a.x(), b.x()));
            int bottom = screenY(Math.max(a.z(), b.z()));
            if (right > left && bottom > top) gui.renderOutline(left, top, right - left, bottom - top, color);
        }
    }

    private void drawCutEdge(GuiGraphics gui, MapNetwork.Vertex a, MapNetwork.Vertex b, int color) {
        int ax = screenX(a.x()), ay = screenY(a.z()), bx = screenX(b.x()), by = screenY(b.z());
        int left = Math.max(FRAME, Math.min(ax, bx)), right = Math.min(width - FRAME, Math.max(ax, bx) + 1);
        int top = Math.max(HEADER, Math.min(ay, by)), bottom = Math.min(height - HEADER, Math.max(ay, by) + 1);
        if (left < right && top < bottom) gui.fill(left, top, right, bottom, color);
    }

    private boolean insideMap(double mouseX, double mouseY) {
        return mouseX >= FRAME && mouseX < width - FRAME && mouseY >= HEADER && mouseY < height - HEADER;
    }

    private MapNetwork.Vertex toVertex(double mouseX, double mouseY) {
        int vx = (int) Math.round(x + (mouseX - width / 2.0) / zoom);
        int vz = (int) Math.round(z + (mouseY - height / 2.0) / zoom);
        return new MapNetwork.Vertex(Mth.clamp(vx, paper.minX(), paper.maxX()), Mth.clamp(vz, paper.minZ(), paper.maxZ()));
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (noteLabel != null) return editClick(mouseX, mouseY, button);
        if (button == 0 && mouseY >= height - HEADER && mouseY < height - HEADER + 19
                && mouseX >= FRAME && mouseX < FRAME + 69) {
            int index = (int) (mouseX - FRAME) / 23;
            return index == 1 ? keyPressed(GLFW.GLFW_KEY_HOME, 0, 0)
                    : mouseScrolled(width / 2.0, height / 2.0, 0, index - 1);
        }
        if (editor && operation < 0) {
            if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && selectTool(mouseX, mouseY)) return true;
            if (tool >= 0 && insideMap(mouseX, mouseY)) {
                var point = pointAt(mouseX, mouseY);
                var note = noteAt(point);
                if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT && note != null) {
                    noteCommand(ChartNoteCommands.ERASE, note.id(), "", List.of());
                    return true;
                }
                if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                    if (hasShiftDown() && note != null && note.tool() != ChartNotes.BRUSH && note.tool() != ChartNotes.STAMP) {
                        if (tool != note.tool()) color = note.color();
                        tool = note.tool();
                        beginLabel(note.anchor(), note);
                    } else if (tool == ChartNotes.BRUSH) {
                        stroke.clear();
                        stroke.add(point);
                    } else if (tool == ChartNotes.STAMP) {
                        noteCommand(ChartNoteCommands.PLACE, null, "", List.of(point));
                    } else {
                        beginLabel(point, null);
                    }
                    return true;
                }
            }
        }
        if (operation < 0 && tool < 0 && button == GLFW.GLFW_MOUSE_BUTTON_LEFT && insideMap(mouseX, mouseY)) {
            var note = noteAt(pointAt(mouseX, mouseY));
            if (note != null && note.tool() == ChartNotes.CLUE) {
                readingClue = note.id().equals(readingClue) ? null : note.id();
                return true;
            }
            readingClue = null;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT && insideMap(mouseX, mouseY)) {
            for (var marker : landmarks) {
                if (marker.icon().equals("death") && Math.abs(mouseX - screenX((double) marker.x() / MapDocument.CELL_SIZE)) <= 5
                        && Math.abs(mouseY - screenY((double) marker.z() / MapDocument.CELL_SIZE)) <= 6) {
                    PacketDistributor.sendToServer(new MapNetwork.EraseDeath(id, marker.type()));
                    return true;
                }
            }
        }
        if (bench && button == GLFW.GLFW_MOUSE_BUTTON_LEFT && insideMap(mouseX, mouseY)) {
            if (operation >= 0) {
                if (operation != MapNetwork.CUT) { selection.clear(); selecting = true; }
                if (selection.isEmpty()) selectionRevision = revision;
                if (selection.size() < MapNetwork.MAX_VERTICES) {
                    selection.add(toVertex(mouseX, mouseY));
                    if (operation == MapNetwork.CUT) cutOutline = GridCut.trace(selection);
                }
                return true;
            }
            for (boolean left : new boolean[] {true, false}) {
                for (boolean top : new boolean[] {true, false}) {
                    double px = screenX(left ? paper.minX() : paper.maxX());
                    double py = screenY(top ? paper.minZ() : paper.maxZ());
                    if (Math.abs(mouseX - px) <= 8 && Math.abs(mouseY - py) <= 8) {
                        grip = new Grip(left, top, mouseX, mouseY, paper);
                        return true;
                    }
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        if (moving && button == 0 && noteLabel != null) {
            var p = pointAt(mouseX, mouseY);
            if (insideMap(mouseX, mouseY)) labelAnchor = snapped(new PaperShape.Point(p.x() - gripX, p.z() - gripZ));
            return true;
        }
        if (noteLabel != null) return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
        if (tool == ChartNotes.BRUSH && button == GLFW.GLFW_MOUSE_BUTTON_LEFT && !stroke.isEmpty()) {
            if (insideMap(mouseX, mouseY)) {
                var point = pointAt(mouseX, mouseY);
                var last = stroke.getLast();
                if (Math.hypot(point.x() - last.x(), point.z() - last.z()) >= 0.12) {
                    if (stroke.size() == ChartNotes.MAX_POINTS) {
                        noteCommand(ChartNoteCommands.PLACE, null, "", List.copyOf(stroke));
                        stroke.clear();
                        stroke.add(last);
                    }
                    stroke.add(point);
                }
            }
            return true;
        }
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT && button != GLFW.GLFW_MOUSE_BUTTON_MIDDLE) return false;
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && operation >= 0) return true;
        if (grip != null) {
            double step = MapDocument.CELLS_PER_PAPER_BLOCK * zoom;
            int horizontal = (int) Math.round((mouseX - grip.startX()) / step);
            int vertical = (int) Math.round((mouseY - grip.startY()) / step);
            expansion = new Expansion(grip.left() ? Math.max(0, -horizontal) : 0, grip.top() ? Math.max(0, -vertical) : 0,
                    grip.left() ? 0 : Math.max(0, horizontal), grip.top() ? 0 : Math.max(0, vertical));
            return true;
        }
        x = Mth.clamp(x - deltaX / zoom, paper.minX(), paper.maxX());
        z = Mth.clamp(z - deltaY / zoom, paper.minZ(), paper.maxZ());
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (moving) { moving = false; return true; }
        if (tool == ChartNotes.BRUSH && button == GLFW.GLFW_MOUSE_BUTTON_LEFT && !stroke.isEmpty()) {
            noteCommand(ChartNoteCommands.PLACE, null, "", List.copyOf(stroke));
            stroke.clear();
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && selecting) {
            selection.add(toVertex(mouseX, mouseY));
            selecting = false;
            return true;
        }
        if (grip == null || button != GLFW.GLFW_MOUSE_BUTTON_LEFT) return super.mouseReleased(mouseX, mouseY, button);
        if (expansion.left() + expansion.top() + expansion.right() + expansion.bottom() > 0) {
            PacketDistributor.sendToServer(new MapNetwork.Resize(id, grip.prior(), expansion.left(), expansion.top(),
                    expansion.right(), expansion.bottom(), Mth.floor(x), Mth.floor(z), LAYER));
        }
        grip = null;
        expansion = new Expansion(0, 0, 0, 0);
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (noteLabel != null && tool == ChartNotes.QUILL) {
            resizeText((int) Math.signum(vertical));
            return true;
        }
        if (grip != null || noteLabel != null || !stroke.isEmpty()) return true;
        double previous = zoom;
        double unit = ChartArtwork.PIXELS_PER_CELL / minecraft.getWindow().getGuiScale();
        double factor = zoom / unit;
        int turns = Math.clamp((int) Math.ceil(Math.abs(vertical) / 2), 1, 8);
        for (int i = 0; i < turns && vertical != 0; i++) {
            if (vertical > 0) factor = factor < 1 ? Math.scalb(1.0, Math.getExponent(factor) + 1) : Math.floor(factor) + 1;
            else factor = factor <= 1 ? Math.scalb(1.0, Math.getExponent(Math.nextDown(factor))) : Math.ceil(factor) - 1;
        }
        zoom = Mth.clamp(factor * unit, Math.min(0.5, fitZoom()), Math.floor(44 / unit) * unit);
        x = Mth.clamp(x + (mouseX - width / 2.0) * (1 / previous - 1 / zoom), paper.minX(), paper.maxX());
        z = Mth.clamp(z + (mouseY - height / 2.0) * (1 / previous - 1 / zoom), paper.minZ(), paper.maxZ());
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (noteLabel != null) {
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                if (tool != ChartNotes.PIN && noteLabel.getValue().isBlank()) return true;
                if (tool == ChartNotes.QUILL && !paper.contains(Mth.floor(labelAnchor.x()), Mth.floor(labelAnchor.z()))) return true;
                noteCommand(editingNote == null ? ChartNoteCommands.PLACE : ChartNoteCommands.REVISE,
                        editingNote, noteLabel.getValue(), List.of(labelAnchor));
                endLabel();
                return true;
            }
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                endLabel();
                return true;
            }
            return super.keyPressed(key, scan, modifiers);
        }
        if (editor && tool >= 0 && hasControlDown() && (key == GLFW.GLFW_KEY_Z || key == GLFW.GLFW_KEY_Y)) {
            noteCommand(key == GLFW.GLFW_KEY_Y || hasShiftDown() ? ChartNoteCommands.REDO : ChartNoteCommands.UNDO,
                    null, "", List.of());
            return true;
        }
        if (tool >= 0 && key == GLFW.GLFW_KEY_ESCAPE) {
            tool = -1;
            stroke.clear();
            return true;
        }
        if (key == GLFW.GLFW_KEY_HOME) {
            x = (paper.minX() + (double) paper.maxX()) / 2;
            z = (paper.minZ() + (double) paper.maxZ()) / 2;
            zoom = fitZoom();
            requestView();
            return true;
        }
        if (bench && key == GLFW.GLFW_KEY_J && minecraft != null && minecraft.player != null) {
            UUID main = PirateMaps.mapId(minecraft.player.getMainHandItem());
            UUID off = PirateMaps.mapId(minecraft.player.getOffhandItem());
            UUID fragment = id.equals(main) ? off : id.equals(off) ? main : null;
            if (fragment == null || id.equals(fragment)) {
                showJoinResult(new MapNetwork.JoinStatus(id, Cartography.JoinResult.HANDS));
            } else {
                PacketDistributor.sendToServer(new MapNetwork.JoinPaper(id, fragment, Mth.floor(x), Mth.floor(z)));
            }
            return true;
        }
        if (bench && (key == GLFW.GLFW_KEY_C || key == GLFW.GLFW_KEY_X || key == GLFW.GLFW_KEY_F)) {
            tool = -1;
            stroke.clear();
            operation = key == GLFW.GLFW_KEY_C ? MapNetwork.COPY : key == GLFW.GLFW_KEY_X ? MapNetwork.CUT : MapNetwork.FILL;
            selection.clear();
            selecting = false;
            return true;
        }
        if (bench && operation >= 0 && key == GLFW.GLFW_KEY_ENTER && selection.size() >= (operation == MapNetwork.CUT ? 3 : 2)) {
            if (operation == MapNetwork.CUT && cutOutline.isEmpty()) return true;
            PacketDistributor.sendToServer(new MapNetwork.EditPaper(id, selectionRevision, operation, List.copyOf(selection),
                    Mth.floor(x), Mth.floor(z), LAYER));
            selection.clear();
            return true;
        }
        if (operation >= 0 && key == GLFW.GLFW_KEY_ESCAPE) {
            operation = -1;
            selection.clear();
            selecting = false;
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    private boolean selectTool(double mouseX, double mouseY) {
        if (mouseX >= FRAME - 33 && mouseX < FRAME - 11 && mouseY >= HEADER && mouseY < HEADER + 105) {
            int index = (int) (mouseY - HEADER) / 21;
            if ((mouseY - HEADER) % 21 >= 19) return false;
            tool = tool == index ? -1 : index;
            readingClue = null;
            return true;
        }
        if (tool == ChartNotes.STAMP && mouseY >= 5 && mouseY < 24
                && mouseX >= PALETTE_LEFT && mouseX < PALETTE_LEFT + ChartStampArt.COUNT * 20) {
            stamp = ((int) mouseX - PALETTE_LEFT) / 20;
            return true;
        }
        if ((tool == ChartNotes.PIN || tool == ChartNotes.BRUSH) && mouseY >= 5 && mouseY < 27
                && mouseX >= PALETTE_LEFT && mouseX < PALETTE_LEFT + 96) {
            color = ((int) mouseY - 5) / 11 * 8 + ((int) mouseX - PALETTE_LEFT) / 12;
            return true;
        }
        if (tool == ChartNotes.BRUSH && mouseY >= 8 && mouseY < 22 && mouseX >= PALETTE_LEFT + 100 && mouseX < PALETTE_LEFT + 145) {
            brushWidth = ((int) mouseX - PALETTE_LEFT - 100) / 15;
            return true;
        }
        return false;
    }

    private int screenX(double cell) { return (int) Math.round(width / 2.0 + (cell - x) * zoom); }

    private double fitZoom() {
        double fit = Math.min(Math.max(1, width - FRAME * 2 - 8) / (double) (paper.maxX() - paper.minX()),
                Math.max(1, height - HEADER * 2 - 8) / (double) (paper.maxZ() - paper.minZ()));
        double unit = ChartArtwork.PIXELS_PER_CELL / minecraft.getWindow().getGuiScale();
        if (fit >= unit) return Math.floor(fit / unit) * unit;
        return Math.scalb(unit, Math.getExponent(fit / unit));
    }
    private int screenY(double cell) { return (int) Math.round(height / 2.0 + (cell - z) * zoom); }
    private static long key(int x, int z) { return (long) x << 32 | (z & 0xFFFFFFFFL); }

    private record Grip(boolean left, boolean top, double startX, double startY, MapDocument.Bounds prior) {}
    private record Expansion(int left, int top, int right, int bottom) {}
}
