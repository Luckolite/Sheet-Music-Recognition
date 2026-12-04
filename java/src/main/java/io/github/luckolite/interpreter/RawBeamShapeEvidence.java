// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;

/** Checks raster support for beam channels, strips, and tips. */
final class RawBeamShapeEvidence {
    private RawBeamShapeEvidence() {}

    static boolean thinBeamBetween(
            byte[] gray,
            int width,
            int height,
            int left,
            int leftY,
            int right,
            int rightY,
            float headX,
            float headY,
            float gap) {
        if (gray == null || gap < 8 || right - left < gap * 2) return false;
        float slope = (rightY - leftY) / (float) (right - left);
        if (Math.abs(slope) > .6f) return false;
        int margin = Math.max(3, Math.round(gap * .3f)), core = Math.max(1, Math.round(gap * .08f));
        int search = Math.max(2, Math.round(gap * .45f)), radius = Math.round(gap);
        for (int offset = -search; offset <= search; offset++) {
            if (Math.abs(leftY + offset + slope * (headX - left) - headY) > gap * .25f) continue;
            int valid = 0, total = 0, near = 0, nearValid = 0;
            for (int x = left + margin; x <= right - margin; x++) {
                int y = Math.round(leftY + offset + slope * (x - left));
                if (x < 0 || x >= width || y - radius < 0 || y + radius >= height) return false;
                total++;
                boolean ink = true;
                for (int d = -core; d <= core; d++)
                    if ((gray[(y + d) * width + x] & 255) >= 165) ink = false;
                int top = y, bottom = y;
                while (top > y - radius && (gray[(top - 1) * width + x] & 255) < 165) top--;
                while (bottom < y + radius && (gray[(bottom + 1) * width + x] & 255) < 165)
                    bottom++;
                int span = bottom - top + 1;
                boolean thin = ink && span >= gap * .25f && span <= gap * .8f;
                if (thin) valid++;
                if (Math.abs(x - headX) <= gap * .4f) {
                    near++;
                    if (thin) nearValid++;
                }
            }
            if (total >= gap && valid >= total * .93f && near >= 3 && nearValid == near)
                return true;
        }
        return false;
    }

    static boolean compactInnerBeamChannel(
            byte[] gray, int w, int h, int[] a, int[] b, float gap) {
        if (gray == null
                || w <= 0
                || h <= 0
                || gray.length != (long) w * h
                || a == null
                || b == null
                || a.length != 3
                || b.length != 3
                || a[2] != -1
                || b[2] != -1
                || !Float.isFinite(gap)
                || gap < 4
                || a[0] < 0
                || b[0] >= w) return false;
        int span = b[0] - a[0];
        if (span < gap * .95f || span > gap * 1.8f) return false;
        float slope = (b[1] - a[1]) / (float) span;
        int darkest = 255;
        for (int x = a[0] + 2; x <= b[0] - 2; x++) {
            int top = Math.round(a[1] + slope * (x - a[0]));
            for (int y = top; y <= top + Math.round(gap); y++)
                if (y >= 0 && y < h) darkest = Math.min(darkest, gray[y * w + x] & 255);
        }
        for (int offset : new int[] {45, 75}) {
            int threshold = Math.min(140, darkest + offset), run = 0, blocks = 0, longest = 0;
            boolean firstClear = false, lastClear = false;
            float priorUpper = Float.NaN, priorLower = Float.NaN;
            for (int x = a[0] + 2; x <= b[0] - 2; x++) {
                int top = Math.round(a[1] + slope * (x - a[0]) - gap * .2f),
                        bottom = Math.round(a[1] + slope * (x - a[0]) + gap * 1.2f);
                if (top < 0 || bottom >= h) return false;
                List<int[]> cores = new ArrayList<>();
                int begin = -1;
                for (int y = top; y <= bottom + 1; y++) {
                    boolean ink = y <= bottom && (gray[y * w + x] & 255) < threshold;
                    if (ink && begin < 0) begin = y;
                    if (!ink && begin >= 0) {
                        if (y - begin >= gap * .18f) cores.add(new int[] {begin, y - 1});
                        begin = -1;
                    }
                }
                boolean good = cores.size() == 2;
                float upper = 0, lower = 0;
                if (good) {
                    var u = cores.get(0);
                    var l = cores.get(1);
                    int uh = u[1] - u[0] + 1, lh = l[1] - l[0] + 1, white = l[0] - u[1] - 1;
                    upper = (u[0] + u[1]) * .5f;
                    lower = (l[0] + l[1]) * .5f;
                    good =
                            uh >= gap * .18f
                                    && uh <= gap * .5f
                                    && lh >= gap * .18f
                                    && lh <= gap * .5f
                                    && white >= 1
                                    && white <= gap * .35f;
                }
                if (good) {
                    if (run > 0
                            && (Math.abs(upper - priorUpper - slope) > 1
                                    || Math.abs(lower - priorLower - slope) > 1)) run = 0;
                    if (run == 0) blocks++;
                    run++;
                    longest = Math.max(longest, run);
                    priorUpper = upper;
                    priorLower = lower;
                } else run = 0;
                if (x == a[0] + 2) firstClear = good;
                if (x == b[0] - 2) lastClear = good;
            }
            if (blocks == 1
                    && longest >= Math.max(3, Math.round(gap * .25f))
                    && (firstClear || lastClear)) return true;
        }
        return false;
    }

