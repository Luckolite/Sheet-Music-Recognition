// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static io.github.luckolite.interpreter.OmrMeasurePostProcessor.SYMBOL;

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

    /** A counter alone is insufficient: a four also has a continuing right shaft and crossbar. */
    static boolean completeFourCounter(
            byte[] gray,
            int width,
            int height,
            int left,
            int top,
            int right,
            int bottom,
            int firstLine,
            float gap) {
        int radius = Math.max(1, Math.round(gap * .12f));
        for (int shaft = right + 1;
                shaft <= Math.min(width - 1, Math.round(right + gap * .45f));
                shaft++) {
            int total = 0, ink = 0, below = 0;
            for (int y = Math.max(0, Math.round(top - gap * .5f));
                    y <= Math.min(height - 1, Math.round(bottom + gap * .55f));
                    y++) {
                if (onMeterRule(y, firstLine, gap, radius)) continue;
                total++;
                if ((gray[y * width + shaft] & 255) < 160) {
                    ink++;
                    if (y > bottom + gap * .2f) below++;
                }
            }
            if (total < gap * .6f || ink < total * .85f || below < gap * .15f) continue;
            for (int bar = bottom + 1;
                    bar <= Math.min(height - 1, Math.round(bottom + gap * .25f));
                    bar++) {
                if (onMeterRule(bar, firstLine, gap, radius)) continue;
                int end = Math.min(width - 1, Math.round(shaft + gap * .15f));
                int count = 0;
                for (int x = left; x <= end; x++) if ((gray[bar * width + x] & 255) < 160) count++;
                if (count < (end - left + 1) * .85f) continue;
                int clear = 0, area = 0;
                for (int y = Math.round(bottom + gap * .3f);
                        y <= Math.min(height - 1, Math.round(bottom + gap * .55f));
                        y++) {
                    if (onMeterRule(y, firstLine, gap, radius)) continue;
                    for (int x = left; x < right - Math.round(gap * .1f); x++) {
                        area++;
                        if ((gray[y * width + x] & 255) >= 160) clear++;
                    }
                }
                if (area > 0 && clear >= area * .8f) return true;
            }
        }
        return false;
    }

    /** A three above a four has two open left bowls over one enclosed triangular counter. */
    static boolean threeOverFourCounters(
            byte[] gray, int width, int height, int column, int top, int bottom, float gap) {
        var counters = triangularStaffCounters(gray, width, height, column, top, bottom, gap, true);
        if (counters.size() != 1) return false;
        float y = counters.get(0)[1], middle = (top + bottom) * .5f;
        if (y < middle + gap * .2f || y > middle + gap * 1.6f) return false;
        for (int bowl = 0; bowl < 2; bowl++) {
            int support = 0;
            int first = Math.max(0, Math.round(top + gap * (bowl + .2f)));
            int last = Math.min(height - 1, Math.round(top + gap * (bowl + .88f)));
            for (int row = first; row <= last; row++)
                if (separatedNumeralInk(gray, width, row, column, gap)) support++;
            if (support < Math.max(2, Math.floor(gap * .22f))) return false;
        }
        return true;
    }

    /** A two has an open upper bowl, a descending stroke and a broad foot. */
    static boolean twoOverFourCounters(
            byte[] gray, int width, int height, int column, int top, int bottom, float gap) {
        var counters = triangularStaffCounters(gray, width, height, column, top, bottom, gap, true, true);
        if (counters.size() != 1) return false;
        float counterY = counters.get(0)[1];
        if (counterY < top + gap * 2.8f || counterY > top + gap * 3.55f) return false;
        int bowlRows = 0, diagonalRows = 0, footRows = 0;
        for (int y = Math.max(0, Math.round(top + gap * .3f));
                y <= Math.min(height - 1, Math.round(top + gap * 1.92f)); y++) {
            float row = (y - top) / gap;
            if (row <= .85f) {
                if (separatedNumeralInk(gray, width, y, column, gap)) bowlRows++;
                continue;
            }
            if (onMeterRule(y, top, gap, Math.max(1, Math.round(gap * .15f)))) continue;
            int left = Math.max(0, Math.round(column - gap * 1.5f));
            int right = Math.min(width - 1, Math.round(column + gap * .6f));
            int start = right + 1, end = left - 1, ink = 0;
            for (int x = left; x <= right; x++) {
                if ((gray[y * width + x] & 255) > 160) continue;
                start = Math.min(start, x);
                end = x;
                ink++;
            }
            if (start <= left || end >= right || ink != end - start + 1) continue;
            if (row <= 1.52f
                    && ink >= gap * .32f && ink <= gap * .9f
                    && (start + end) * .5f < column - gap * .2f) diagonalRows++;
            if (row >= 1.65f && ink >= gap * 1.2f
                    && start < column - gap * .8f && end >= column) footRows++;
        }
        return bowlRows >= Math.max(2, Math.round(gap * .24f))
                && diagonalRows >= Math.max(2, Math.round(gap * .15f))
                && footRows >= Math.max(2, Math.round(gap * .12f));
    }

    /** A physically printed open four can lack the closed counter expected by the usual reader. */
    static boolean twoOverOpenFour(byte[] labels, byte[] gray, int width, int height,
            int column, int top, float gap) {
        if (gap < 8 || column < gap * 1.7f || column + gap * 1.2f >= width
                || top < 0 || top + 4 * gap >= height) return false;
        int bowl = 0, diagonal = 0, foot = 0;
        int left = Math.round(column - 1.5f * gap), right = Math.round(column + .64f * gap);
        for (int y = Math.round(top + .3f * gap); y <= Math.round(top + 2.12f * gap); y++) {
            float row = (y - top) / gap;
            if (row <= .85f) {
                if (separatedNumeralInk(gray, width, y, column, gap, .8f)) bowl++;
            } else if (row < 1.65f) {
                int start = right + 1, end = left - 1, ink = 0;
                for (int x = left; x <= right; x++) if ((gray[y * width + x] & 255) < 160) {
                    start = Math.min(start, x);
                    end = x;
                    ink++;
                }
                if (start > left && end < right && ink == end - start + 1
                        && ink >= gap * .25f && ink <= gap * .90f
                        && (end + start) * .5f < column - .17f * gap) diagonal++;
            } else if (meterGlyphInk(labels, gray, width, y, column - .95f * gap, column + .1f * gap)
                    >= gap * .80f) foot++;
        }
        if (bowl < gap * .30f || diagonal < gap * .21f || foot < gap * .16f) return false;
        int radius = Math.max(1, Math.round(gap * .12f));
        for (int shaft = column; shaft <= Math.round(column + .45f * gap); shaft++) {
            int upper = 0, lower = 0;
            for (int y = Math.round(top + gap * 2.36f); y <= Math.round(top + gap * 3.94f); y++) {
                if (onMeterRule(y, top, gap, radius)) continue;
                int ink = 0;
                for (int x = shaft - 1; x <= shaft + 1; x++)
                    if ((gray[y * width + x] & 255) < 160) ink++;
                if (ink < 2) continue;
                if (y < top + gap * 2.88f) upper++;
                if (y > top + gap * 3.20f) lower++;
            }
            if (upper < gap * .35f || lower < gap * .50f) continue;
            int arm = 0, crossbar = 0;
            for (int y = Math.round(top + gap * 2.62f); y <= Math.round(top + gap * 3.46f); y++) {
                if (y <= Math.round(top + gap * 3.04f)
                        && meterGlyphInk(labels, gray, width, y, shaft - 1.25f * gap, shaft - .72f * gap)
                                >= Math.round(.18f * gap)) arm++;
                if (y >= Math.round(top + gap * 2.96f)
                        && meterGlyphInk(labels, gray, width, y, shaft - .85f * gap, shaft + .65f * gap)
                                >= 1.03f * gap
                        && meterGlyphInk(labels, gray, width, y, shaft + .35f * gap, shaft + .65f * gap)
                                >= .12f * gap) crossbar++;
            }
            if (arm < gap * .14f || crossbar < gap * .14f) continue;
            int foreground = 0, area = 0;
            for (int y = Math.round(top + gap * 3.50f); y < Math.round(top + gap * 3.89f); y++)
                for (int x = Math.round(shaft - gap); x < Math.round(shaft - gap * .40f); x++) {
                    if ((gray[y * width + x] & 255) < 160) foreground++;
                    area++;
                }
            if (area > 0 && foreground <= area * .12f) return true;
        }
        return false;
    }

    private static int meterGlyphInk(byte[] labels, byte[] gray, int width, int y,
            float left, float right) {
        int ink = 0;
        for (int x = Math.round(left); x < Math.round(right); x++) {
            int at = y * width + x;
            if (labels[at] == SYMBOL && (gray[at] & 255) < 160) ink++;
        }
        return ink;
    }
}
