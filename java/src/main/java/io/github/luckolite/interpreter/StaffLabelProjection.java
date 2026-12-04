// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import static io.github.luckolite.interpreter.OmrMeasurePostProcessor.STAFF;
import static io.github.luckolite.interpreter.OmrMeasurePostProcessor.staffLabelBits;

/** Projects semantic staff pixels while preserving each runtimeâ€™s packed label reads. */
final class StaffLabelProjection {
    private StaffLabelProjection() {}

    static boolean cannotBeatFlatThreshold(int[] columns, int active, double threshold) {
        int depth = 0;
        for (int count : columns) depth = Math.max(depth, count);
        int[] depths = new int[depth + 1];
        for (int count : columns) depths[count]++;
        // Two columns can coincide on at most the smaller of their pixel counts.
        // Nest all columns' rows to reach that upper bound for every pair at once.
        long upper = 0;
        for (int level = 1; level <= depth; level++) {
            upper += (long) active * active;
            if (upper > threshold) return false;
            active -= depths[level];
        }
        return true;
    }

    static long staffProjectionScore(
            int[] xs, int[] ys, int height, float centerX, float slope) {
        int[] projection = new int[height];
        for (int i = 0; i < xs.length; i++) {
            int row = Math.round(ys[i] - slope * (xs[i] - centerX));
            if (row >= 0 && row < height) projection[row]++;
        }
        long score = 0;
        for (int value : projection) score += (long) value * value;
        return score;
    }

    static long staffProjectionScore(
            int[] xs, int[] ys, int height, float centerX, float slope, int[] projection, int[] columnEnds) {
        Arrays.fill(projection, 0);
        if (columnEnds != null) {
            int i = 0;
            for (int column = 0; column < columnEnds.length; column++) {
                float displacement = slope * (xs[column] - centerX);
                int shift = Math.round(-displacement);
                double residual = Math.abs((double) displacement + shift);
                // At an exact half the translated integers are still exactly representable.
                // Otherwise allow for rounding the subtraction anywhere in this column.
                if (residual == .5 || .5 - residual > .5 * Math.ulp(height + Math.abs(displacement))) {
                    for (; i < columnEnds[column]; i++) {
                        int row = ys[i] + shift;
                        if (row >= 0 && row < height) projection[row]++;
                    }
                } else {
                    for (; i < columnEnds[column]; i++) {
                        int row = Math.round(ys[i] - displacement);
                        if (row >= 0 && row < height) projection[row]++;
                    }
                }
            }
        } else {
            for (int i = 0; i < xs.length; i++) {
                int row = Math.round(ys[i] - slope * (xs[i] - centerX));
                if (row >= 0 && row < height) projection[row]++;
            }
        }
        long score = 0;
        for (int value : projection) score += (long) value * value;
        return score;
    }

    static int countStaffLabels(byte[] labels, int at, int end) {
        int count = 0;
        for (; at <= end - Long.BYTES; at += Long.BYTES)
            count += Long.bitCount(staffLabelBits(labels, at));
        for (; at < end; at++) if (labels[at] == STAFF) count++;
        return count;
    }

    /** Project a crop in local y coordinates, counting even the staff pixels projected outside it. */
    static int projectStaffLabels(byte[] labels, int offset, int width, int height,
            float slope, int[] projection) {
        int total = 0;
        float centerX = width * .5f;
        boolean horizontal = slope == 0 && height <= (1 << 24);
        for (int y = 0, row = offset; y < height; y++, row += width) {
            if (horizontal) {
                int count = countStaffLabels(labels, row, row + width);
                projection[y] += count;
                total += count;
                continue;
            }
            int x = 0;
            for (; x <= width - Long.BYTES; x += Long.BYTES) {
                long bits = staffLabelBits(labels, row + x);
                total += Long.bitCount(bits);
                while (bits != 0) {
                    int column = x + Long.numberOfTrailingZeros(bits) / Byte.SIZE;
                    int target = Math.round(y - slope * (column - centerX));
                    if (target >= 0 && target < height) projection[target]++;
                    bits &= bits - 1;
                }
            }
            for (; x < width; x++) {
                if (labels[row + x] != STAFF) continue;
                int target = Math.round(y - slope * (x - centerX));
                if (target >= 0 && target < height) projection[target]++;
                total++;
            }
        }
        return total;
    }
}
