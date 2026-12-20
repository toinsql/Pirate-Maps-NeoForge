package br.com.toin.piratemaps;

import com.mojang.logging.LogUtils;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Position;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

/** The optional Sable 2.0 API. All plot positions crossing this boundary stay in plot coordinates. */
public final class SableCharts {
    static final int MAX_HULL_RUNS = 768;
    private static final int RECACHE_INTERVAL = 40;
    private static final Map<ServerLevel, Map<UUID, Footprint>> CACHE = new WeakHashMap<>();
    private static final org.slf4j.Logger LOGGER = LogUtils.getLogger();
    private static Api api;
    private static boolean initialized;

    private SableCharts() {}

    private static Api api() {
        if (initialized) return api;
        initialized = true;
        if (!ModList.get().isLoaded("sable")) return null;
        try {
            api = new Api();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            LOGGER.warn("Pirate Maps could not link to the installed Sable API", failure);
        }
        return api;
    }

    private static void reportFailure(Api failedApi, Throwable failure) {
        if (!failedApi.warned) {
            failedApi.warned = true;
            LOGGER.warn("Pirate Maps could not read a Sable sublevel", failure);
        }
    }

    /** Called at the start of Sable's block assembly or disassembly, on its server thread. */
    public static void moveMountedCharts(ServerLevel level, Object transform, Iterable<BlockPos> blocks) {
        var handle = api();
        if (handle == null) return;
        try {
            if (handle.destination.invoke(transform) != level) return;
            var rotation = (Rotation) handle.assemblyRotation.invoke(transform);
            ChartMounts.moveWithStructure(level, blocks, rotation, anchor -> {
                try {
                    return (BlockPos) handle.moveBlock.invoke(transform, anchor);
                } catch (ReflectiveOperationException failure) {
                    throw new IllegalStateException("Failed to transform the chart support", failure);
                }
            });
        } catch (ReflectiveOperationException | IllegalStateException | LinkageError failure) {
            reportFailure(handle, failure);
        }
    }

    static Object containing(Level level, Position position) {
        Api handle = api();
        if (handle == null) return null;
        try {
            return handle.containing.invoke(handle.helper, level, position);
        } catch (ReflectiveOperationException | LinkageError failure) {
            reportFailure(handle, failure);
            return null;
        }
    }

    static Object containing(Level level, BlockPos position) { return containing(level, Vec3.atCenterOf(position)); }

    static Vec3 toWorld(Level level, Vec3 position) {
        Api handle = api();
        if (handle == null) return position;
        try {
            return (Vec3) handle.project.invoke(handle.helper, level, position);
        } catch (ReflectiveOperationException | LinkageError failure) {
            reportFailure(handle, failure);
            return position;
        }
    }

    static Vec3 toPlot(Object sublevel, Vec3 position) {
        Api handle = api();
        if (handle == null || sublevel == null) return position;
        try {
            return (Vec3) handle.inverse.invoke(handle.logicalPose.invoke(sublevel), position);
        } catch (ReflectiveOperationException | LinkageError failure) {
            reportFailure(handle, failure);
            return position;
        }
    }

    static List<Silhouette> visible(ServerPlayer viewer, MapDocument.Bounds view) {
        ServerLevel level = viewer.serverLevel();
        Api handle = api();
        if (handle == null) return List.of();
        var output = new ArrayList<Silhouette>();
        try {
            var container = handle.getContainer.invoke(level);
            if (container == null) return List.of();
            var active = (Collection<?>) handle.getAllSubLevels.invoke(container);
            var footprints = CACHE.computeIfAbsent(level, ignored -> new HashMap<>());
            if (level.getGameTime() % 20 == 0) footprints.values().removeIf(footprint -> footprint.tick + 200 < level.getGameTime());
            for (Object sublevel : active) {
                if (Boolean.TRUE.equals(handle.isRemoved.invoke(sublevel))) continue;
                Object box = handle.worldBounds.invoke(sublevel);
                if (!intersects(handle, box, view)) continue;
                UUID id = (UUID) handle.uniqueId.invoke(sublevel);
                Footprint footprint = footprints.get(id);
                if (footprint == null || footprint.tick + RECACHE_INTERVAL <= level.getGameTime()) {
                    footprint = snapshot(handle, sublevel, level);
                    footprints.put(id, footprint);
                }
                if (footprint.runs.isEmpty()) continue;
                Object pose = handle.logicalPose.invoke(sublevel);
                Vec3 base = footprint.origin;
                var origin = transform(handle, pose, base);
                var x = transform(handle, pose, base.add(1, 0, 0)).subtract(origin);
                var y = transform(handle, pose, base.add(0, 1, 0)).subtract(origin);
                var z = transform(handle, pose, base.add(0, 0, 1)).subtract(origin);
                if (!inSight(viewer, sublevel, footprint.runs, origin, x, y, z)) continue;
                String name = (String) handle.name.invoke(sublevel);
                if (name == null) name = "";
                if (name.length() > 64) name = name.substring(0, 64);
                output.add(new Silhouette(name, origin.x, origin.z, (float) x.x, (float) x.z,
                        (float) y.x, (float) y.z, (float) z.x, (float) z.z, footprint.runs));
            }
        } catch (ReflectiveOperationException | LinkageError failure) {
            reportFailure(handle, failure);
        }
        return output;
    }

