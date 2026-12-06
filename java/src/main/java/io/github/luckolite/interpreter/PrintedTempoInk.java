// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0

package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;

/** Bounds and area for connected ink wholly inside a printed tempo crop. */
final class PrintedTempoInk {
    final int left, right, top, bottom, area;

    private PrintedTempoInk(int left, int right, int top, int bottom, int area) {
        this.left = left;
        this.right = right;
        this.top = top;
        this.bottom = bottom;
        this.area = area;
    }

    int width() {
        return right - left + 1;
    }

    int height() {
        return bottom - top + 1;
    }

    /**
     * Complete printed components only; clipping a letter must not manufacture an equals stroke.
     */
    static List<PrintedTempoInk> scanCompleteComponents(
            byte[] gray, int width, int height, int left, int right, int top, int bottom) {
        left = Math.max(0, left);
        right = Math.min(width - 1, right);
        top = Math.max(0, top);
        bottom = Math.min(height - 1, bottom);
        int rw = right - left + 1, rh = bottom - top + 1;
        if (rw <= 0 || rh <= 0) return List.of();
        TempoInkRuns runs = null;
        List<PrintedTempoInk> result = new ArrayList<>();
        for (int y0 = 0, row = top * width + left; y0 < rh; y0++, row += width) {
            for (int x0 = 0, start = y0 * rw; x0 < rw; x0++, start++) {
                if ((gray[row + x0] & 255) >= 155 || runs != null && runs.seen[start]) continue;
                if (runs == null) runs = new TempoInkRuns(rw * rh);
                runs.size = 0;
                runs.enqueue(gray, row, y0 * rw, x0, rw);
                int minX = x0, maxX = x0, maxY = y0, area = 0;
                for (int take = 0; take < runs.size; take += 2) {
                    int first = runs.queue[take], last = runs.queue[take + 1];
                    int y = first / rw, localRow = y * rw, sourceRow = (top + y) * width + left;
                    int xFirst = first - localRow, xLast = last - localRow;
                    area += last - first + 1;
                    minX = Math.min(minX, xFirst);
                    maxX = Math.max(maxX, xLast);
                    maxY = Math.max(maxY, y);
                    // Include both diagonals to preserve eight-connected glyphs.
                    int firstNeighbor = Math.max(0, xFirst - 1);
                    int lastNeighbor = Math.min(rw - 1, xLast + 1);
                    for (int step = -1; step <= 1; step += 2) {
                        int neighborY = y + step;
                        if (neighborY < 0 || neighborY >= rh) continue;
                        int neighborRow = localRow + step * rw, neighborSource = sourceRow + step * width;
                        for (int nx = firstNeighbor; nx <= lastNeighbor; nx++) {
                            if (runs.seen[neighborRow + nx] || (gray[neighborSource + nx] & 255) >= 155)
                                continue;
                            nx = runs.enqueue(gray, neighborSource, neighborRow, nx, rw);
                        }
                    }
                }
                if (minX > 0 && maxX < rw - 1 && y0 > 0 && maxY < rh - 1)
                    result.add(new PrintedTempoInk(left + minX, left + maxX, top + y0, top + maxY, area));
            }
        }
        return result;
    }

    private static final class TempoInkRuns {
        final boolean[] seen;
        int[] queue = new int[64];
        int size;

        TempoInkRuns(int cropSize) {
            seen = new boolean[cropSize];
        }

        int enqueue(byte[] gray, int sourceRow, int localRow, int seed, int width) {
            int first = seed, last = seed;
            // All discovered runs are marked in full, so this run cannot overlap a visited pixel.
            while (first > 0 && (gray[sourceRow + first - 1] & 255) < 155) first--;
            while (last + 1 < width && (gray[sourceRow + last + 1] & 255) < 155) last++;
            java.util.Arrays.fill(seen, localRow + first, localRow + last + 1, true);
            if (size == queue.length) queue = java.util.Arrays.copyOf(queue, Math.multiplyExact(size, 2));
            queue[size++] = localRow + first;
            queue[size++] = localRow + last;
            return last;
        }
    }
}
