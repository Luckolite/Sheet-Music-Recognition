// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.OmrMeasurePostProcessor.StrokeEdgeTurns;
import java.util.Arrays;
import static io.github.luckolite.interpreter.OmrMeasurePostProcessor.RAW_BARLINE_DARK;
import static io.github.luckolite.interpreter.OmrMeasurePostProcessor.MAX_CONNECTED_STAFF_SEPARATION_GAPS;
import static io.github.luckolite.interpreter.OmrMeasurePostProcessor.NOTEHEAD;
import static io.github.luckolite.interpreter.OmrMeasurePostProcessor.STAFF;
import static io.github.luckolite.interpreter.OmrMeasurePostProcessor.headTouchesColumn;
import static io.github.luckolite.interpreter.OmrMeasurePostProcessor.countLabel;
import static io.github.luckolite.interpreter.OmrMeasurePostProcessor.isVerticalInk;

/** Distinguishes finite printed barlines from note stems and vertical ornaments. */
final class FiniteBarlineEvidence {
    private FiniteBarlineEvidence() {}

    /** Checks the printed rule before letting nearby symbols veto its boundary. */
    static boolean provesFiniteBarline(byte[] labels, byte[] gray, int width, int height,
            int center, int[] rows, float gap, float shift) {
        if (gray == null || gap < 8 || gap > 32 || center < 0 || center >= width) return false;
        var printed = connectionStaffRows(gray, width, height, center, rows, gap, shift);
        if (printed == null) return false;
        int top = Math.round(printed[0]), bottom = Math.round(printed[4]);
        int radius = Math.max(1, Math.round(gap * .12f));
        for (int x = center - radius; x <= center + radius; x++) {
            if (!finiteRuleAxis(gray, width, height, x, top, bottom, printed, gap)) continue;
            if (ClosedHeadBarlineGuard.attached(gray, width, height, x, top, bottom, gap)) continue;
            if (labels != null
                    && (headTouchesColumn(labels, gray, width, height, x,
                                Math.round(top - gap * 1.5f), Math.round(bottom + gap * 1.5f),
                                rows, gap, shift)
                            || distantHeadOnSameStem(labels, gray, width, height, x, top, bottom, gap)))
                continue;
            return true;
        }
        return false;
    }

    private static boolean finiteRuleAxis(byte[] gray, int width, int height, int x,
            int top, int bottom, float[] rows, float gap) {
        int reach = Math.round(gap * .38f);
        int maxTail = Math.round(gap * 1.22f);
        if (x - reach < 0 || x + reach >= width || top - maxTail < 1 || bottom + maxTail >= height - 1)
            return false;
        int missing = 0;
        for (int y = top; y <= bottom; y++) {
            if ((gray[y * width + x] & 255) >= 150 && ++missing > 1) return false;
        }
        // A displaced staff boundary can extend a short distance at one end.
        // Check continuity so a separate mark or line of text cannot extend it.
        int above = ruleTail(gray, width, x, top, -1, maxTail);
        int below = ruleTail(gray, width, x, bottom, 1, maxTail);
        if (Math.min(above, below) > 2) return false;
        if (above > maxTail || below > maxTail) {
            int sign = above > maxTail ? -1 : 1;
            int edge = sign < 0 ? top : bottom;
            if (!joinsDistantStaff(gray, width, height, x, edge, sign, maxTail, gap)) return false;
        }
        int clearSpaces = 0;
        for (int i = 1; i < rows.length; i++) {
            int mid = Math.round((rows[i - 1] + rows[i]) * .5f);
            int clear = 0;
            for (int y = mid - 2; y <= mid + 2; y++)
                if ((gray[y * width + x - reach] & 255) >= 180
                        && (gray[y * width + x + reach] & 255) >= 180) clear++;
            if (clear >= 4) clearSpaces++;
        }
        return clearSpaces >= 3;
    }

