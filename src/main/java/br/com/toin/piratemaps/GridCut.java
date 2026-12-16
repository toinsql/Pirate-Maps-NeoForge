package br.com.toin.piratemaps;

import java.util.ArrayList;
import java.util.List;

/** Traces the same whole-cell cut for the preview and the server. */
final class GridCut {
    private static final int MAX_STEPS = 4096;

    static List<MapNetwork.Vertex> trace(List<MapNetwork.Vertex> points) {
        if (points.isEmpty()) return List.of();
        int edges = points.size() >= 3 ? points.size() : points.size() - 1;
        long steps = 0;
        for (int i = 0; i < edges; i++) {
            var start = points.get(i);
            var end = points.get((i + 1) % points.size());
            steps += Math.min(Math.abs((long) end.x() - start.x()), Math.abs((long) end.z() - start.z()));
            if (steps > MAX_STEPS) return List.of();
        }
        var trace = new ArrayList<MapNetwork.Vertex>();
        trace.add(points.getFirst());
        for (int i = 0; i < edges; i++) addEdge(trace, points.get(i), points.get((i + 1) % points.size()));
        return trace;
    }

    private static void addEdge(List<MapNetwork.Vertex> trace, MapNetwork.Vertex start, MapNetwork.Vertex end) {
        long dx = (long) end.x() - start.x(), dz = (long) end.z() - start.z();
        if (dx == 0 || dz == 0) {
            append(trace, end);
            return;
        }
        boolean alongX = Math.abs(dx) >= Math.abs(dz);
        long major = alongX ? dx : dz;
        long minor = alongX ? dz : dx;
        long majorLength = Math.abs(major);
        long steps = Math.abs(minor);
        int sign = Long.signum(major);
        int cross = Long.signum(minor);
        for (int step = 1; step <= steps; step++) {
            // Round ties in the same world direction, even when tracing an edge in reverse.
            long distance = ((2L * step - 1) * majorLength + steps - (sign < 0 ? 1 : 0)) / (2 * steps);
            int along = (int) (sign * distance);
            append(trace, offset(start, alongX, along, cross * (step - 1)));
            append(trace, offset(start, alongX, along, cross * step));
        }
        append(trace, end);
    }

    private static MapNetwork.Vertex offset(MapNetwork.Vertex start, boolean alongX, int along, int across) {
        return new MapNetwork.Vertex(start.x() + (alongX ? along : across), start.z() + (alongX ? across : along));
    }

    private static void append(List<MapNetwork.Vertex> trace, MapNetwork.Vertex point) {
        if (!trace.getLast().equals(point)) trace.add(point);
    }
}