    // A map's zoom is independent of sight. Probe the actual deck, never empty space in its bounding box.
    private static boolean inSight(ServerPlayer viewer, Object hull, List<Run> runs, Vec3 origin, Vec3 x, Vec3 y, Vec3 z) {
        var level = viewer.serverLevel();
        var eye = toWorld(level, viewer.getEyePosition());
        var look = viewer.getLookAngle();
        int probes = Math.min(12, runs.size());
        for (int index = 0; index < probes; index++) {
            Run run = runs.get(probes == 1 ? 0 : index * (runs.size() - 1) / (probes - 1));
            Vec3 row = origin.add(y.scale(run.y - 0.5)).add(z.scale(run.z + run.depth * 0.5));
            int points = Math.min(3, run.width);
            for (int i = 0; i < points; i++) {
                int column = points == 1 ? 0 : i * (run.width - 1) / (points - 1);
                Vec3 target = row.add(x.scale(run.x + column + 0.5));
                Vec3 delta = target.subtract(eye);
                double distance = delta.lengthSqr();
                if (distance > 96 * 96 || look.dot(delta) < Math.sqrt(distance) * Math.cos(Math.toRadians(45))) continue;
                var hit = level.clip(new ClipContext(eye, target, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, viewer));
                if (hit.getType() == HitResult.Type.BLOCK && containing(level, hit.getBlockPos()) == hull) return true;
            }
        }
        return false;
    }

    private static boolean intersects(Api api, Object bounds, MapDocument.Bounds view) throws ReflectiveOperationException {
        return (double) api.minX.invoke(bounds) <= (double) view.maxX() * MapDocument.CELL_SIZE
                && (double) api.maxX.invoke(bounds) >= (double) view.minX() * MapDocument.CELL_SIZE
                && (double) api.minZ.invoke(bounds) <= (double) view.maxZ() * MapDocument.CELL_SIZE
                && (double) api.maxZ.invoke(bounds) >= (double) view.minZ() * MapDocument.CELL_SIZE;
    }

    private static Vec3 transform(Api api, Object pose, Vec3 point) throws ReflectiveOperationException {
        return (Vec3) api.transform.invoke(pose, point);
    }

    private static Footprint snapshot(Api api, Object sublevel, ServerLevel level) throws ReflectiveOperationException {
        Object plot = api.getPlot.invoke(sublevel);
        var chunks = (Collection<?>) api.loadedChunks.invoke(plot);
        BlockPos center = (BlockPos) api.plotCenter.invoke(plot);
        Vec3 origin = new Vec3(center.getX(), level.getMinBuildHeight(), center.getZ());
        var rows = new TreeMap<Integer, TreeMap<Integer, Integer>>();
        int stride = chunks.size() > 32 ? 4 : chunks.size() > 8 ? 2 : 1;
        for (Object holder : chunks) {
            LevelChunk chunk = (LevelChunk) api.holderChunk.invoke(holder);
            if (chunk == null) continue;
            int offsetX = chunk.getPos().getMinBlockX() - center.getX();
            int offsetZ = chunk.getPos().getMinBlockZ() - center.getZ();
            LevelChunkSection[] sections = chunk.getSections();
            int top = sections.length - 1;
            while (top >= 0 && sections[top].hasOnlyAir()) top--;
            for (int row = 0; row < 16; row++) {
                for (int column = 0; column < 16; column++) {
                    int higher = highest(sections, top, column, row);
                    if (higher >= 0) addHeight(rows, Math.floorDiv(offsetX + column, stride),
                            Math.floorDiv(offsetZ + row, stride), higher);
                }
            }
        }
        return new Footprint(level.getGameTime(), origin, hullRuns(rows, stride));
    }

    private static void addHeight(TreeMap<Integer, TreeMap<Integer, Integer>> rows, int x, int z, int y) {
        rows.computeIfAbsent(z, ignored -> new TreeMap<>()).merge(x, y, Math::max);
    }