    static boolean narrowParallelBeamInk(
            byte[] gray,
            int width,
            int height,
            int[] left,
            int[] right,
            float cx,
            float cy,
            float gap) {
        int span = right[0] - left[0];
        if (left[2] != right[2] || span < gap * 1.2f || span > gap * 2.1f) return false;
        float slope = (right[1] - left[1]) / (float) span;
        if (Math.abs(slope) > 1.1f) return false;
        int first = left[0] + Math.max(2, Math.round(gap * .2f));
        int last = right[0] - Math.max(2, Math.round(gap * .2f));
        int valid = 0, total = 0;
        for (int x = first; x <= last; x++) {
            int predicted = Math.round(cy + slope * (x - cx));
            int radius = Math.round(gap * 1.3f), start = -1, previousEnd = -1, previousSize = 0;
            boolean paired = false, owns = false;
            if (x < 0 || x >= width || predicted - radius < 0 || predicted + radius >= height)
                return false;
            for (int y = predicted - radius; y <= predicted + radius + 1; y++) {
                boolean ink = y <= predicted + radius && (gray[y * width + x] & 255) < 165;
                if (ink) {
                    if (start < 0) start = y;
                } else if (start >= 0) {
                    int size = y - start;
                    if (size >= gap * .3f && size <= gap * .8f) {
                        if (Math.abs((start + y - 1) * .5f - predicted) <= gap * .35f) owns = true;
                        if (previousSize >= gap * .3f
                                && previousSize <= gap * .8f
                                && start - previousEnd - 1 >= 1
                                && start - previousEnd - 1 <= gap * .65f) paired = true;
                    }
                    previousSize = size;
                    previousEnd = y - 1;
                    start = -1;
                }
            }
            total++;
            if (paired && owns) valid++;
        }
        return total >= gap * .7f && valid >= total * .65f;
    }

    static boolean mergedBeamStrip(
            byte[] gray, int width, int height, float centerX, float centerY, float gap) {
        if (gray == null || gap < 8) return false;
        int cy = Math.round(centerY), radius = Math.round(gap * 1.8f);
        if (cy - radius < 0 || cy + radius >= height) return false;
        for (int direction : new int[] {-1, 1}) {
            int valid = 0, total = 0;
            List<Integer> tops = new ArrayList<>(), bottoms = new ArrayList<>();
            for (int dx = 0; dx <= Math.round(gap * 3); dx++) {
                int x = Math.round(centerX) + direction * dx;
                if (x < 0 || x >= width) break;
                total++;
                if ((gray[cy * width + x] & 255) >= 165) continue;
                int top = cy, bottom = cy;
                while (top > cy - radius && (gray[(top - 1) * width + x] & 255) < 165) top--;
                while (bottom < cy + radius && (gray[(bottom + 1) * width + x] & 255) < 165)
                    bottom++;
                int span = bottom - top + 1;
                if (span < gap * .85f || span > gap * 1.8f) continue;
                valid++;
                tops.add(top);
                bottoms.add(bottom);
            }
            if (total < Math.round(gap * 3) || valid < total * .9f) continue;
            var sortedTops = new ArrayList<>(tops);
            var sortedBottoms = new ArrayList<>(bottoms);
            sortedTops.sort(Integer::compare);
            sortedBottoms.sort(Integer::compare);
            int a = sortedTops.get(tops.size() / 2),
                    b = sortedBottoms.get(bottoms.size() / 2),
                    aligned = 0;
            for (int i = 0; i < tops.size(); i++)
                if (Math.abs(tops.get(i) - a) <= gap * .15f
                        && Math.abs(bottoms.get(i) - b) <= gap * .15f) aligned++;
            if (aligned >= valid * .9f) return true;
        }
        return false;
    }

