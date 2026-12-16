package br.com.toin.piratemaps;

import java.awt.Shape;
import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;

/** A world-aligned paper silhouette and its exact clipped contours, in map cell units. */
final class PaperShape {
    private static final double SEAM_TOLERANCE = 1e-7;
    private final Area area;

    private PaperShape(Area area) {
        this.area = area;
    }

    static PaperShape painted(Shape shape) {
        var polygon = new Path2D.Double();
        polygon.append(shape.getPathIterator(null, 1.0 / 64), false);
        return new PaperShape(new Area(polygon));
    }

    static PaperShape rectangle(MapDocument.Bounds bounds) {
        return new PaperShape(new Area(new Rectangle2D.Double(bounds.minX(), bounds.minZ(),
                (double) bounds.maxX() - bounds.minX(), (double) bounds.maxZ() - bounds.minZ())));
    }

    static PaperShape polygon(List<Point> vertices) {
        if (vertices.size() < 3) throw new IllegalArgumentException("A cut needs at least three points");
        return contours(List.of(vertices));
    }

    static PaperShape contours(List<List<Point>> contours) {
        var path = new Path2D.Double(Path2D.WIND_EVEN_ODD);
        for (List<Point> ring : contours) {
            if (ring.size() < 3) throw new IllegalArgumentException("A contour needs at least three points");
            path.moveTo(ring.getFirst().x(), ring.getFirst().z());
            for (int i = 1; i < ring.size(); i++) path.lineTo(ring.get(i).x(), ring.get(i).z());
            path.closePath();
        }
        return new PaperShape(new Area(path));
    }

    PaperShape intersect(PaperShape other) {
        var result = new Area(area);
        result.intersect(other.area);
        return new PaperShape(result);
    }

    PaperShape subtract(PaperShape other) {
        var result = new Area(area);
        result.subtract(other.area);
        return new PaperShape(result);
    }

    PaperShape union(PaperShape other) {
        var result = new Area(area);
        result.add(other.area);
        return new PaperShape(result);
    }

    boolean fitsAlongEdge(PaperShape other) {
        var bounds = area.getBounds2D();
        var target = other.area.getBounds2D();
        if (bounds.getMaxX() + SEAM_TOLERANCE < target.getMinX() || target.getMaxX() + SEAM_TOLERANCE < bounds.getMinX()
                || bounds.getMaxY() + SEAM_TOLERANCE < target.getMinY() || target.getMaxY() + SEAM_TOLERANCE < bounds.getMinY()) return false;
        if (!intersect(other).isEmpty()) return false;
        var edges = segments();
        var others = other.segments();
        for (var edge : edges) for (var candidate : others) {
            if (edge.overlaps(candidate)) return true;
        }
        return false;
    }

    private List<Segment> segments() {
        var result = new ArrayList<Segment>();
        for (var contour : contours()) {
            Point previous = contour.getLast();
            for (Point next : contour) {
                if (!previous.equals(next)) result.add(new Segment(previous, next));
                previous = next;
            }
        }
        return result;
    }

    private record Segment(Point start, Point end) {
        boolean overlaps(Segment other) {
            double x = end.x() - start.x(), z = end.z() - start.z();
            double length = Math.hypot(x, z);
            if (length <= SEAM_TOLERANCE) return false;
            x /= length;
            z /= length;
            double ax = other.start().x() - start.x(), az = other.start().z() - start.z();
            double bx = other.end().x() - start.x(), bz = other.end().z() - start.z();
            if (Math.abs(ax * z - az * x) > SEAM_TOLERANCE || Math.abs(bx * z - bz * x) > SEAM_TOLERANCE) return false;
            double a = ax * x + az * z, b = bx * x + bz * z;
            return Math.min(length, Math.max(a, b)) - Math.max(0, Math.min(a, b)) > SEAM_TOLERANCE;
        }
    }

    boolean contains(double x, double z) { return area.contains(x, z); }
    boolean intersects(double x, double z, double width, double height) { return area.intersects(x, z, width, height); }
    boolean isEmpty() { return area.isEmpty(); }
    boolean sameOutline(PaperShape other) { return area.equals(other.area); }

    MapDocument.Bounds bounds() {
        Rectangle2D bounds = area.getBounds2D();
        if (bounds.isEmpty()) throw new IllegalStateException("Empty paper has no bounds");
        return new MapDocument.Bounds((int) Math.floor(bounds.getMinX()), (int) Math.floor(bounds.getMinY()),
                (int) Math.ceil(bounds.getMaxX()), (int) Math.ceil(bounds.getMaxY()));
    }

    /** Stores the contours as numbers so arbitrary cuts can be restored without a raster mask. */
    List<List<Point>> contours() {
        var output = new ArrayList<List<Point>>();
        List<Point> ring = null;
        double[] coordinate = new double[6];
        for (var path = area.getPathIterator(null); !path.isDone(); path.next()) {
            switch (path.currentSegment(coordinate)) {
                case PathIterator.SEG_MOVETO -> {
                    ring = new ArrayList<>();
                    ring.add(new Point(coordinate[0], coordinate[1]));
                }
                case PathIterator.SEG_LINETO -> ring.add(new Point(coordinate[0], coordinate[1]));
                case PathIterator.SEG_CLOSE -> output.add(List.copyOf(ring));
                default -> throw new IllegalStateException("Paper contours must be polygons");
            }
        }
        return List.copyOf(output);
    }

    record Point(double x, double z) {
        Point {
            if (!Double.isFinite(x) || !Double.isFinite(z)) throw new IllegalArgumentException("Invalid paper coordinate");
        }
    }
}
