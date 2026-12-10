// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static io.github.luckolite.interpreter.OmrMeasurePostProcessor.MAX_HEAD_LEDGER_GAPS;
import static io.github.luckolite.interpreter.OmrMeasurePostProcessor.NOTEHEAD;
import static io.github.luckolite.interpreter.OmrMeasurePostProcessor.findBoundaries;
import static io.github.luckolite.interpreter.OmrMeasurePostProcessor.thinHorizontalInk;

/** Follows printed staff rules and admits supported notes beyond the initial staff bounds. */
final class StaffEndpointInk {
    private StaffEndpointInk() {}

    static int[] rawStaffColumns(
            byte[] gray, int width, int height, int[] rows, float gap) {
        return rawStaffColumns(gray, width, height, rows, gap, 0f);
    }

    static int[] rawStaffColumns(
            byte[] gray, int width, int height, int[] rows, float gap, float slope) {
        return rawStaffColumns(gray, width, height, rows, gap, slope, null);
    }

    static int[] rawStaffColumns(
            byte[] gray,
            int width,
            int height,
            int[] rows,
            float gap,
            float slope,
            StaffPitchTrack track) {
        int[] columns = new int[width];
        int radius = Math.max(2, Math.round(gap * .30f));
        for (int x = 0; x < width; x++) {
            float[] physical = track == null ? null : track.at(x);
            for (int line = 0; line < 5; line++) {
                int printedRow =
                        physical == null
                                ? Math.round(rows[line] + slope * (x - width * .5f))
                                : Math.round(physical[0] - (4 - line) * physical[1]);
                if (thinHorizontalInk(gray, width, height, x, printedRow, radius, gap))
                    columns[x]++;
            }
        }
        return columns;
    }