    /** A beam has an extended straight core and no rounded head bulge at its tip. */
    static boolean narrowBeamTip(
            byte[] gray, int width, int height, float stemX, float centerY, float gap) {
        if (gray == null || gap < 8) return false;
        int threshold =
                BeamInkThreshold.at(
                        gray,
                        width,
                        height,
                        Math.round(stemX),
                        Math.round(centerY - gap),
                        Math.round(centerY + gap),
                        gap);
        int core = Math.max(1, Math.round(gap * .07f));
        int flank = Math.max(core + 2, Math.round(gap * .45f));
        int first = Math.max(3, Math.round(gap * .35f)), last = Math.round(gap * 2.2f);
        int search = Math.max(2, Math.round(gap * .3f));
        for (int side : new int[] {-1, 1})
            for (int offset = -search; offset <= search; offset++) {
                float origin = centerY + offset;
                for (int angle = -12; angle <= 12; angle++) {
                    float slope = angle * .05f;
                    int supported = 0, total = 0, tip = 0, tipTotal = 0;
                    for (int distance = first; distance <= last; distance++) {
                        int x = Math.round(stemX) + side * distance,
                                y = Math.round(origin + slope * distance);
                        if (x < 0 || x >= width || y - flank < 0 || y + flank >= height) break;
                        boolean ink = true;
                        for (int dy = -core; dy <= core; dy++)
                            if ((gray[(y + dy) * width + x] & 255) >= threshold) ink = false;
                        boolean thin =
                                ParallelBeamTip.clearOrRule(
                                                gray, width, height, x, y - flank, gap, threshold)
                                        && ParallelBeamTip.clearOrRule(
                                                gray, width, height, x, y + flank, gap, threshold);
                        total++;
                        if (ink && thin) supported++;
                        if (distance <= gap * .85f) {
                            tipTotal++;
                            if (ink && thin) tip++;
                        }
                    }
                    if (total == last - first + 1
                            && supported >= total * .88f
                            && tipTotal >= 3
                            && tip >= tipTotal * .85f
                            && !beamTipBulges(
                                    gray, width, height, stemX, origin, side, slope, gap,
                                    threshold)) return true;
                }
            }
        return false;
    }

    private static boolean beamTipBulges(
            byte[] gray,
            int width,
            int height,
            float x,
            float y,
            int side,
            float slope,
            float gap,
            int threshold) {
        var far = new ArrayList<Integer>();
        int near = 0;
        for (int d = Math.round(gap * .35f); d <= Math.round(gap * 2.2f); d++) {
            int xx = Math.round(x) + side * d, cy = Math.round(y + slope * d);
            if (xx < 0
                    || xx >= width
                    || cy < 0
                    || cy >= height
                    || (gray[cy * width + xx] & 255) >= threshold) continue;
            int a = cy, b = cy;
            while (a > 0 && (gray[(a - 1) * width + xx] & 255) < threshold) a--;
            while (b + 1 < height && (gray[(b + 1) * width + xx] & 255) < threshold) b++;
            int span = b - a + 1;
            if (d <= gap * .9f) near = Math.max(near, span);
            else if (span <= gap * 1.2f) far.add(span);
        }
        if (far.size() < gap * .5f) return true;
        far.sort(Integer::compare);
        return near > far.get(far.size() / 2) + Math.max(2, Math.round(gap * .18f));
    }

    static boolean fullSingleBeamSymbolBand(
            byte[] labels, byte[] gray, int width, int height, int[] a, int[] b, float gap) {
        int[] left = a[0] < b[0] ? a : b;
        int[] right = left == a ? b : a;
        int inset = Math.max(1, Math.round(gap * .13f)) * a[2];
        int margin = Math.max(3, Math.round(gap * .3f));
        for (int x = left[0] + margin; x <= right[0] - margin; x++) {
            float t = (x - left[0]) / (float) (right[0] - left[0]);
            int center = Math.round(left[1] + t * (right[1] - left[1])) - inset;
            if (!darkSymbolBand(labels, gray, width, height, x, center, gap)) return false;
        }
        return true;
    }

    static boolean darkSymbolBand(
            byte[] labels, byte[] gray, int width, int height, int x, int center, float gap) {
        int reach = Math.max(2, Math.round(gap * .38f));
        if (x < 0 || x >= width || center - reach < 0 || center + reach >= height) return false;
        int minimum = Math.max(3, (int) Math.ceil(gap * .24f)), run = 0;
        for (int y = center - reach; y <= center + reach; y++) {
            int at = y * width + x;
            if (labels[at] == OmrMeasurePostProcessor.SYMBOL && (gray[at] & 255) < 165) {
                if (++run >= minimum) return true;
            } else run = 0;
        }
        return false;
    }

    static boolean completeSlopedBeam(
            byte[] gray, int width, int height, int[] own, int[] other, float gap) {
        int[] left = own[0] < other[0] ? own : other;
        int[] right = left == own ? other : own;
        if (left[0] == right[0]) return false;
        float slope = (right[1] - left[1]) / (float) (right[0] - left[0]);
        if (Math.abs(slope) < .16f || Math.abs(slope) > .45f) return false;
        int inside = Math.round(gap * .25f);
        int core = Math.max(2, Math.round(gap * .18f));
        boolean complete = true;
        for (int x = left[0]; x <= right[0] && complete; x++) {
            int y = Math.round(left[1] + slope * (x - left[0])) - own[2] * inside;
            if (y - core < 0 || y + core >= height) {
                complete = false;
                break;
            }
            for (int dy = -core; dy <= core; dy++)
                if ((gray[(y + dy) * width + x] & 255) >= 165) complete = false;
        }
        return complete;
    }
}