    /** An uninterrupted shared barline can cross even a widely spaced pair of staves. */
    private static boolean joinsDistantStaff(byte[] gray, int width, int height,
            int x, int edge, int sign, int shortTail, float gap) {
        int far = edge + sign * (shortTail + 1);
        while (far > 0 && far < height - 1 && (gray[(far + sign) * width + x] & 255) < 150)
            far += sign;
        if (Math.abs(far - edge) < gap * 8) return false;
        int[] seed = new int[5];
        float start = sign < 0 ? far : far - gap * 4;
        for (int i = 0; i < seed.length; i++) seed[i] = Math.round(start + i * gap);
        var remote = connectionStaffRows(gray, width, height, x, seed, gap, 0);
        return remote != null && Math.abs(remote[sign < 0 ? 0 : 4] - far) <= 2;
    }

    static int ruleTail(byte[] gray, int width, int x, int edge, int sign, int limit) {
        int length = 0;
        while (length <= limit && (gray[(edge + sign * (length + 1)) * width + x] & 255) < 150)
            length++;
        return length;
    }

    static boolean isolatedFullHeightRule(
            byte[] gray, int w, int h, int x, int[] rows, float gap, float shift) {
        int top = Math.round(rows[0] + shift),
                bottom = Math.round(rows[4] + shift),
                hit = 0,
                outside = 0,
                samples = 0;
        for (int y = Math.max(0, top); y <= Math.min(h - 1, bottom); y++) {
            boolean dark = false;
            for (int dx = -1; dx <= 1; dx++)
                if (x + dx >= 0 && x + dx < w && (gray[y * w + x + dx] & 255) < 150) dark = true;
            if (dark) hit++;
        }
        for (int d = Math.max(3, Math.round(gap * .3f)); d <= gap; d++)
            for (int y : new int[] {top - d, bottom + d}) {
                if (y < 0 || y >= h) continue;
                samples++;
                boolean dark = false;
                for (int dx = -1; dx <= 1; dx++)
                    if (x + dx >= 0 && x + dx < w && (gray[y * w + x + dx] & 255) < 150)
                        dark = true;
                if (dark) outside++;
            }
        return hit >= (bottom - top + 1) * .95f && outside <= samples * .15f;
    }

    /** Use thin bilateral raw rules when semantic centers drift into the spaces.
     * Require all five lines; short ledger rules and nearby beams cannot relocate a staff. */
    static float[] connectionStaffRows(
            byte[] gray, int width, int height, int x, int[] rows, float gap, float shift) {
        return connectionStaffRows(gray, width, height, x, rows, gap, shift, true);
    }

    static float[] connectionStaffRows(
            byte[] gray,
            int width,
            int height,
            int x,
            int[] rows,
            float gap,
            float shift,
            boolean sampledWidth) {
        float[] original = new float[5], refined = new float[5];
        for (int line = 0; line < 5; line++) original[line] = rows[line] + shift;
        int inner = Math.max(3, Math.round(gap * .45f));
        int outer = Math.max(inner + 3, Math.round(gap * 2f));
        if (x - outer < 0 || x + outer >= width) return null;
        for (int line = 0; line < 5; line++) {
            int top = Math.max(0, (int) Math.floor(original[line] - gap * .32f));
            int bottom = Math.min(height - 1, (int) Math.ceil(original[line] + gap * .32f));
            int first = -1, last = -1;
            for (int y = top; y <= bottom; y++) {
                int left = 0, right = 0;
                for (int d = inner; d <= outer; d++) {
                    if ((gray[y * width + x - d] & 255) < 150) left++;
                    if ((gray[y * width + x + d] & 255) < 150) right++;
                }
                if (Math.min(left, right) < (outer - inner + 1) * .8f) continue;
                if (last >= 0 && y != last + 1) return null;
                if (first < 0) first = y;
                last = y;
            }
            if (first < 0
                    || last - first + 1
                            > Math.max(2, sampledWidth ? Math.ceil(gap * .3f) : gap * .3f))
                return null;
            refined[line] = (first + last) / 2f;
            if (line > 0 && Math.abs(refined[line] - refined[line - 1] - gap) > gap * .2f)
                return null;
        }
        return refined;
    }

