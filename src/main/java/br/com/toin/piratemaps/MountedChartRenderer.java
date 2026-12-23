package br.com.toin.piratemaps;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

final class MountedChartRenderer extends EntityRenderer<MountedChart> {
    private static final ResourceLocation PARCHMENT = PirateMaps.key("textures/gui/parchment.png");
    static final ResourceLocation EDGE = PirateMaps.key("textures/gui/torn_chart.png");

    MountedChartRenderer(EntityRendererProvider.Context context) { super(context); }

    @Override
    public ResourceLocation getTextureLocation(MountedChart chart) { return PARCHMENT; }

    @Override
    public void render(MountedChart chart, float rotation, float partialTick, PoseStack stack, MultiBufferSource buffers, int light) {
        Direction right = chart.right();
        Direction down = chart.face() == Direction.UP ? right.getClockWise() : Direction.DOWN;
        var sheet = new Frame(Vec3.atLowerCornerOf(right.getNormal()), Vec3.atLowerCornerOf(down.getNormal()),
                Vec3.atLowerCornerOf(chart.face().getNormal()), chart.sheetOrigin().subtract(chart.position()));
        var part = chart.part();
        int width = chart.paperWidth(), height = chart.paperHeight();
        var frame = inset(sheet, width, height);
        var layout = chart.artwork();
        var pose = stack.last();
        var page = layout == null ? null : layout.bounds();
        if (page == null) {
            patch(buffers.getBuffer(RenderType.text(PARCHMENT)), pose, frame, part.left(), part.top(),
                    part.left() + part.width(), part.top() + part.height(), 0, 0, 1, 1, 0, 0xFFFFFFFF);
            parchment(sheet, width, height, part, pose, buffers);
            return;
        }
        double localX = chart.paperWidth() / (double) (page.maxX() - page.minX());
        double localZ = chart.paperHeight() / (double) (page.maxZ() - page.minZ());
        var surface = new MarkSurface(page, part, localX, localZ);
        var cells = surface.cells();
        int baseLevel = ChartTile.fit(page, 64).level();
        var camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        var sublevel = SableCharts.containing(chart.level(), chart.position());
        var delta = SableCharts.toPlot(sublevel, SableCharts.toWorld(chart.level(), camera)).subtract(chart.position().add(frame.origin()));
        double distance = Math.abs(delta.dot(frame.normal()));
        double density = distance * ChartArtwork.CORE / Minecraft.getInstance().getWindow().getHeight();
        int sampling = density > 2 ? 2 : density > 0.9 ? 1 : 0;
        var window = ChartTile.atLevel(cells, baseLevel == 0 ? sampling : baseLevel);
        var pins = new ArrayList<ArtworkNetwork.Pin>();
        drawTiles(chart, layout, frame, surface, window, pose, buffers, false, pins);
        if (baseLevel > sampling) {
            double u = delta.dot(frame.right()) / frame.right().lengthSqr(), v = delta.dot(frame.down()) / frame.down().lengthSqr();
            double nearU = Math.clamp(u, 0, chart.paperWidth()), nearV = Math.clamp(v, 0, chart.paperHeight());
            int x = Math.clamp((int) Math.floor(page.minX() + nearU / localX), page.minX(), page.maxX() - 1);
            int z = Math.clamp((int) Math.floor(page.minZ() + nearV / localZ), page.minZ(), page.maxZ() - 1);
            if (new Vec3(u - nearU, v - nearV, delta.dot(frame.normal())).lengthSqr() < 100) {
                int section = ChartArtwork.SECTION;
                int sx = Math.floorDiv(x, section), sz = Math.floorDiv(z, section);
                var detail = new MapDocument.Bounds((sx - 2) * section, (sz - 2) * section, (sx + 3) * section, (sz + 3) * section);
                cells.intersection(detail).ifPresent(near ->
                        drawTiles(chart, layout, frame, surface, ChartTile.atLevel(near, sampling), pose, buffers, true, pins));
            }
        }
        parchment(sheet, width, height, part, pose, buffers);
        for (var pin : pins) {
            double u = (pin.x() - page.minX()) * localX;
            double v = (pin.z() - page.minZ()) * localZ;
            if (u >= part.left() && u < part.left() + part.width() && v >= part.top() && v < part.top() + part.height()) {
                renderPin(buffers, pose, frame, u, v, localX, localZ, pin.color());
            }
        }
        var scene = ClientChartArtwork.scene(layout.id(), chart.getId(), page.minX(), page.minZ(), page.maxX(), page.maxZ());
        var out = buffers.getBuffer(RenderType.debugQuads());
        for (var ship : ClientChartArtwork.ships(layout.id(), true)) {
            for (var run : ship.runs()) {
                double x = run.x(), y = run.y(), z = run.z();
                double endX = x + run.width(), endZ = z + run.depth();
                var polygon = List.of(surface.point(ship.x(x, y, z), ship.z(x, y, z)),
                        surface.point(ship.x(x, y, endZ), ship.z(x, y, endZ)),
                        surface.point(ship.x(endX, y, endZ), ship.z(endX, y, endZ)),
                        surface.point(ship.x(endX, y, z), ship.z(endX, y, z)));
                solid(out, pose, frame, clip(polygon, part), 0.002, 0xFF684331);
            }
        }
        if (scene != null) {
            for (var marker : scene.deaths()) drawMarks(out, pose, frame, surface, surface.point(marker.x(), marker.z()),
                    ChartMarkers.DEATH, 0, 0.0025);
            for (var marker : scene.players()) drawMarks(out, pose, frame, surface, surface.point(marker.x(), marker.z()),
                    ChartMarkers.SHARED_PLAYER, Math.toRadians(marker.yaw() + 180), 0.0027);
        }
        var player = Minecraft.getInstance().player;
        if (player != null && layout.dimension().equals(PirateMaps.dimension(player.level()))) {
            var pos = SableCharts.toWorld(player.level(), player.position());
            var point = surface.point(pos.x(), pos.z());
            var center = new Point(Math.clamp(point.x(), 0.015, chart.paperWidth() - 0.015),
                    Math.clamp(point.z(), 0.015, chart.paperHeight() - 0.015));
            drawMarks(out, pose, frame, surface, center, ChartMarkers.PLAYER, Math.toRadians(player.getYRot() + 180), 0.0028);
        }
        super.render(chart, rotation, partialTick, stack, buffers, light);
    }

