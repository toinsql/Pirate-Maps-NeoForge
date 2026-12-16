package br.com.toin.piratemaps;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** The shared geometry for mounting, hit detection, and the renderer. */
record ChartSurface(BlockPos anchor, Direction face, Direction right, int width, int height, double inset) {
    private static final double EPSILON = 1e-7;
    static final double PAPER_OFFSET = 1.0 / 128;
    private static final double HIT_THICKNESS = 1.0 / 64;

    static ChartSurface find(Level level, BlockPos origin, Direction face, Direction facing, int width, int height) {
        if (face == Direction.DOWN || !level.hasChunkAt(origin)) return null;
        Direction right = face == Direction.UP ? facing.getClockWise() : face.getCounterClockWise();
        double inset = supportPlane(level, origin, face);
        if (!Double.isFinite(inset)) return null;
        var mount = new ChartSurface(origin.immutable(), face, right, width, height, inset);
        return mount.supported(level) ? mount : null;
    }

    Direction down() {
        return face == Direction.UP ? right.getClockWise() : Direction.DOWN;
    }

    BlockPos supportAt(int column, int row) {
        return anchor.relative(right, column).relative(down(), row);
    }

    boolean containsSupport(BlockPos position) {
        Vec3i delta = position.subtract(anchor);
        int column = dot(delta, right);
        int row = dot(delta, down());
        return dot(delta, face) == 0 && column >= 0 && column < width && row >= 0 && row < height;
    }

    private static int dot(Vec3i value, Direction axis) {
        return value.getX() * axis.getStepX() + value.getY() * axis.getStepY() + value.getZ() * axis.getStepZ();
    }

    boolean isSupport(Level level, BlockPos pos) {
        double actual = supportPlane(level, pos, face);
        return Double.isFinite(actual) && Math.abs(actual - inset) <= EPSILON;
    }

    private boolean supported(Level level) {
        Object frame = SableCharts.containing(level, anchor);
        for (int row = 0; row < height; row++) {
            for (int column = 0; column < width; column++) {
                BlockPos pos = supportAt(column, row);
                if (!level.hasChunkAt(pos) || SableCharts.containing(level, pos) != frame || !isSupport(level, pos)) return false;
            }
        }
        return true;
    }

    Vec3 origin() {
        Vec3 corner = Vec3.atCenterOf(anchor)
                .subtract(Vec3.atLowerCornerOf(right.getNormal()).scale(0.5))
                .subtract(Vec3.atLowerCornerOf(down().getNormal()).scale(0.5));
        double sign = face.getAxisDirection().getStep();
        return corner.add(Vec3.atLowerCornerOf(face.getNormal()).scale((inset - 0.5) * sign + PAPER_OFFSET));
    }

    BlockPos supportAnchorAt(Vec3 corner) {
        double sign = face.getAxisDirection().getStep();
        return BlockPos.containing(corner.add(Vec3.atLowerCornerOf(right.getNormal()).scale(0.5))
                .add(Vec3.atLowerCornerOf(down().getNormal()).scale(0.5))
                .subtract(Vec3.atLowerCornerOf(face.getNormal()).scale((inset - 0.5) * sign + PAPER_OFFSET)));
    }

    AABB bounds() { return bounds(origin(), face, right, width, height); }

    static AABB bounds(Vec3 origin, Direction face, Direction right, int width, int height) {
        Direction down = face == Direction.UP ? right.getClockWise() : Direction.DOWN;
        Vec3 far = origin.add(Vec3.atLowerCornerOf(right.getNormal()).scale(width))
                .add(Vec3.atLowerCornerOf(down.getNormal()).scale(height))
                .add(Vec3.atLowerCornerOf(face.getNormal()).scale(HIT_THICKNESS));
        return new AABB(origin, far);
    }

    private static double supportPlane(Level level, BlockPos pos, Direction face) {
        VoxelShape shape = level.getBlockState(pos).getCollisionShape(level, pos);
        if (shape.isEmpty()) return Double.NaN;
        Direction.Axis axis = face.getAxis();
        boolean positive = face.getAxisDirection() == Direction.AxisDirection.POSITIVE;
        double extreme = positive ? shape.max(axis) : shape.min(axis);
        if (extreme < 0 || extreme > 1) return Double.NaN;

        VoxelShape coverage = Shapes.empty();
        for (AABB box : shape.toAabbs()) {
            if (Math.abs((positive ? box.max(axis) : box.min(axis)) - extreme) > EPSILON) continue;
            VoxelShape faceOfBox = switch (axis) {
                case X -> Shapes.box(0, box.minY, box.minZ, 1, box.maxY, box.maxZ);
                case Y -> Shapes.box(box.minX, 0, box.minZ, box.maxX, 1, box.maxZ);
                case Z -> Shapes.box(box.minX, box.minY, 0, box.maxX, box.maxY, 1);
            };
            coverage = Shapes.or(coverage, faceOfBox);
        }
        return Shapes.joinIsNotEmpty(Shapes.block(), coverage, BooleanOp.ONLY_FIRST) ? Double.NaN : extreme;
    }
}
