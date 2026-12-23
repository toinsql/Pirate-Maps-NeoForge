package br.com.toin.piratemaps;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;

/** Sparse world-aligned cartography. Paper geometry is independent of the view zoom. */
final class MapDocument {
    static final int WORLD_BLOCKS_PER_PAPER_BLOCK = 256;
    static final int CELL_SIZE = 16;
    static final int CELLS_PER_PAPER_BLOCK = WORLD_BLOCKS_PER_PAPER_BLOCK / CELL_SIZE;
    static final int LAYER_HEIGHT = 16;
    static final int SURFACE = Integer.MIN_VALUE;
    static final int CELLS_PER_INK = 12;

    final UUID id;
    UUID placement;
    net.minecraft.nbt.CompoundTag mountedItem;
    final MapOwnership ownership;
    final String dimension;
    Bounds paper;
    final Map<Cell, Terrain> terrain = new HashMap<>();
    final Map<Cell, Terrain> pending = new LinkedHashMap<>();
    final Map<Cell, Terrain> removedTerrain = new HashMap<>();
    final Map<String, Landmark> landmarks = new LinkedHashMap<>();
    final java.util.Set<UUID> positionShares = new java.util.HashSet<>();
    final ChartNotes notes = new ChartNotes();
    boolean readOnly;
    final java.util.List<VanillaCharts.Print> prints = new java.util.ArrayList<>();

    boolean writable(UUID player) { return !readOnly && ownership.canEdit(player); }
    private PaperShape sheet;
    int inkCredits;
    long revision;

    MapDocument(UUID id, UUID owner, String dimension, Bounds paper) {
        this.id = id;
        this.ownership = new MapOwnership(owner);
        this.dimension = dimension;
        this.paper = paper;
        this.sheet = PaperShape.rectangle(paper);
    }

    static MapDocument create(UUID owner, String dimension, int worldX, int worldZ) {
        int x = Math.floorDiv(worldX, WORLD_BLOCKS_PER_PAPER_BLOCK) * CELLS_PER_PAPER_BLOCK;
        int z = Math.floorDiv(worldZ, WORLD_BLOCKS_PER_PAPER_BLOCK) * CELLS_PER_PAPER_BLOCK;
        return new MapDocument(UUID.randomUUID(), owner, dimension,
                new Bounds(x, z, x + CELLS_PER_PAPER_BLOCK, z + CELLS_PER_PAPER_BLOCK));
    }

    boolean observe(Cell cell, Terrain sample) {
        if (!covers(cell) || terrain.containsKey(cell)) return false;
        return pending.putIfAbsent(cell, sample) == null;
    }

    boolean covers(Cell cell) { return sheet.contains(cell.x() + 0.5, cell.z() + 0.5); }

    PaperShape sheet() { return sheet; }

    void setContour(PaperShape sheet) { this.sheet = sheet; }

    void expandTo(Bounds expanded) {
        var addedPaper = PaperShape.rectangle(expanded).subtract(PaperShape.rectangle(paper));
        sheet = sheet.union(addedPaper);
        paper = expanded;
        revision++;
    }

    boolean hasPendingTerrain() {
        return !pending.isEmpty();
    }

    boolean addLandmark(String icon, String type, BlockPos position, int layer) {
        return addLandmark(icon, type, Long.toString(position.asLong()), position, layer);
    }

    boolean addLandmark(String icon, String type, String anchor, BlockPos position, int layer) {
        String key = icon + "/" + type + "/" + anchor;
        var marker = new Landmark(icon, type, position.getX(), position.getZ(), layer);
        if (landmarks.putIfAbsent(key, marker) != null) return false;
        revision++;
        return true;
    }

    /** Purchase ink only when a new cell is committed. Already charted ground is free to revisit. */
    boolean chartNext() {
        if (inkCredits <= 0 || pending.isEmpty()) return false;
        var entries = pending.entrySet().iterator();
        Map.Entry<Cell, Terrain> next = entries.next();
        terrain.put(next.getKey(), next.getValue());
        entries.remove();
        inkCredits--;
        revision++;
        return true;
    }

    MapDocument copyTerrain(UUID newOwner, Bounds selection) {
        Bounds area = paper.intersection(selection).orElseThrow();
        MapDocument copy = new MapDocument(UUID.randomUUID(), newOwner, dimension, area);
        for (var print : prints) copy.prints.add(print.crop(copy.sheet));
        terrain.forEach((cell, value) -> {
            if (area.contains(cell.x(), cell.z())) copy.terrain.put(cell, value);
        });
        return copy;
    }

