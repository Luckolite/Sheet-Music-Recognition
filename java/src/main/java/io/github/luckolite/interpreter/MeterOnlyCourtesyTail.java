// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;

/** A terminal stacked meter owns no played ink beyond its preceding full staff barline. */
final class MeterOnlyCourtesyTail {
    /** Require two aligned printed numeral bands and a barline on the owning staff. */
    static boolean matchesStackedSymbols(
            byte[] labels, byte[] gray, int width, int height,
            int left, int right, int top, int bottom, float gap) {
        return matchesStackedSymbols(labels, gray, width, height, left, right, top, bottom, gap, false);
    }

    static boolean matchesStackedSymbols(
            byte[] labels, byte[] gray, int width, int height,
            int left, int right, int top, int bottom, float gap, boolean compoundPreview) {
        return matchesStackedSymbols(labels, gray, width, height, left, right, top, bottom,
                gap, compoundPreview, null);
    }

    static boolean matchesStackedSymbols(
            byte[] labels, byte[] gray, int width, int height,
            int left, int right, int top, int bottom, float gap, boolean compoundPreview,
            MeterChangeDetector.Crop confirmed) {
        if (top < 0 || bottom >= height || gap < 6f || right - left > gap * 9f) return false;
        int firstRail = Math.max(0, Math.round(left - gap));
        int lastRail = Math.min(right, Math.round(left + gap * .55f));
        float minimumDark = (bottom - top + 1) * .90f;
        int rail = -1;
        for (int x = lastRail; x >= firstRail; x--) {
            if (denseRail(gray, width, x, top, bottom, 180, minimumDark)) {
                rail = x;
                break;
            }
        }
        if (rail < 0) {
            for (int x = lastRail; x >= firstRail; x--) {
                if (OmrMeasurePostProcessor.verticalRuleAt(gray, width, x, top, bottom, gap)) {
                    rail = x;
                    break;
                }
            }
        }
        if (rail < 0) return false;
        // The rightmost rail also handles the last stroke of a double barline.
        int start = rail + Math.max(2, Math.round(gap * .21f));
        int[] count = new int[2], sumX = new int[2], first = {right, right}, last = {start, start};
        for (int y = top; y <= bottom; y++) {
            float row = (y - top) / gap;
            if (Math.abs(row - Math.round(row)) < .30f) continue;
            int half = row < 2 ? 0 : 1;
            for (int x = start; x <= right; x++) {
                int pixel = y * width + x;
                if (labels[pixel] != OmrMeasurePostProcessor.SYMBOL
                        || (gray[pixel] & 255) >= 165) continue;
                count[half]++;
                sumX[half] += x - start;
                first[half] = Math.min(first[half], x);
                last[half] = Math.max(last[half], x);
            }
        }
        if (Math.min(count[0], count[1]) < gap * gap * .32f
                || Math.abs(sumX[0] / (float) count[0] - sumX[1] / (float) count[1]) > gap * .80f
                || Math.min(last[0], last[1]) - Math.max(first[0], first[1]) < gap * .40f
                || Math.max(last[0], last[1]) - Math.min(first[0], first[1]) > gap * 4.25f) {
            return false;
        }
        int before = Math.max(start, Math.min(first[0], first[1]) - Math.round(gap * 1.15f));
        int after = Math.min(right, Math.max(last[0], last[1]) + Math.round(gap * .55f));
        int scanTop = Math.max(0, Math.round(top - gap * 1.45f));
        int scanBottom = Math.min(height - 1, Math.round(bottom + gap * 1.45f));
        // Keep ambiguous tails when noteheads or other substantial ink remain outside the digits.
        var rim = compoundPreview
                ? CourtesyFigureEightRim.capture(labels, gray, width, height,
                        before, Math.min(right, after), gap, scanTop, scanBottom, true)
                : null;
        int noise = 0, glyphFragments = 0;
        int keyEnd = Math.max(first[0], first[1]);
        for (int y = scanTop; y <= scanBottom; y++) {
            int rowOffset = y * width;
            boolean nearDigits = y >= top - gap * .25f && y <= bottom + gap * .25f;
            float staffRow = (y - top) / gap;
            boolean nearStaffLine = staffRow >= -.25f && staffRow <= 4.25f
                    && Math.abs(staffRow - Math.round(staffRow)) <= .28f;
            for (int x = start; x <= right; x++) {
                if ((gray[rowOffset + x] & 255) >= 180) continue;
                byte label = labels[rowOffset + x];
                if (label == OmrMeasurePostProcessor.STAFF
                        || label == OmrMeasurePostProcessor.CLEF_OR_KEY && x < keyEnd
                        || (label == OmrMeasurePostProcessor.SYMBOL
                                || label == OmrMeasurePostProcessor.CLEF_OR_KEY)
                                && x >= before && x <= after
                                && nearDigits)
                    continue;
                if (nearStaffLine && label != OmrMeasurePostProcessor.NOTEHEAD) continue;
                if (label == OmrMeasurePostProcessor.NOTEHEAD
                        && (rim != null && rim.owns(x, y)
                                || confirmed != null
                                        && x >= confirmed.left() && x < confirmed.right()
                                        && y >= top + gap * 2 && y < confirmed.bottom()))
                    continue;
                if (label == OmrMeasurePostProcessor.NOTEHEAD && x >= before && x <= after
                        && y >= top && y <= bottom && ++glyphFragments <= gap * gap * .14f)
                    continue;
                if (label != OmrMeasurePostProcessor.NOTEHEAD && nearbyOwner(
                        labels, width, height, x, y, keyEnd, before, after)) continue;
                if (compoundPreview && label != OmrMeasurePostProcessor.NOTEHEAD
                        && x >= before && x <= after && y >= top && y <= bottom
                        && nearbyOwner(labels, width, height, x, y, keyEnd,
                                before, after, 2)) continue;
                if (label != OmrMeasurePostProcessor.NOTEHEAD && ++noise < gap * gap * .11f)
                    continue;
                return false;
            }
        }
        return true;
    }