    // Inset the actual ink so holes in the rim reveal the world. Split the rim at
    // the same logical boundaries as the ink, never along individual tile edges.
    private static double edgePixel(int w, int h) { return Math.min(w / 260.0, h / 202.0); }

    private static Frame inset(Frame sheet, int w, int h) {
        double pad = 18 * edgePixel(w, h);
        return new Frame(sheet.right().scale(1 - 2 * pad / w), sheet.down().scale(1 - 2 * pad / h),
                sheet.normal(), sheet.point(pad, pad, 0));
    }

    private static void parchment(Frame sheet, int w, int h, ChartMountPart part, PoseStack.Pose pose, MultiBufferSource buffers) {
        double pixel = edgePixel(w, h);
        double pad = 18 * pixel;
        double sx = 1 - 2 * pad / w, sy = 1 - 2 * pad / h;
        double left = part.left() == 0 ? 0 : pad + part.left() * sx;
        double top = part.top() == 0 ? 0 : pad + part.top() * sy;
        int endX = part.left() + part.width(), endY = part.top() + part.height();
        double right = endX == w ? w : pad + endX * sx;
        double bottom = endY == h ? h : pad + endY * sy;
        double[] x = {0, 24 * pixel, w - 24 * pixel, w}, y = {0, 24 * pixel, h - 24 * pixel, h};
        int[] u = {0, 24, 356, 380}, v = {0, 24, 178, 202};
        var out = buffers.getBuffer(RenderType.text(EDGE));
        for (int j = 0; j < 3; j++) for (int i = 0; i < 3; i++) {
            if (i == 1 && j == 1) continue;
            double a = Math.max(left, x[i]), b = Math.max(top, y[j]);
            double c = Math.min(right, x[i+1]), d = Math.min(bottom, y[j+1]);
            if (c <= a || d <= b) continue;
            double du = (u[i+1] - u[i]) / (x[i+1] - x[i]), dv = (v[j+1] - v[j]) / (y[j+1] - y[j]);
            patch(out, pose, sheet, a, b, c, d,
                    (float) ((u[i] + (a-x[i])*du)/380), (float) ((v[j] + (b-y[j])*dv)/202),
                    (float) ((u[i] + (c-x[i])*du)/380), (float) ((v[j] + (d-y[j])*dv)/202), 0.0009, 0xFFFFFFFF);
        }
    }