    /** High ledger heads still veto their own long stem, but not an unrelated bar on the next row. */
    static boolean distantHeadOnSameStem(
            byte[] labels, int width, int height, int x, int top, int bottom, float gap) {
        return distantHeadOnSameStem(labels, null, width, height, x, top, bottom, gap);
    }

    static boolean distantHeadOnSameStem(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            int x,
            int top,
            int bottom,
            float gap) {
        // A blurred semantic edge may sit three pixels from its proven raw stem.
        // Raw continuity remains mandatory before an extended head can own the column.
        int radius = gray == null ? 2 : Math.min(3, Math.max(2, Math.round(gap * .2f)));
        for (int direction : new int[] {-1, 1}) {
            int start = direction < 0 ? top : bottom;
            int misses = 0;
            for (int distance = 1;
                    distance <= gap * MAX_CONNECTED_STAFF_SEPARATION_GAPS * 2;
                    distance++) {
                int y = start + direction * distance;
                if (y < 0 || y >= height) break;
                boolean stem = false, headTouchesStem = false;
                for (int dx = -radius; dx <= radius; dx++) {
                    int xx = x + dx;
                    if (xx < 0 || xx >= width) continue;
                    byte label = labels[y * width + xx];
                    if (isVerticalInk(label) || label == NOTEHEAD || label == STAFF) stem = true;
                    headTouchesStem |= label == NOTEHEAD;
                }
                if (stem) misses = 0;
                else if (++misses > Math.max(2, gap * .28f)) break;
                if (distance < gap * 1.4f || !headTouchesStem) continue;
                if (countLabel(
                                        labels,
                                        width,
                                        height,
                                        NOTEHEAD,
                                        Math.round(x - gap * .88f),
                                        Math.round(x + gap * .88f),
                                        y - 2,
                                        y + 2)
                                >= Math.max(3, Math.round(gap * .65f))
                        && (gray == null || rawDistantStem(gray, width, height, x, start, y, gap)))
                    return true;
            }
        }
        return false;
    }

    /** A semantic bridge through paper cannot claim ownership of a separately printed barline. */
    private static boolean rawDistantStem(
            byte[] gray, int width, int height, int x, int from, int to, float gap) {
        int first = Math.min(from, to),
                last = Math.max(from, to),
                surround = Math.max(4, Math.round(gap * 2));
        if (first < 0 || last >= height) return false;
        int[] tones = new int[256], limits = new int[last - first + 1];
        for (int y = first; y <= last; y++) {
            Arrays.fill(tones, 0);
            int n = 0;
            for (int xx = Math.max(0, x - surround);
                    xx <= Math.min(width - 1, x + surround);
                    xx++) {
                tones[gray[y * width + xx] & 255]++;
                n++;
            }
            int paper = 0, seen = tones[0], target = (n * 3 + 3) / 4;
            while (seen < target && paper < 255) seen += tones[++paper];
            limits[y - first] = Math.min(RAW_BARLINE_DARK, Math.max(0, paper - 12));
        }
        // A dark staff crossing has no local paper percentile. Its antialiased shaft pixel
        // can be slightly lighter than that rule while still being continuous printed ink.
        boolean[] ruleCrossings = new boolean[limits.length];
        for (int row = first; row <= last; row++) {
            int dark = 0, samples = 0;
            for (int xx = Math.max(0, x - surround); xx <= Math.min(width - 1, x + surround); xx++) {
                samples++;
                if ((gray[row * width + xx] & 255) <= RAW_BARLINE_DARK) dark++;
            }
            ruleCrossings[row - first] = dark >= samples * .9f;
        }
        for (int row = 0; row < ruleCrossings.length; row++) {
            if (!ruleCrossings[row]) continue;
            int end = row + 1;
            while (end < ruleCrossings.length && ruleCrossings[end]) end++;
            if (end - row > Math.max(2, Math.round(gap * .2f)))
                Arrays.fill(ruleCrossings, row, end, false);
            row = end - 1;
        }
        for (int origin = Math.max(0, x - 2); origin <= Math.min(width - 1, x + 2); origin++) {
            int hits = 0, longest = 0, run = 0;
            for (int y = first; y <= last; y++) {
                int tone = gray[y * width + origin] & 255;
                if (tone <= limits[y - first]
                        || ruleCrossings[y - first] && tone <= RAW_BARLINE_DARK) {
                    hits++;
                    longest = Math.max(longest, ++run);
                } else run = 0;
            }
            int span = last - first + 1;
            if (hits >= span * .8f && longest >= span * .5f) return true;
        }
        return false;
    }

