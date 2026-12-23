package br.com.toin.piratemaps;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

final class MapLibrary extends SavedData {
    private static final Factory<MapLibrary> FACTORY = new Factory<>(MapLibrary::new, MapLibrary::load, null);
    private final Map<UUID, MapDocument> maps = new HashMap<>();

    static MapLibrary in(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY, PirateMaps.ID);
    }

    MapDocument get(UUID id) {
        return maps.get(id);
    }

    java.util.stream.Stream<MapDocument> sharingPosition(UUID player) {
        return maps.values().stream().filter(map -> map.positionShares.contains(player));
    }

    void add(MapDocument map) {
        maps.put(map.id, map);
        setDirty();
    }

    void consume(MapDocument fragment) {
        if (maps.remove(fragment.id, fragment)) setDirty();
    }

    static MapLibrary load(CompoundTag nbt, HolderLookup.Provider registries) {
        MapLibrary library = new MapLibrary();
        for (Tag row : nbt.getList("maps", Tag.TAG_COMPOUND)) {
            CompoundTag tag = (CompoundTag) row;
            var paper = new MapDocument.Bounds(tag.getInt("left"), tag.getInt("top"),
                    tag.getInt("right"), tag.getInt("bottom"));
            var map = new MapDocument(tag.getUUID("id"), tag.getUUID("owner"), tag.getString("dimension"), paper);
            if (tag.hasUUID("placement")) map.placement = tag.getUUID("placement");
            if (tag.contains("mountedItem", Tag.TAG_COMPOUND)) map.mountedItem = tag.getCompound("mountedItem");
            map.inkCredits = tag.getInt("ink");
            map.readOnly = tag.getBoolean("readOnly");
            for (Tag entry : tag.getList("prints", Tag.TAG_COMPOUND)) {
                var src = (CompoundTag) entry;
                byte[] colors = src.getByteArray("colors");
                if (colors.length == 16384 && src.getInt("scale") >= 0 && src.getInt("scale") <= 4)
                    map.prints.add(new VanillaCharts.Print(src.getInt("x"), src.getInt("z"), src.getInt("scale"),
                            colors, readShape(src.getList("mask", Tag.TAG_LIST))));
            }
            map.revision = tag.getLong("revision");
            readPlayers(tag.getList("editors", Tag.TAG_COMPOUND), map.ownership.editors);
            readPlayers(tag.getList("positionShares", Tag.TAG_COMPOUND), map.positionShares);
            if (tag.hasUUID("claimant")) {
                map.ownership.claimant = tag.getUUID("claimant");
                map.ownership.custodyTicks = tag.getInt("custodyTicks");
                readPlayers(tag.getList("claimantEditors", Tag.TAG_COMPOUND), map.ownership.claimantEditors);
            }
            readTerrain(tag.getList("terrain", Tag.TAG_COMPOUND), map.terrain);
            readTerrain(tag.getList("pending", Tag.TAG_COMPOUND), map.pending);
            readTerrain(tag.getList("removedTerrain", Tag.TAG_COMPOUND), map.removedTerrain);
            if (tag.contains("sheet", Tag.TAG_LIST)) map.setContour(readShape(tag.getList("sheet", Tag.TAG_LIST)));
            readNotes(tag.getList("notes", Tag.TAG_COMPOUND)).forEach(note -> map.notes.entries.put(note.id(), note));
            map.notes.revision = tag.getLong("notesRevision");
            for (Tag entry : tag.getList("landmarks", Tag.TAG_COMPOUND)) {
                CompoundTag marker = (CompoundTag) entry;
                map.landmarks.put(marker.getString("key"), new MapDocument.Landmark(marker.getString("icon"), marker.getString("type"),
                        marker.getInt("x"), marker.getInt("z"), marker.getInt("layer")));
            }
            library.maps.put(map.id, map);
        }
        return library;
    }

    @Override
    public CompoundTag save(CompoundTag nbt, HolderLookup.Provider registries) {
        var rows = new ListTag();
        for (MapDocument map : maps.values()) {
            var tag = new CompoundTag();
            tag.putUUID("id", map.id);
            if (map.placement != null) tag.putUUID("placement", map.placement);
            if (map.mountedItem != null) tag.put("mountedItem", map.mountedItem);
            tag.putUUID("owner", map.ownership.owner);
            tag.put("editors", writePlayers(map.ownership.editors));
            tag.put("positionShares", writePlayers(map.positionShares));
            if (map.ownership.claimant != null) {
                tag.putUUID("claimant", map.ownership.claimant);
                tag.putInt("custodyTicks", map.ownership.custodyTicks);
                tag.put("claimantEditors", writePlayers(map.ownership.claimantEditors));
            }
            tag.putString("dimension", map.dimension);
            tag.putInt("left", map.paper.minX());
            tag.putInt("top", map.paper.minZ());
            tag.putInt("right", map.paper.maxX());
            tag.putInt("bottom", map.paper.maxZ());
            tag.putInt("ink", map.inkCredits);
            tag.putBoolean("readOnly", map.readOnly);
            var prints = new ListTag();
            for (var print : map.prints) {
                var src = new CompoundTag();
                src.putInt("x", print.x());
                src.putInt("z", print.z());
                src.putInt("scale", print.scale());
                src.putByteArray("colors", print.colors());
                src.put("mask", writeShape(print.mask()));
                prints.add(src);
            }
            tag.put("prints", prints);
            tag.putLong("revision", map.revision);
            tag.putLong("notesRevision", map.notes.revision);
            tag.put("terrain", writeTerrain(map.terrain));
            tag.put("pending", writeTerrain(map.pending));
            tag.put("removedTerrain", writeTerrain(map.removedTerrain));
            tag.put("sheet", writeShape(map.sheet()));
            tag.put("notes", writeNotes(map.notes.entries.values()));
            var markers = new ListTag();
            map.landmarks.forEach((key, marker) -> {
                var entry = new CompoundTag();
                entry.putString("key", key);
                entry.putString("icon", marker.icon());
                entry.putString("type", marker.type());
                entry.putInt("x", marker.x());
                entry.putInt("z", marker.z());
                entry.putInt("layer", marker.layer());
                markers.add(entry);
            });
            tag.put("landmarks", markers);
            rows.add(tag);
        }
        nbt.put("maps", rows);
        return nbt;
    }

    private static void readTerrain(ListTag rows, Map<MapDocument.Cell, MapDocument.Terrain> output) {
        for (Tag row : rows) {
            CompoundTag tag = (CompoundTag) row;
            var position = new MapDocument.Cell(tag.getInt("x"), tag.getInt("z"), tag.getInt("layer"));
            output.put(position, new MapDocument.Terrain(tag.getString("biome"), tag.getString("symbol"), tag.getInt("elevation"), tag.getString("trees")));
        }
    }

    private static ListTag writePlayers(java.util.Set<UUID> players) {
        var rows = new ListTag();
        for (UUID player : players) {
            var row = new CompoundTag();
            row.putUUID("id", player);
            rows.add(row);
        }
        return rows;
    }

    static ListTag writeNotes(Iterable<ChartNotes.Note> notes) {
        var rows = new ListTag();
        for (var note : notes) {
            var tag = new CompoundTag();
            tag.putUUID("id", note.id());
            tag.putUUID("author", note.author());
            tag.putInt("tool", note.tool());
            tag.putInt("layer", note.layer());
            tag.putInt("color", note.color());
            tag.putString("label", note.label());
            tag.putDouble("x", note.anchor().x());
            tag.putDouble("z", note.anchor().z());
            if (note.tool() == ChartNotes.QUILL) tag.putInt("size", note.size());
            tag.put("ink", writeShape(note.ink()));
            rows.add(tag);
        }
        return rows;
    }

    static java.util.List<ChartNotes.Note> readNotes(ListTag rows) {
        var notes = new java.util.ArrayList<ChartNotes.Note>();
        for (var row : rows) {
            var tag = (CompoundTag) row;
            notes.add(new ChartNotes.Note(tag.getUUID("id"), tag.getUUID("author"), tag.getInt("tool"), tag.getInt("layer"),
                    tag.getInt("color"), tag.getString("label"), new PaperShape.Point(tag.getDouble("x"), tag.getDouble("z")),
                    readShape(tag.getList("ink", Tag.TAG_LIST)), tag.contains("size")
                            ? Math.clamp(tag.getInt("size"), 0, ChartNotes.SIZES.length - 1)
                            : tag.getInt("tool") == ChartNotes.QUILL ? 2 : 0));
        }
        return notes;
    }

    private static ListTag writeShape(PaperShape sheet) {
        var contours = new ListTag();
        for (var contour : sheet.contours()) {
            var coordinates = new ListTag();
            for (var point : contour) {
                coordinates.add(DoubleTag.valueOf(point.x()));
                coordinates.add(DoubleTag.valueOf(point.z()));
            }
            contours.add(coordinates);
        }
        return contours;
    }

    private static PaperShape readShape(ListTag contours) {
        var polygons = new java.util.ArrayList<java.util.List<PaperShape.Point>>();
        for (Tag entry : contours) {
            ListTag coordinates = (ListTag) entry;
            if (coordinates.size() < 6 || coordinates.size() % 2 != 0) continue;
            var polygon = new java.util.ArrayList<PaperShape.Point>();
            for (int i = 0; i < coordinates.size(); i += 2) {
                polygon.add(new PaperShape.Point(coordinates.getDouble(i), coordinates.getDouble(i + 1)));
            }
            polygons.add(polygon);
        }
        return PaperShape.contours(polygons);
    }

    private static void readPlayers(ListTag rows, java.util.Set<UUID> players) {
        for (Tag row : rows) players.add(((CompoundTag) row).getUUID("id"));
    }

    private static ListTag writeTerrain(Map<MapDocument.Cell, MapDocument.Terrain> samples) {
        var list = new ListTag();
        samples.forEach((cell, terrain) -> {
            var tag = new CompoundTag();
            tag.putInt("x", cell.x());
            tag.putInt("z", cell.z());
            tag.putInt("layer", cell.layer());
            tag.putString("biome", terrain.biome());
            tag.putString("symbol", terrain.symbol());
            tag.putInt("elevation", terrain.elevation());
            if (!terrain.trees().isEmpty()) tag.putString("trees", terrain.trees());
            list.add(tag);
        });
        return list;
    }
}
