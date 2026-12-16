package br.com.toin.piratemaps;

import java.util.List;

final class ChartMarkers {
    static final List<Mark> PLAYER = List.of(new Mark(-1, -5, 1, -3, 0xFF8C3B29),
            new Mark(-2, -3, 2, -1, 0xFF8C3B29), new Mark(-3, -1, 3, 3, 0xFF8C3B29));
    static final List<Mark> SHARED_PLAYER = PLAYER.stream()
            .map(mark -> new Mark(mark.left(), mark.top(), mark.right(), mark.bottom(), 0xFF305F68)).toList();
    static final List<Mark> DEATH = List.of(new Mark(-3, -4, 4, 1, 0xFFEBDDB7),
            new Mark(-2, 1, 3, 3, 0xFFEBDDB7), new Mark(-2, -2, 0, 0, 0xFF493323), new Mark(1, -2, 3, 0, 0xFF493323));

    record Mark(int left, int top, int right, int bottom, int color) {}
}