    private static boolean denseRail(
            byte[] gray, int width, int x, int top, int bottom, int inkThreshold, float minimumDark) {
        int dark = 0;
        for (int y = top; y <= bottom; y++) {
            if ((gray[y * width + x] & 255) < inkThreshold) dark++;
            if (dark + (bottom - y) < minimumDark) return false;
        }
        return dark >= minimumDark;
    }

    private static boolean nearbyOwner(
            byte[] labels, int width, int height, int x, int y, int keyEnd, int before, int after) {
        return nearbyOwner(labels, width, height, x, y, keyEnd, before, after, 1);
    }

    private static boolean nearbyOwner(
            byte[] labels, int width, int height, int x, int y, int keyEnd, int before,
            int after, int radius) {
        for (int yy = Math.max(0, y - radius); yy <= Math.min(height - 1, y + radius); yy++)
            for (int xx = Math.max(0, x - radius); xx <= Math.min(width - 1, x + radius); xx++) {
                byte label = labels[yy * width + xx];
                if (label == OmrMeasurePostProcessor.STAFF
                        || label == OmrMeasurePostProcessor.CLEF_OR_KEY && xx < keyEnd
                        || label == OmrMeasurePostProcessor.SYMBOL && xx >= before && xx <= after)
                    return true;
            }
        return false;
    }

