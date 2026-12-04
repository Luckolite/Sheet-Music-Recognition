// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static io.github.luckolite.interpreter.OmrMeasurePostProcessor.completeFourCounter;

/** Finds enclosed meter counters and separates open numeral strokes from staff rules. */
final class StaffMeterCounterInk {
    private StaffMeterCounterInk() {}

    static boolean onMeterRule(int y, int first, float gap, int radius) {
        for (int i = 0; i < 5; i++)
            if (Math.abs(y - (first + Math.round(i * gap))) <= radius) return true;
        return false;
    }

    static List<float[]> triangularStaffCounters(
            byte[] gray, int width, int height, int column, int top, int bottom, float gap) {
        return triangularStaffCounters(gray, width, height, column, top, bottom, gap, false);
    }

    static List<float[]> triangularStaffCounters(
            byte[] gray,
            int width,
            int height,
            int column,
            int top,
            int bottom,
            float gap,
            boolean allowClipped) {
        return triangularStaffCounters(
                gray, width, height, column, top, bottom, gap, allowClipped, false);
    }

    static List<float[]> triangularStaffCounters(
            byte[] gray,
            int width,
            int height,
            int column,
            int top,
            int bottom,
            float gap,
            boolean allowClipped,
            boolean quantizedMeter) {
        int left = Math.max(0, column - Math.round(gap * 1.6f)),
                right = Math.min(width - 1, column + Math.round(gap * .5f));
        int first = Math.max(0, top - Math.round(gap * .2f)),
                last = Math.min(height - 1, bottom + Math.round(gap * .2f));
        int w = right - left + 1, h = last - first + 1;
        if (w < 5 || h < 10) return List.of();
        int stride = w + 2;
        int firstSeed = MeterCounterFlood.nextRoof(gray, width, left, first, w, h, 0);
        if (firstSeed < 0) return List.of();
        byte[] paper = MeterCounterFlood.paperMask(gray, width, left, first, w, h);
        var queue = new MeterCounterFlood(w, h);
        int[] rows = new int[h];
        List<float[]> counters = new ArrayList<>();
        for (int seed = firstSeed; seed >= 0;
                seed = MeterCounterFlood.nextRoof(gray, width, left, first, w, h, seed + 1)) {
            if (paper[seed] == 0) continue;
            queue.drain(paper, stride, seed);
            int write = queue.area;
            if (write < gap * gap * .05f || write > gap * gap * .4f) continue;
            int minX = w, maxX = -1, minY = h, maxY = -1;
            Arrays.fill(rows, 0);
            for (int index = 0; index < queue.boundCount; index += 2) {
                int at = queue.runBounds[index], x = at % stride - 1, y = at / stride - 1;
                int length = queue.runBounds[index + 1] - at + 1, lastX = x + length - 1;
                rows[y] += length;
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, lastX);
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
            }
            int cw = maxX - minX + 1, ch = maxY - minY + 1;
            // A staff rule can clip the top of the four's counter. Its surviving
            // widening pocket still corroborates the two open bowls above it.
            boolean clipped =
                    allowClipped
                            && Math.abs(first + minY - (top + bottom) * .5f - gap) <= gap * .2f
                            && ch >= Math.floor(gap * .15f);
            if (minX == 0
                    || maxX == w - 1
                    || minY == 0
                    || maxY == h - 1
                    || cw < gap * .2f
                    || cw > gap
                    || (ch < gap * .2f && !clipped)
                    || ch > gap * .85f
                    || left + maxX > column + gap * .3f) continue;
            int half = ch / 2;
            float upper = 0, lower = 0;
            for (int j = 0; j < half; j++) {
                upper += rows[minY + j];
                lower += rows[maxY - j];
            }
            // Parallel double bars enclose rectangular spaces, not widening counters.
            float required = Math.max(1f, gap * (clipped ? .05f : .1f));
            // Meter-only proof compares an integral pixel excess at its representable resolution.
            if (quantizedMeter
                    ? lower - upper < Math.round(required * Math.max(1, half))
                    : (lower - upper) / Math.max(1, half) < required) continue;
            if (quantizedMeter
                    && !completeFourCounter(
                            gray,
                            width,
                            height,
                            left + minX,
                            first + minY,
                            left + maxX,
                            first + maxY,
                            top,
                            gap)) continue;
            counters.add(new float[] {left + (minX + maxX) * .5f, first + (minY + maxY) * .5f});
        }
        return counters;
    }

    static boolean separatedNumeralInk(
            byte[] gray, int width, int y, int column, float gap) {
        return separatedNumeralInk(gray, width, y, column, gap, .6f);
    }

    static boolean separatedNumeralInk(byte[] gray, int width, int y, int column,
            float gap, float maxBowlSpace) {
        int left = Math.max(0, column - Math.round(gap * 1.4f));
        int right = Math.min(width - 1, column + Math.round(gap * .65f));
        int previousStart = -1, previousEnd = -1;
        for (int x = left; x <= right; ) {
            if ((gray[y * width + x] & 255) > 160) {
                x++;
                continue;
            }
            int start = x;
            while (x <= right && (gray[y * width + x] & 255) <= 160) x++;
            int end = x - 1, span = end - start + 1;
            if (start == left || end == right) {
                previousStart = -1;
                continue;
            }
            if (previousStart >= 0) {
                int earlier = previousEnd - previousStart + 1, space = start - previousEnd - 1;
                float center = (previousStart + previousEnd) * .5f;
                if (earlier >= gap * .15f
                        && earlier <= gap * .8f
                        && span >= gap * .15f
                        && span <= gap * .8f
                        && space >= gap * .12f
                        && space <= gap * maxBowlSpace
                        && center >= column - gap * 1.1f
                        && center <= column - gap * .25f
                        && start <= column + gap * .15f
                        && end >= column - gap * .15f) return true;
            }
            previousStart = start;
            previousEnd = end;
        }
        return false;
    }
}
