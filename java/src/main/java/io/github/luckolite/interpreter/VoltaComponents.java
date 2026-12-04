// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.function.IntPredicate;

/** Traverses eight-connected dark pixels as horizontal runs in a staff band. */
final class VoltaComponents {
    private static final int DARK_LIMIT = 170;
    private final byte[] gray;
    private final int width;
    private final IntPredicate inkBlock;
    private boolean[] seen = new boolean[0];
    private int[] runs = new int[256];
    private int offset, rows, size, leftColumn, rightColumn, seed, queued;

    int left, right, first, last;

    VoltaComponents(byte[] gray, int width, IntPredicate inkBlock) {
        this.gray = gray;
        this.width = width;
        this.inkBlock = inkBlock;
    }

    void reset(int top, int rows, int leftColumn, int rightColumn) {
        this.offset = top * width;
        this.rows = rows;
        this.leftColumn = leftColumn;
        this.rightColumn = rightColumn;
        size = width * rows;
        seed = 0;
        if (seen.length < size) seen = new boolean[size];
        else Arrays.fill(seen, 0, size, false);
        if (leftColumn != 0 || rightColumn != width) {
            for (int row = 0; row < size; row += width) {
                Arrays.fill(seen, row, row + leftColumn, true);
                Arrays.fill(seen, row + rightColumn, row + width, true);
            }
        }
    }

    boolean next() {
        while (seed < size && (seen[seed] || !dark(seed))) seed++;
        if (seed == size) return false;
        first = seed / width;
        last = first;
        left = width;
        right = -1;
        queued = 0;
        append(seed, first * width);
        seed = runs[1] + 1;
        for (int take = 0; take < queued; take += 2) {
            int from = runs[take], to = runs[take + 1], y = from / width;
            int row = y * width, x0 = from - row, x1 = to - row;
            left = Math.min(left, x0);
            right = Math.max(right, x1);
            last = Math.max(last, y);
            int neighborLeft = Math.max(leftColumn, x0 - 1);
            int neighborRight = Math.min(rightColumn - 1, x1 + 1);
            for (int step = -1; step <= 1; step += 2) {
                if (y + step < 0 || y + step >= rows) continue;
                int neighbor = row + step * width;
                for (int next = neighbor + neighborLeft; next <= neighbor + neighborRight; next++) {
                    if (seen[next] || !dark(next)) continue;
                    next = append(next, neighbor);
                }
            }
        }
        return true;
    }

    void project(VoltaStrokeProfile profile, int height) {
        profile.prepare(right - left + 1, height);
        int[] roof = profile.roof, floor = profile.floor, count = profile.count;
        for (int i = 0; i < queued; i += 2) {
            int row = runs[i] / width;
            int start = runs[i] - row * width - left;
            int end = runs[i + 1] - row * width - left;
            int y = row - first;
            for (int x = start; x <= end; x++) {
                roof[x] = Math.min(roof[x], y);
                floor[x] = Math.max(floor[x], y);
                count[x]++;
            }
        }
    }

    private boolean dark(int index) {
        return (gray[offset + index] & 255) < DARK_LIMIT;
    }

    private int append(int point, int row) {
        int start = point, end = point;
        int lower = row + leftColumn, upper = row + rightColumn;
        if (inkBlock != null) {
            while (start - lower >= Long.BYTES && inkBlock.test(offset + start - Long.BYTES))
                start -= Long.BYTES;
            while (upper - end > Long.BYTES && inkBlock.test(offset + end + 1))
                end += Long.BYTES;
        }
        while (start > lower && dark(start - 1)) start--;
        while (end + 1 < upper && dark(end + 1)) end++;
        Arrays.fill(seen, start, end + 1, true);
        if (queued == runs.length) runs = Arrays.copyOf(runs, Math.multiplyExact(queued, 2));
        runs[queued++] = start;
        runs[queued++] = end;
        return end;
    }
}
