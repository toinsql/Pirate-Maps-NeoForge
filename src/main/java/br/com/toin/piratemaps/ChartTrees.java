package br.com.toin.piratemaps;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/** Exact block IDs keep integrations optional. No class from a worldgen mod is linked. */
final class ChartTrees {
    static final Map<String,String> BLOCKS = read("canopies");
    private static final Map<String,String> BIOMES = read("biome_trees");
    static final Set<String> SPECIES = Set.copyOf(BLOCKS.values());

    private static Map<String,String> read(String file) {
        var raw = new Properties();
        try (var in = ChartTrees.class.getResourceAsStream("/assets/pirate_maps/cartography/" + file + ".properties")) {
            raw.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        var map = new HashMap<String,String>();
        raw.forEach((key, value) -> map.put(key.toString(), value.toString()));
        return Map.copyOf(map);
    }

    static String encode(Map<String,Integer> counts) {
        // Fruit blocks share the crown with ordinary leaves.
        if (counts.keySet().stream().anyMatch(s -> s.startsWith("fruit_"))) counts.remove("oak");
        return counts.entrySet().stream()
                .sorted(Map.Entry.<String,Integer>comparingByValue().reversed().thenComparing(Map.Entry::getKey))
                .limit(4).map(Map.Entry::getKey).collect(java.util.stream.Collectors.joining(","));
    }

    static String profile(MapDocument.Terrain cell) {
        return BIOMES.getOrDefault(cell.biome(), switch (cell.symbol()) {
            case "taiga" -> "dense.spruce";
            case "jungle", "jungle_ridge" -> "dense.jungle";
            case "forest" -> "dense.oak";
            case "plain" -> "open.oak";
            default -> "none";
        });
    }

    static String[] species(MapDocument.Terrain cell, String profile) {
        if (!cell.trees().isEmpty()) {
            String[] names = cell.trees().split(",", 5);
            if (names.length <= 4 && java.util.Arrays.stream(names).allMatch(SPECIES::contains)) return names;
        }
        return profile.equals("none") ? new String[0] : new String[]{profile.substring(profile.indexOf('.') + 1)};
    }

    static String sprite(String id) {
        return switch (id) {
            case "oak" -> "atlas/oak2";
            case "spruce" -> "atlas/pine2";
            case "palm" -> "atlas/palm3";
            case "reed" -> "atlas/reed1";
            default -> "atlas/tree_" + id;
        };
    }
}