    static List<Run> hullRuns(TreeMap<Integer, TreeMap<Integer, Integer>> rows, int stride) {
        for (;;) {
            var runs = new ArrayList<Run>();
            for (var row : rows.entrySet()) {
                int start = 0, last = 0, height = -1;
                for (var column : row.getValue().entrySet()) {
                    int x = column.getKey(), y = column.getValue();
                    if (height != y || x != last + 1) {
                        if (height >= 0) runs.add(hullRun(row.getKey(), start, last, height, stride));
                        start = x;
                        height = y;
                    }
                    last = x;
                }
                if (height >= 0) runs.add(hullRun(row.getKey(), start, last, height, stride));
            }
            if (runs.size() <= MAX_HULL_RUNS) return List.copyOf(runs);
            // Merge samples across the whole hull until they fit, retaining disjoint sections at either end.
            var coarser = new TreeMap<Integer, TreeMap<Integer, Integer>>();
            rows.forEach((z, row) -> row.forEach((x, y) -> addHeight(coarser, Math.floorDiv(x, 2), Math.floorDiv(z, 2), y)));
            rows = coarser;
            stride *= 2;
        }
    }

    private static Run hullRun(int row, int first, int last, int height, int stride) {
        return new Run(first * stride, height, row * stride, (last - first + 1) * stride, stride);
    }

    private static int highest(LevelChunkSection[] sections, int top, int x, int z) {
        for (int section = top; section >= 0; section--) {
            if (sections[section].hasOnlyAir()) continue;
            for (int y = 15; y >= 0; y--) if (!sections[section].getBlockState(x, y, z).isAir()) return section * 16 + y + 1;
        }
        return -1;
    }

    record Run(int x, int y, int z, int width, int depth) {}
    record Silhouette(String name, double worldX, double worldZ, float xx, float xz, float yx, float yz, float zx, float zz,
                      List<Run> runs) {
        double x(double x, double y, double z) { return worldX + xx * x + yx * y + zx * z; }
        double z(double x, double y, double z) { return worldZ + xz * x + yz * y + zz * z; }
    }
    private record Footprint(long tick, Vec3 origin, List<Run> runs) {}

    private static final class Api {
        final Object helper;
        final Call containing, project, getContainer, getAllSubLevels;
        final Method logicalPose, transform, inverse;
        final Method worldBounds, minX, minZ, maxX, maxZ, uniqueId, isRemoved, name, getPlot, loadedChunks, plotCenter, holderChunk;
        final Method destination, assemblyRotation, moveBlock;
        boolean warned;

        Api() throws ReflectiveOperationException {
            var root = Class.forName("dev.ryanhcode.sable.Sable");
            helper = root.getField("HELPER").get(null);
            var container = Class.forName("dev.ryanhcode.sable.api.sublevel.SubLevelContainer");
            var sublevel = Class.forName("dev.ryanhcode.sable.sublevel.SubLevel");
            var lookup = MethodHandles.publicLookup();
            // Reflection over all overloads would resolve ClientLevel on a dedicated server.
            containing = new Call(lookup.findVirtual(helper.getClass(), "getContaining", MethodType.methodType(sublevel, Level.class, Position.class)));
            project = new Call(lookup.findVirtual(helper.getClass(), "projectOutOfSubLevel", MethodType.methodType(Vec3.class, Level.class, Vec3.class)));
            getContainer = new Call(lookup.findStatic(container, "getContainer", MethodType.methodType(container, Level.class)));
            getAllSubLevels = new Call(lookup.findVirtual(container, "getAllSubLevels", MethodType.methodType(List.class)));
            logicalPose = sublevel.getMethod("logicalPose");
            var pose = Class.forName("dev.ryanhcode.sable.companion.math.Pose3dc");
            transform = pose.getMethod("transformPosition", Vec3.class);
            inverse = Class.forName("dev.ryanhcode.sable.companion.math.Pose3d").getMethod("transformPositionInverse", Vec3.class);
            worldBounds = sublevel.getMethod("boundingBox");
            var box = worldBounds.getReturnType();
            minX = box.getMethod("minX");
            minZ = box.getMethod("minZ");
            maxX = box.getMethod("maxX");
            maxZ = box.getMethod("maxZ");
            uniqueId = sublevel.getMethod("getUniqueId");
            isRemoved = sublevel.getMethod("isRemoved");
            name = sublevel.getMethod("getName");
            getPlot = sublevel.getMethod("getPlot");
            loadedChunks = getPlot.getReturnType().getMethod("getLoadedChunks");
            plotCenter = getPlot.getReturnType().getMethod("getCenterBlock");
            holderChunk = Class.forName("dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder").getMethod("getChunk");
            var assembly = Class.forName("dev.ryanhcode.sable.api.SubLevelAssemblyHelper$AssemblyTransform");
            destination = assembly.getMethod("getLevel");
            assemblyRotation = assembly.getMethod("getRotation");
            moveBlock = assembly.getMethod("apply", BlockPos.class);
        }
    }

    private record Call(MethodHandle handle) {
        Object invoke(Object... args) throws ReflectiveOperationException {
            try {
                return handle.invokeWithArguments(args);
            } catch (Error error) {
                throw error;
            } catch (Throwable failure) {
                throw new ReflectiveOperationException("Sable API call failed", failure);
            }
        }
    }
}