    private static void grip(RenderHandEvent event, double halfWidth, double halfHeight) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player.isInvisible() || !(mc.getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)) return;
        var stack = event.getPoseStack();
        for (int sign : new int[]{-1, 1}) {
            stack.pushPose();
            // The vanilla grip assumes square paper. Follow the lower corners of rectangular sheets.
            stack.translate(sign * (Math.max(0.125, halfWidth) - 0.37), 0.31 - 0.65 * halfHeight, 0);
            stack.mulPose(Axis.YP.rotationDegrees(182));
            stack.mulPose(Axis.XP.rotationDegrees(45));
            stack.mulPose(Axis.ZP.rotationDegrees(-41 * sign));
            stack.translate(sign * 0.3f, -1.1f, 0.45f);
            if (sign > 0) renderer.renderRightHand(stack, event.getMultiBufferSource(), event.getPackedLight(), player);
            else renderer.renderLeftHand(stack, event.getMultiBufferSource(), event.getPackedLight(), player);
            stack.popPose();
        }
    }

    static boolean drawHeld(RenderHandEvent event, ArtworkNetwork.Held held) {
        var player = Minecraft.getInstance().player;
        if (player == null) return false;
        var page = held.paper();
        int w = page.maxX() - page.minX(), h = page.maxZ() - page.minZ();
        int level = ChartTile.fit(page, 9).level();
        while (level < ChartTile.MAX_LEVEL && Math.max(w, h) * 16L > (384L << level)) level++;
        var window = ChartTile.atLevel(page, level);
        var tiles = new java.util.LinkedHashMap<ChartTile, ClientChartArtwork.Texture>();
        for (int z = window.top(); z <= window.bottom(); z++) for (int x = window.left(); x <= window.right(); x++) {
            var tile = new ChartTile(x, z, level);
            tiles.put(tile, ClientChartArtwork.get(held.id(), 0, tile, held.revision(), held.notes()));
        }
        boolean main = event.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND;
        int side = main == (player.getMainArm() == net.minecraft.world.entity.HumanoidArm.RIGHT) ? 1 : -1;
        boolean both = main && player.getOffhandItem().isEmpty();
        double scale = (both ? 0.84 : 0.48) / Math.max(w, h);
        var stack = event.getPoseStack();
        stack.pushPose();
        float swing = (float) Math.sin(Math.sqrt(event.getSwingProgress()) * Math.PI);
        double lift = Math.sin(event.getSwingProgress() * Math.PI);
        if (both) {
            double pitch = Math.clamp(1.1 - event.getInterpolatedPitch() / 45.0, 0, 1);
            float tilt = (float) (0.5 - 0.5 * Math.cos(pitch * Math.PI));
            stack.translate(0, 0.04 + lift * 0.1 - event.getEquipProgress() * 1.2 - tilt * 0.5, -0.72 - swing * 0.4);
            stack.mulPose(Axis.XP.rotationDegrees(-85 * tilt));
            grip(event, w * scale / 2, h * scale / 2);
            stack.mulPose(Axis.XP.rotationDegrees(20 * swing));
        } else {
            stack.translate(side * 0.43, -0.27 - event.getEquipProgress() * 0.8 + lift * 0.08, -0.83 - swing * 0.25);
            stack.mulPose(Axis.YP.rotationDegrees(-side * 14));
            stack.mulPose(Axis.XP.rotationDegrees(-15 - swing * 25));
        }
        var sheet = new Frame(new Vec3(scale, 0, 0), new Vec3(0, -scale, 0), new Vec3(0, 0, 1),
                new Vec3(-w * scale / 2, h * scale / 2, 0));
        var frame = inset(sheet, w, h);
        for (var entry : tiles.entrySet()) {
            var tile = entry.getKey();
            var b = tile.bounds().intersection(page).orElseThrow();
            var out = event.getMultiBufferSource().getBuffer(RenderType.text(entry.getValue() == null ? PARCHMENT : entry.getValue().location()));
            patch(out, event.getPoseStack().last(), frame, b.minX() - page.minX(), b.minZ() - page.minZ(),
                    b.maxX() - page.minX(), b.maxZ() - page.minZ(), texel(b.minX() - tile.minX(), tile.cells()),
                    texel(b.minZ() - tile.minZ(), tile.cells()), texel(b.maxX() - tile.minX(), tile.cells()),
                    texel(b.maxZ() - tile.minZ(), tile.cells()), 0, 0xFFFFFFFF);
        }
        parchment(sheet, w, h, new ChartMountPart(0, 0, w, h), stack.last(), event.getMultiBufferSource());
        // Scale the icons independently of the sheet aspect ratio, keeping the tip on the ink.
        var face = new Frame(frame.right().normalize(), frame.down().normalize(), frame.normal(), Vec3.ZERO);
        double size = Math.clamp(scale * ChartPinGraphics.VIEW_SCALE, both ? 0.061 : 0.046, both ? 0.082 : 0.059);
        for (var texture : tiles.values()) if (texture != null) for (var pin : texture.pins()) {
            var anchor = frame.point(pin.x() - page.minX(), pin.z() - page.minZ(), 0.001);
            pinFace(event.getMultiBufferSource(), event.getPoseStack().last(), face, anchor, size, size,
                    ChartPinGraphics.BASE, 0xFFFFFFFF);
            pinFace(event.getMultiBufferSource(), event.getPoseStack().last(), face, anchor.add(0, 0, 0.001), size, size,
                    ChartPinGraphics.HEAD, ChartArtwork.pigment(pin.color()));
        }
        if (held.dimension().equals(PirateMaps.dimension(player.level()))) {
            var world = SableCharts.toWorld(player.level(), player.getPosition(event.getPartialTick()));
            double unit = both ? 0.0046 : 0.0036;
            double padX = Math.min(w * 0.5, 5.2 * unit / frame.right().length());
            double padZ = Math.min(h * 0.5, 5.2 * unit / frame.down().length());
            double x = Math.clamp(world.x / MapDocument.CELL_SIZE - page.minX(), padX, w - padX);
            double z = Math.clamp(world.z / MapDocument.CELL_SIZE - page.minZ(), padZ, h - padZ);
            var anchor = frame.point(x, z, 0.003);
            stack.pushPose();
            stack.translate(anchor.x, anchor.y, anchor.z);
            stack.mulPose(Axis.ZP.rotationDegrees(-player.getViewYRot(event.getPartialTick()) - 180));
            var out = event.getMultiBufferSource().getBuffer(RenderType.debugQuads());
            for (var mark : ChartMarkers.PLAYER) {
                double l = mark.left() * unit, r = mark.right() * unit;
                double t = mark.top() * unit, b = mark.bottom() * unit;
                solid(out, stack.last(), face, List.of(new Point(l,t), new Point(l,b),
                        new Point(r,b), new Point(r,t)), 0, mark.color());
            }
            stack.popPose();
        }
        stack.popPose();
        return true;
    }

    private static void drawTiles(MountedChart chart, MountedChart.Artwork layout, Frame frame, MarkSurface surface,
                                  ChartTile.Window window, PoseStack.Pose pose, MultiBufferSource buffers,
                                  boolean detail, List<ArtworkNetwork.Pin> pins) {
        var page = surface.paper();
        var part = surface.part();
        for (int z = window.top(); z <= window.bottom(); z++) {
            for (int x = window.left(); x <= window.right(); x++) {
                var tile = new ChartTile(x, z, window.level());
                var bounds = tile.bounds();
                double a = Math.max(bounds.minX(), page.minX() + part.left() / surface.dx());
                double b = Math.max(bounds.minZ(), page.minZ() + part.top() / surface.dz());
                double c = Math.min(bounds.maxX(), page.minX() + (part.left() + part.width()) / surface.dx());
                double d = Math.min(bounds.maxZ(), page.minZ() + (part.top() + part.height()) / surface.dz());
                var texture = ClientChartArtwork.get(layout.id(), chart.getId(), tile, layout.revision(), layout.notes());
                if (detail && texture == null) continue;
                var source = texture == null ? PARCHMENT : texture.location();
                patch(buffers.getBuffer(RenderType.text(source)), pose, frame, (a - page.minX()) * surface.dx(),
                        (b - page.minZ()) * surface.dz(), (c - page.minX()) * surface.dx(), (d - page.minZ()) * surface.dz(),
                        texel(a - bounds.minX(), tile.cells()), texel(b - bounds.minZ(), tile.cells()),
                        texel(c - bounds.minX(), tile.cells()), texel(d - bounds.minZ(), tile.cells()), detail ? 0.0005 : 0, 0xFFFFFFFF);
                if (!detail && texture != null) pins.addAll(texture.pins());
            }
        }
    }

    private static void drawMarks(VertexConsumer out, PoseStack.Pose pose, Frame frame, MarkSurface surface, Point center,
                                  List<ChartMarkers.Mark> marks, double angle, double offset) {
        double cos = Math.cos(angle), sin = Math.sin(angle);
        for (var mark : marks) {
            var vertices = List.of(surface.rotate(center, mark.left(), mark.top(), sin, cos),
                    surface.rotate(center, mark.left(), mark.bottom(), sin, cos),
                    surface.rotate(center, mark.right(), mark.bottom(), sin, cos),
                    surface.rotate(center, mark.right(), mark.top(), sin, cos));
            solid(out, pose, frame, clip(vertices, surface.part()), offset, mark.color());
        }
    }

    private static List<Point> clip(List<Point> input, ChartMountPart part) {
        for (int edge = 0; edge < 4 && !input.isEmpty(); edge++) {
            var output = new ArrayList<Point>();
            Point a = input.getLast();
            double previous = distance(a, edge, part);
            for (Point b : input) {
                double current = distance(b, edge, part);
                if ((previous >= 0) != (current >= 0)) {
                    double t = previous / (previous - current);
                    output.add(new Point(a.x() + t * (b.x() - a.x()), a.z() + t * (b.z() - a.z())));
                }
                if (current >= 0) output.add(b);
                a = b;
                previous = current;
            }
            input = output;
        }
        return input;
    }

    private static double distance(Point p, int edge, ChartMountPart part) {
        return switch (edge) {
            case 0 -> p.x() - part.left();
            case 1 -> part.left() + part.width() - p.x();
            case 2 -> p.z() - part.top();
            default -> part.top() + part.height() - p.z();
        };
    }

    private static void solid(VertexConsumer out, PoseStack.Pose pose, Frame frame, List<Point> polygon, double offset, int color) {
        for (int i = 1; i < polygon.size() - 1; i++) {
            Point last = polygon.get(i + 1);
            for (Point p : List.of(polygon.getFirst(), polygon.get(i), last, last)) {
                Vec3 at = frame.point(p.x(), p.z(), offset);
                out.addVertex(pose, (float) at.x(), (float) at.y(), (float) at.z()).setColor(color);
            }
        }
    }

    private record Point(double x, double z) {}

    private record MarkSurface(MapDocument.Bounds paper, ChartMountPart part, double dx, double dz) {
        MapDocument.Bounds cells() {
            return new MapDocument.Bounds(paper.minX() + (int) Math.floor(part.left() / dx),
                    paper.minZ() + (int) Math.floor(part.top() / dz),
                    Math.min(paper.maxX(), paper.minX() + (int) Math.ceil((part.left() + part.width()) / dx)),
                    Math.min(paper.maxZ(), paper.minZ() + (int) Math.ceil((part.top() + part.height()) / dz)));
        }

        Point point(double worldX, double worldZ) {
            return new Point((worldX / MapDocument.CELL_SIZE - paper.minX()) * dx,
                    (worldZ / MapDocument.CELL_SIZE - paper.minZ()) * dz);
        }

        Point rotate(Point center, double x, double z, double sin, double cos) {
            return new Point(center.x() + (cos * x - sin * z) * dx / ChartArtwork.PIXELS_PER_CELL,
                    center.z() + (sin * x + cos * z) * dz / ChartArtwork.PIXELS_PER_CELL);
        }
    }

    private static float texel(double cell, int span) {
        return (float) ((ChartArtwork.GUTTER + cell * ChartArtwork.CORE / span) / ChartArtwork.SIZE);
    }

    private static void renderPin(MultiBufferSource buffers, PoseStack.Pose pose, Frame art, double u, double v,
                                  double dx, double dz, int color) {
        var out = buffers.getBuffer(RenderType.debugQuads());
        double size = Math.clamp(Math.sqrt(dx * dz) * 4.5, 0.16, 0.35);
        // A small contact shadow on the parchment keeps the tip grounded.
        double r = size * .09;
        solid(out, pose, art, List.of(new Point(u-r, v), new Point(u, v+r),
                new Point(u+2*r, v+r), new Point(u+r, v-r)), .003, 0x80592C19);
        var tip = art.point(u, v, 0.004);
        var axis = art.normal().scale(0.80).subtract(art.right().scale(0.36)).subtract(art.down().scale(0.48));
        var across = axis.cross(art.down()).normalize();
        var up = axis.cross(across);
        int enamel = ChartArtwork.pigment(color);
        // Each pair of rings forms a closed band around the leaning shaft.
        double[] height = {0, .14, .57, .59, .65, .68, .77, .91, 1.01, 1.07, 1.07};
        double[] radius = {0, .044, .044, .13, .13, .19, .245, .245, .18, .10, 0};
        int[] paint = {0xFF928881, 0xFFD6D5C9, 0xFF724022, 0xFFF0BB58, 0xFF764521,
                enamel, enamel, enamel, enamel, enamel};
        var light = art.normal().scale(.55).subtract(art.right().scale(.45)).subtract(art.down().scale(.70));
        Vec3[] previous = new Vec3[8];
        for (int k = 0; k < height.length; k++) {
            var ring = new Vec3[8];
            for (int n = 0; n < 8; n++) {
                double angle = n * Math.PI / 4;
                ring[n] = tip.add(axis.scale(size * height[k]))
                        .add(across.scale(size * radius[k] * Math.cos(angle)))
                        .add(up.scale(size * radius[k] * Math.sin(angle)));
            }
            if (k > 0) for (int n = 0; n < 8; n++) {
                int next = (n + 1) % 8;
                Vec3 normal = ring[n].subtract(previous[n]).cross(ring[n].subtract(ring[next]));
                if (radius[k] == 0) normal = previous[next].subtract(previous[n]).cross(ring[n].subtract(previous[n]));
                double lit = normal.normalize().dot(light);
                int rgb = shade(paint[k - 1], Math.clamp(.70 + .50 * lit, .35, 1.1),
                        lit > .89 ? 142 : lit > .60 ? 44 : 0);
                for (var point : new Vec3[]{previous[n], previous[next], ring[next], ring[n]})
                    out.addVertex(pose, (float) point.x, (float) point.y, (float) point.z).setColor(rgb);
            }
            previous = ring;
        }
    }

    private static int shade(int color, double brightness, int shine) {
        int out = 0xFF000000;
        for (int shift = 0; shift <= 16; shift += 8) {
            int channel = (color >>> shift) & 255;
            out |= Math.min(255, (int) (channel * brightness) + shine) << shift;
        }
        return out;
    }

    private static void pinFace(MultiBufferSource buffers, PoseStack.Pose pose, Frame pin, Vec3 anchor, double dx, double dz,
                                ResourceLocation texture, int color) {
        float from = -ChartPinGraphics.TIP;
        float to = 1 - ChartPinGraphics.TIP;
        var out = buffers.getBuffer(RenderType.text(texture));
        vertex(out, pose, anchor.add(pin.point(from * dx, from * dz, 0)), 0, 0, color);
        vertex(out, pose, anchor.add(pin.point(from * dx, to * dz, 0)), 0, 1, color);
        vertex(out, pose, anchor.add(pin.point(to * dx, to * dz, 0)), 1, 1, color);
        vertex(out, pose, anchor.add(pin.point(to * dx, from * dz, 0)), 1, 0, color);
    }

    private static void patch(VertexConsumer out, PoseStack.Pose pose, Frame frame,
                              double left, double top, double right, double bottom,
                              float u0, float v0, float u1, float v1, double offset, int color) {
        vertex(out, pose, frame.point(left, top, offset), u0, v0, color);
        vertex(out, pose, frame.point(left, bottom, offset), u0, v1, color);
        vertex(out, pose, frame.point(right, bottom, offset), u1, v1, color);
        vertex(out, pose, frame.point(right, top, offset), u1, v0, color);
    }

    private static void vertex(VertexConsumer out, PoseStack.Pose pose, Vec3 point, float u, float v, int color) {
        out.addVertex(pose, (float) point.x(), (float) point.y(), (float) point.z()).setColor(color)
                .setUv(u, v).setLight(LightTexture.FULL_BRIGHT);
    }

    private record Frame(Vec3 right, Vec3 down, Vec3 normal, Vec3 origin) {
        Vec3 point(double u, double v, double offset) { return origin.add(right.scale(u)).add(down.scale(v)).add(normal.scale(offset)); }
    }
}