    Optional<MapDocument> cut(UUID newOwner, PaperShape selection) {
        PaperShape extracted = sheet.intersect(selection);
        PaperShape remainder = sheet.subtract(extracted);
        if (extracted.isEmpty() || remainder.isEmpty()) return Optional.empty();
        var fragment = new MapDocument(UUID.randomUUID(), newOwner, dimension, extracted.bounds());
        fragment.sheet = extracted;
        for (var print : prints) fragment.prints.add(print.crop(extracted));
        prints.replaceAll(print -> print.crop(remainder));
        var tiles = terrain.entrySet().iterator();
        while (tiles.hasNext()) {
            var tile = tiles.next();
            Cell cell = tile.getKey();
            if (!fragment.covers(cell)) continue;
            fragment.terrain.put(cell, tile.getValue());
            removedTerrain.put(cell, tile.getValue());
            tiles.remove();
        }
        var recordedLandmarks = landmarks.entrySet().iterator();
        while (recordedLandmarks.hasNext()) {
            var landmark = recordedLandmarks.next();
            var marker = landmark.getValue();
            if (extracted.contains((double) marker.x() / CELL_SIZE, (double) marker.z() / CELL_SIZE)) {
                fragment.landmarks.put(landmark.getKey(), marker);
                recordedLandmarks.remove();
            }
        }
        pending.keySet().removeIf(fragment::covers);
        notes.cutInto(fragment.notes, extracted, remainder);
        sheet = remainder;
        revision++;
        return Optional.of(fragment);
    }

    boolean fill(PaperShape selection) {
        var addedPaper = PaperShape.rectangle(paper).intersect(selection).subtract(sheet);
        if (addedPaper.isEmpty()) return false;
        sheet = sheet.union(addedPaper);
        var previous = removedTerrain.entrySet().iterator();
        while (previous.hasNext()) {
            var cell = previous.next();
            if (addedPaper.contains(cell.getKey().x() + 0.5, cell.getKey().z() + 0.5)) {
                terrain.put(cell.getKey(), cell.getValue());
                previous.remove();
            }
        }
        revision++;
        return true;
    }

    boolean canJoin(MapDocument fragment) {
        return !id.equals(fragment.id) && dimension.equals(fragment.dimension) && sheet.fitsAlongEdge(fragment.sheet);
    }

    void join(MapDocument fragment) {
        prints.addAll(fragment.prints);
        sheet = sheet.union(fragment.sheet);
        paper = new Bounds(Math.min(paper.minX(), fragment.paper.minX()), Math.min(paper.minZ(), fragment.paper.minZ()),
                Math.max(paper.maxX(), fragment.paper.maxX()), Math.max(paper.maxZ(), fragment.paper.maxZ()));
        fragment.terrain.forEach(terrain::putIfAbsent);
        fragment.pending.forEach((position, sample) -> {
            if (!terrain.containsKey(position)) pending.putIfAbsent(position, sample);
        });
        pending.keySet().removeIf(terrain::containsKey);
        fragment.removedTerrain.forEach(removedTerrain::putIfAbsent);
        removedTerrain.keySet().removeIf(this::covers);
        fragment.landmarks.forEach(landmarks::putIfAbsent);
        notes.join(fragment.notes);
        inkCredits = (int) Math.min(Integer.MAX_VALUE, (long) inkCredits + fragment.inkCredits);
        revision++;
    }

    record Cell(int x, int z, int layer) {
        static Cell at(int worldX, int worldZ, int layer) {
            return new Cell(Math.floorDiv(worldX, CELL_SIZE), Math.floorDiv(worldZ, CELL_SIZE), layer);
        }
    }

    record Terrain(String biome, String symbol, int elevation, String trees) {
        Terrain(String biome, String symbol, int elevation) { this(biome, symbol, elevation, ""); }
    }
    record Landmark(String icon, String type, int x, int z, int layer) {}

    record Bounds(int minX, int minZ, int maxX, int maxZ) {
        Bounds {
            if (minX >= maxX || minZ >= maxZ) throw new IllegalArgumentException("Empty map area");
        }

        boolean contains(int x, int z) {
            return minX <= x && x < maxX && minZ <= z && z < maxZ;
        }

        Optional<Bounds> intersection(Bounds other) {
            int left = Math.max(minX, other.minX);
            int top = Math.max(minZ, other.minZ);
            int right = Math.min(maxX, other.maxX);
            int bottom = Math.min(maxZ, other.maxZ);
            return left < right && top < bottom ? Optional.of(new Bounds(left, top, right, bottom)) : Optional.empty();
        }

        Bounds expand(int left, int top, int right, int bottom) {
            return new Bounds(Math.subtractExact(minX, Math.multiplyExact(left, CELLS_PER_PAPER_BLOCK)),
                    Math.subtractExact(minZ, Math.multiplyExact(top, CELLS_PER_PAPER_BLOCK)),
                    Math.addExact(maxX, Math.multiplyExact(right, CELLS_PER_PAPER_BLOCK)),
                    Math.addExact(maxZ, Math.multiplyExact(bottom, CELLS_PER_PAPER_BLOCK)));
        }

        long paperArea() {
            long width = Math.ceilDiv((long) maxX - minX, CELLS_PER_PAPER_BLOCK);
            long height = Math.ceilDiv((long) maxZ - minZ, CELLS_PER_PAPER_BLOCK);
            return Math.multiplyExact(width, height);
        }
    }
}