    static boolean oscillatingVerticalStroke(
            byte[] gray,
            int width,
            int height,
            int origin,
            int[] rows,
            float gap,
            float shift,
            float slope,
            int cutoffTop,
            int[] cutoffs) {
        int radius = Math.max(3, Math.round(gap * .45f)), turns = 0, direction = 0;
        double extreme = Double.NaN,
                minimum = Double.POSITIVE_INFINITY,
                maximum = Double.NEGATIVE_INFINITY;
        double excursion = Math.max(1.1, gap * .08);
        var leftEdge = new StrokeEdgeTurns();
        var rightEdge = new StrokeEdgeTurns();
        float centerY = (rows[0] + rows[4]) * .5f + shift;
        for (int y = Math.max(0, Math.round(rows[0] + shift));
                y <= Math.min(height - 1, Math.round(rows[4] + shift));
                y++) {
            boolean rule = false;
            for (int row : rows)
                if (Math.abs(y - row - shift) <= Math.max(1, gap * .18f)) rule = true;
            if (rule) continue;
            int axis = Math.round(origin - slope * (y - centerY));
            int left = axis, right = axis, cutoff = cutoffs[y - cutoffTop];
            if (axis < 0 || axis >= width || (gray[y * width + axis] & 255) > cutoff) continue;
            while (left > Math.max(0, axis - radius)
                    && (gray[y * width + left - 1] & 255) <= cutoff) left--;
            while (right < Math.min(width - 1, axis + radius)
                    && (gray[y * width + right + 1] & 255) <= cutoff) right++;
            if (left == axis - radius || right == axis + radius) continue;
            leftEdge.add(left - axis, Math.max(1, gap * .04));
            rightEdge.add(right - axis, Math.max(1, gap * .04));
            double center = (left + right) * .5 - axis;
            minimum = Math.min(minimum, center);
            maximum = Math.max(maximum, center);
            if (Double.isNaN(extreme)) {
                extreme = center;
                continue;
            }
            if (direction == 0) {
                if (Math.abs(center - extreme) >= excursion) {
                    direction = center > extreme ? 1 : -1;
                    extreme = center;
                }
            } else if (direction * (center - extreme) >= 0) extreme = center;
            else if (Math.abs(center - extreme) >= excursion) {
                turns++;
                direction = -direction;
                extreme = center;
            }
        }
        // Width flares at staff crossings can reverse both edges while the axis stays straight.
        // Repeated edge motion qualifies a wave only with an oscillating center as well.
        return turns >= 4 && maximum - minimum >= gap * .15
                || turns >= 2
                        && (leftEdge.repeated(gap, .15) && rightEdge.turns >= 4
                                || rightEdge.repeated(gap, .15) && leftEdge.turns >= 4);
    }

    static boolean hasVerticalInk(
            byte[] labels, int width, int height, int centerX, int radiusX, int top, int bottom) {
        for (int y = Math.max(0, top); y <= Math.min(height - 1, bottom); y++)
            for (int x = Math.max(0, centerX - radiusX);
                    x <= Math.min(width - 1, centerX + radiusX);
                    x++) if (isVerticalInk(labels[y * width + x])) return true;
        return false;
    }
}
