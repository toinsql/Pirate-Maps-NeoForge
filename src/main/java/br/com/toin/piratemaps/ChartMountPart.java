package br.com.toin.piratemaps;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;

/** The physical rectangle of one entity section, in block offsets from the sheet's origin. */
record ChartMountPart(int left, int top, int width, int height) {
    static List<ChartMountPart> divide(ChartSurface surface) {
        var parts = new ArrayList<ChartMountPart>();
        Direction down = surface.down();
        for (int row = 0; row < surface.height();) {
            int rows = Math.min(surface.height() - row, remaining(down, down.getAxis().choose(
                    surface.anchor().getX(), surface.anchor().getY(), surface.anchor().getZ()) + row * down.getAxisDirection().getStep()));
            for (int column = 0; column < surface.width();) {
                Direction right = surface.right();
                int columns = Math.min(surface.width() - column, remaining(right, right.getAxis().choose(
                        surface.anchor().getX(), surface.anchor().getY(), surface.anchor().getZ()) + column * right.getAxisDirection().getStep()));
                parts.add(new ChartMountPart(column, row, columns, rows));
                column += columns;
            }
            row += rows;
        }
        return parts;
    }

    private static int remaining(Direction direction, int coordinate) {
        int offset = Math.floorMod(coordinate, 16);
        return direction.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 16 - offset : offset + 1;
    }

    ChartSurface on(ChartSurface surface) {
        return new ChartSurface(surface.supportAt(left, top), surface.face(), surface.right(), width, height, surface.inset());
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.putInt("left", left);
        tag.putInt("top", top);
        tag.putInt("width", width);
        tag.putInt("height", height);
        return tag;
    }

    static ChartMountPart load(CompoundTag tag) {
        int width = tag.getInt("width"), height = tag.getInt("height");
        if (width <= 0 || height <= 0) return null;
        return new ChartMountPart(tag.getInt("left"), tag.getInt("top"), width, height);
    }
}