    /** Recover a trimmed ending only when it excludes an actual detected head.
     * A decorative or courtesy-only tail must not create another timed measure. */
    static boolean clippedClosingHead(
            byte[] labels,
            int width,
            int height,
            int right,
            int end,
            int[] rows,
            float gap,
            float slope) {
        if (end <= right) return false;
        int left = Math.max(0, Math.round(right - gap * 2f));
        int shift = Math.round(slope * ((right + end) * .5f - width * .5f));
        int top = Math.max(0, Math.round(rows[0] + shift - gap * MAX_HEAD_LEDGER_GAPS));
        int bottom = Math.min(height - 1, Math.round(rows[4] + shift + gap * MAX_HEAD_LEDGER_GAPS));
        int w = end - left + 1, h = bottom - top + 1;
        if (w <= 0 || h <= 0) return false;
        boolean[] seen = new boolean[w * h];
        int[] queue = new int[w * h];
        for (int i = 0; i < seen.length; i++) {
            if (seen[i] || labels[(top + i / w) * width + left + i % w] != NOTEHEAD) continue;
            int read = 0, size = 1, minX = w, maxX = 0, minY = h, maxY = 0;
            long sumX = 0;
            seen[i] = true;
            queue[0] = i;
            while (read < size) {
                int at = queue[read++], x = at % w, y = at / w;
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
                sumX += x;
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = x + dx, ny = y + dy;
                        if (nx < 0 || nx >= w || ny < 0 || ny >= h) continue;
                        int next = ny * w + nx;
                        if (!seen[next] && labels[(top + ny) * width + left + nx] == NOTEHEAD) {
                            seen[next] = true;
                            queue[size++] = next;
                        }
                    }
            }
            float center = left + sumX / (float) size;
            int headWidth = maxX - minX + 1, headHeight = maxY - minY + 1;
            int inset = Math.max(1, Math.round(gap * .12f));
            if (size >= gap * gap * .14f
                    && headWidth >= gap * .35f
                    && headWidth <= gap * 2.5f
                    && headHeight >= gap * .25f
                    && headHeight <= gap * 1.6f
                    && left + maxX > right - inset
                    && center <= end - inset) return true;
        }
        return false;
    }

    static int contrastedClosingExtent(
            byte[] gray,
            int width,
            int height,
            int right,
            int[] rows,
            float gap,
            float slope,
            StaffPitchTrack track) {
        int last = right, missing = 0;
        int radius = Math.max(2, Math.round(gap * .30f)),
                flank = Math.max(2, Math.round(gap * .32f));
        for (int x = right + 1; x < width; x++) {
            int matched = 0;
            float[] frame = track == null ? null : track.at(x);
            for (int line = 0; line < 5; line++) {
                int row =
                        frame == null
                                ? Math.round(rows[line] + slope * (x - width * .5f))
                                : Math.round(frame[0] - (4 - line) * frame[1]);
                for (int y = Math.max(flank, row - radius);
                        y <= Math.min(height - flank - 1, row + radius);
                        y++) {
                    int ink = gray[y * width + x] & 255;
                    if (ink <= 225
                            && (gray[(y - flank) * width + x] & 255) >= ink + 20
                            && (gray[(y + flank) * width + x] & 255) >= ink + 20) {
                        matched++;
                        break;
                    }
                }
            }
            if (matched >= 4) {
                last = x;
                missing = 0;
            } else if (++missing > Math.max(2, Math.round(gap))) break;
        }
        return last;
    }

    /** Follow at least four printed rules, bridging short ink interruptions. */
    static int continuousPrintedRight(int[] columns, int right, float gap) {
        int last = right, missing = 0;
        for (int x = right + 1; x < columns.length; x++) {
            if (columns[x] >= 4) {
                last = x;
                missing = 0;
            } else if (++missing > Math.max(2, Math.round(gap))) break;
        }
        return last;
    }

    static int percentileColumn(int[] counts, int total, float percentile) {
        if (total <= 0) return percentile < 0.5f ? 0 : Math.max(0, counts.length - 1);
        int target = Math.max(1, Math.round(total * percentile)), accumulated = 0;
        for (int x = 0; x < counts.length; x++) {
            accumulated += counts[x];
            if (accumulated >= target) return x;
        }
        return counts.length - 1;
    }

    static boolean continuousStaffExtension(int[] columns, int left, int right) {
        int supported = 0;
        for (int x = left; x <= right; x++) if (columns[x] >= 4) supported++;
        return supported >= (right - left + 1) * .90f;
    }

    /** Recheck an existing closing edge with ordinary bar and attached-head guards. */
    static boolean verifiedClosingBoundary(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            int edge,
            int[] rows,
            float gap,
            float slope,
            StaffPitchTrack track) {
        if (labels == null
                || gray == null
                || width < 1
                || height < 1
                || labels.length != (long) width * height
                || gray.length != labels.length
                || rows == null
                || rows.length != 5
                || !Float.isFinite(gap)
                || gap < 6
                || !Float.isFinite(slope)
                || edge < gap * 4
                || edge + gap * 4 >= width) return false;
        // A nearby false candidate can suppress a real closing bar through minimum
        // measure width. Center this independent check on the previously proved edge.
        var boundaries =
                findBoundaries(
                        labels,
                        gray,
                        width,
                        height,
                        rows,
                        gap,
                        Math.round(edge - gap * 4),
                        Math.round(edge + gap * 4),
                        slope,
                        track);
        for (int i = 1; i + 1 < boundaries.size(); i++)
            if (Math.abs(boundaries.get(i) - edge) <= 2) return true;
        return false;
    }

    static float[] localRules(
            byte[] gray, int width, int height, float x, float floor, float gap, int threshold) {
        int center = Math.round(x);
        int halfWidth = Math.round(gap * 2.7f);
        int flank = Math.round(gap * .27f);
        int range = Math.round(gap * .32f);
        int left = Math.max(0, center - halfWidth);
        int right = Math.min(width - 1, center + halfWidth);
        int[] rows = new int[5];
        for (int level = 0; level < 5; level++) {
            int expected = Math.round(floor - level * gap);
            int best = 0;
            for (int y = Math.max(0, expected - range); y <= Math.min(height - 1, expected + range); y++) {
                int hits = 0;
                int row = y * width;
                int above = y - flank, below = y + flank;
                boolean hasAbove = above >= 0 && above < height;
                boolean hasBelow = below >= 0 && below < height;
                int aboveRow = above * width, belowRow = below * width;
                for (int column = left; column <= right; column++) {
                    if ((gray[row + column] & 255) < threshold
                            && (!hasAbove || (gray[aboveRow + column] & 255) >= threshold)
                            && (!hasBelow || (gray[belowRow + column] & 255) >= threshold)) hits++;
                }
                if (hits > best) {
                    best = hits;
                    rows[level] = y;
                }
            }
            if (best < halfWidth * .53f) return null;
            if (level > 0 && Math.abs(rows[level - 1] - rows[level] - gap) > gap * .3f) return null;
        }
        float measuredGap = (rows[0] - rows[4]) / 4f;
        if (measuredGap < gap * .85f || measuredGap > gap * 1.15f) return null;
        return new float[]{rows[0], measuredGap};
    }

}