    static boolean matches(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            int left,
            int right,
            int top,
            int bottom,
            float gap,
            int headTop,
            int headBottom) {
        if (gray == null
                || labels == null
                || gray.length != (long) width * height
                || labels.length != gray.length
                || gap < 6
                || !Float.isFinite(gap)
                || right - left < gap
                || right - left > gap * 6) return false;
        if (top < 0 || bottom >= height || left < 0 || right >= width) return false;
        boolean foundBand = false, previous = false;
        float minimumDark = (bottom - top + 1) * .94f;
        int lastColumn = Math.min(width - 1, Math.round(left + gap * .3f));
        for (int x = Math.max(0, Math.round(left - gap * 1.3f)); x <= lastColumn; x++) {
            boolean bar = denseRail(gray, width, x, top, bottom, 165, minimumDark);
            if (bar && !previous) {
                if (foundBand) return false;
                foundBand = true;
            }
            previous = bar;
        }
        if (!foundBand) return false;
        var numeralHeads = CourtesyFigureEightRim.capture(labels, gray, width, height,
                left, right, gap, headTop, headBottom);
        int unowned = 0;
        for (int y = Math.max(0, headTop); y <= Math.min(height - 1, headBottom); y++)
            for (int x = left; x < width; x++) {
                if (labels[y * width + x] == 2 && !numeralHeads.owns(x, y)) return false;
                if (x < left + gap * .3f || (gray[y * width + x] & 255) >= 180) continue;
                boolean owned = false;
                for (int yy = Math.max(0, y - 1); yy <= Math.min(height - 1, y + 1) && !owned; yy++)
                    for (int xx = Math.max(0, x - 1); xx <= Math.min(width - 1, x + 1); xx++)
                        if (labels[yy * width + xx] == 3
                                || labels[yy * width + xx] == 4
                                || labels[yy * width + xx] == 5) {
                            owned = true;
                            break;
                        }
                if (!owned && ++unowned > gap * gap * .15f) return false;
            }
        int upper = Math.max(0, Math.round(top + gap * 1.65f)),
                lower = Math.min(height - 1, Math.round(bottom + gap * .2f));
        int w = right - left + 1, h = lower - upper + 1;
        if (w < 3 || h < 3) return false;
        boolean[] seen = new boolean[w * h];
        int[] queue = new int[w * h];
        var holes = new ArrayList<float[]>();
        int[] steps = {-1, 1, -w, w};
        for (int seed = 0; seed < w * h; seed++) {
            if (seen[seed] || (gray[(upper + seed / w) * width + left + seed % w] & 255) < 200)
                continue;
            int read = 0, write = 0, minX = w, maxX = -1, minY = h, maxY = -1, area = 0;
            float sx = 0, sy = 0;
            queue[write++] = seed;
            seen[seed] = true;
            while (read < write) {
                int point = queue[read++], px = point % w, py = point / w;
                area++;
                sx += px;
                sy += py;
                minX = Math.min(minX, px);
                maxX = Math.max(maxX, px);
                minY = Math.min(minY, py);
                maxY = Math.max(maxY, py);
                for (int step : steps) {
                    int next = point + step;
                    if (next < 0
                            || next >= w * h
                            || step == -1 && px == 0
                            || step == 1 && px == w - 1
                            || seen[next]
                            || (gray[(upper + next / w) * width + left + next % w] & 255) < 200)
                        continue;
                    seen[next] = true;
                    queue[write++] = next;
                }
            }
            if (minX == 0
                    || maxX == w - 1
                    || minY == 0
                    || maxY == h - 1
                    || area < gap * gap * .055f
                    || area > gap * gap * .5f
                    || maxX - minX + 1 > gap
                    || maxY - minY + 1 > gap * .8f) continue;
            holes.add(
                    new float[] {
                        left + sx / area,
                        upper + sy / area,
                        left + minX,
                        upper + minY,
                        left + maxX,
                        upper + maxY
                    });
        }
        float cx;
        if (holes.size() == 1) {
            var a = holes.get(0);
            if (!OmrMeasurePostProcessor.completeFourCounter(
                    gray, width, height, (int) a[2], (int) a[3], (int) a[4], (int) a[5], top, gap))
                return false;
            cx = a[0];
        } else {
            if (holes.size() != 2) return false;
            var a = holes.get(0);
            var b = holes.get(1);
            float dy = Math.abs(a[1] - b[1]);
            cx = (a[0] + b[0]) * .5f;
            if (Math.abs(a[0] - b[0]) > gap * .3f || dy < gap * .55f || dy > gap * 1.3f)
                return false;
        }
        int first = 0, second = 0;
        for (int y = top; y < top + gap * 1.65f; y++) {
            float rail = (y - top) / gap;
            if (Math.abs(rail - Math.round(rail)) < .14f) continue;
            for (int x = Math.max(left, Math.round(cx - gap * 1.4f));
                    x <= Math.min(right, Math.round(cx + gap * 1.4f));
                    x++)
                if ((gray[y * width + x] & 255) < 165 && labels[y * width + x] == 5) {
                    if (y < top + gap * .85f) first++;
                    else second++;
                }
        }
        return first >= gap * gap * .2f
                && second >= gap * gap * .2f
                && first + second >= gap * gap * .7f;
    }
}
