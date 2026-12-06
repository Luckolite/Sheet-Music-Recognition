// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.BitSet;
import io.github.luckolite.interpreter.OmrMeasurePostProcessor.GrandBarWork;
import static io.github.luckolite.interpreter.OmrMeasurePostProcessor.NOTEHEAD;

/** Checks whether printed ink supports a grand-staff barline independently of nearby noteheads. */
final class GrandStaffBarlineInk {
    private GrandStaffBarlineInk() {}

    /** A thin common bar crosses an outer lower rule that stops at the bar's outer side. */
    static boolean closesLowerTopRule(byte[] gray, byte[] raw, int width, int height,
            int minX, int maxX, float centerY, float closing, float gap) {
        if (raw == null || raw.length != gray.length) return false;
        int reach = Math.round(gap * 2.4f), inset = Math.round(gap * .72f);
        int outside = Math.round(gap * .55f), margin = Math.round(gap * .37f);
        int y = Math.round(centerY);
        if (y - reach - 3 < 0 || y + reach + 3 >= height) return false;
        for (int x = minX + 2; x <= maxX - 2; x++) {
            if (x - reach < 0 || x + outside >= width || Math.abs(x - closing) > gap * .24f
                    || x - minX > gap * .50f || maxX - x > gap * .50f) continue;
            for (int row = y - 3; row <= y + 1; row++)
                if (closesLowerTopRule(gray, width, x, row, reach, inset, margin, outside)
                        && closesLowerTopRule(raw, width, x, row, reach, inset, margin, outside)) return true;
        }
        return false;
    }

    private static boolean closesLowerTopRule(byte[] ink, int width, int x, int y,
            int reach, int inset, int margin, int outside) {
        for (int direction : new int[] {-1, 1}) {
            int axis = 0;
            for (int offset = inset; offset <= reach; offset++)
                if ((ink[(y + direction * offset) * width + x] & 255) < 170) axis++;
            if (axis < (reach - inset + 1) * .90f) return false;
        }
        int incoming = 0;
        for (int column = x - reach; column <= x - inset; column++)
            if (ruleInkNear(ink, width, column, y)) incoming++;
        if (incoming < (reach - inset + 1) * .85f) return false;
        for (int column = x + margin; column <= x + outside; column++)
            if (ruleInkNear(ink, width, column, y)) return false;
        return true;
    }

    private static boolean ruleInkNear(byte[] ink, int width, int column, int y) {
        return (ink[(y - 1) * width + column] & 255) < 158
                || (ink[y * width + column] & 255) < 158
                || (ink[(y + 1) * width + column] & 255) < 158;
    }


    /** Off-rule branches cannot belong to a thin independent bar, even if the model omitted a head. */
    static boolean grandThinAxis(
            byte[] gray,
            int w,
            int bar,
            int top,
            int bottom,
            float gap,
            float[] upperRows,
            float[] lowerRows) {
        int height = gray.length / w;
        for (int side = -1; side <= 1; side += 2) {
            int y = Math.round(side < 0 ? upperRows[0] - gap * .5f : lowerRows[4] + gap * .5f);
            if (y < 0 || y >= height || (gray[y * w + bar] & 255) < 165) return false;
        }
        for (int y = top; y <= bottom; y++) {
            float nearest = Float.POSITIVE_INFINITY;
            for (int i = 0; i < 5; i++) {
                nearest = Math.min(nearest, Math.abs(y - upperRows[i]));
                nearest = Math.min(nearest, Math.abs(y - lowerRows[i]));
            }
            if (nearest <= gap * .24f) continue;
            int width = 1;
            for (int side = -1; side <= 1; side += 2)
                for (int d = 1; d <= Math.ceil(gap * .6f); d++) {
                    int xx = bar + side * d;
                    if (xx < 0 || xx >= w || (gray[y * w + xx] & 255) >= 165) break;
                    width++;
                }
            if (width > Math.max(3, Math.ceil(gap * .4f))) return false;
        }
        return true;
    }

    /** A complete independently stemmed head may touch a common bar's shoulder. Every
     * branch pixel must still belong to that head or to a complete thin vertical axis. */
    static boolean grandHeadContactAxis(
            byte[] labels,
            byte[] gray,
            int w,
            int h,
            int bar,
            int top,
            int bottom,
            float gap,
            GrandBarWork work,
            float[] upperRows,
            float[] lowerRows) {
        int left = Math.max(0, bar - Math.round(gap * 3f));
        int right = Math.min(w - 1, bar + Math.round(gap * 3f));
        int first = Math.max(0, top - Math.round(gap * 1.5f));
        int last = Math.min(h - 1, bottom + Math.round(gap * 1.5f));
        int cw = right - left + 1, radius = (int) Math.ceil(gap * .6f);
        long area = (long) cw * (last - first + 1);
        if (area > 65536
                || !work.pay(
                        area + (2L * radius + 1) * (bottom - top + 1) * 4,
                        (area + 7) / 8 + 2L * radius + 256)) return false;
        BitSet owned = new BitSet((int) area);
        if (!grandOffAxisHeads(
                labels, gray, w, h, bar, top, bottom, gap, work, upperRows, lowerRows, owned))
            return false;
        boolean[] axis = new boolean[2 * radius + 1];
        for (int d = -radius; d <= radius; d++) {
            int x = bar + d;
            if (x < 0 || x >= w) continue;
            int dark = 0, blank = 0, longest = 0;
            for (int y = top; y <= bottom; y++) {
                if ((gray[y * w + x] & 255) < 165) {
                    dark++;
                    blank = 0;
                } else longest = Math.max(longest, ++blank);
            }
            axis[d + radius] = longest <= 1 && dark >= (bottom - top + 1) * .94f;
        }
        if (!axis[radius]) return false;
        for (int side : new int[] {-1, 1}) {
            int y = Math.round(side < 0 ? upperRows[0] - gap * .5f : lowerRows[4] + gap * .5f);
            if (y < 0 || y >= h || (gray[y * w + bar] & 255) < 165) return false;
        }
        boolean usedHead = false;
        for (int y = top; y <= bottom; y++) {
            float nearest = Float.POSITIVE_INFINITY;
            for (int i = 0; i < 5; i++) {
                nearest = Math.min(nearest, Math.abs(y - upperRows[i]));
                nearest = Math.min(nearest, Math.abs(y - lowerRows[i]));
            }
            if (nearest <= gap * .24f) continue;
            int a = bar, b = bar;
            while (bar - a < radius && a > 0 && (gray[y * w + a - 1] & 255) < 165) a--;
            while (b - bar < radius && b + 1 < w && (gray[y * w + b + 1] & 255) < 165) b++;
            if (b - a + 1 <= Math.max(3, Math.ceil(gap * .4f))) continue;
            int axisWidth = 0;
            for (int x = a; x <= b; x++) {
                if (axis[x - bar + radius]) axisWidth++;
                else if (x >= left
                        && x <= right
                        && y >= first
                        && y <= last
                        && owned.get((y - first) * cw + x - left)) usedHead = true;
                else return false;
            }
            if (axisWidth > Math.max(3, Math.ceil(gap * .4f))) return false;
        }
        return usedHead;
    }

    /** No head may own the common axis. Nearby complete heads need their own separated shaft. */
    static boolean grandOffAxisHeads(
            byte[] labels,
            byte[] gray,
            int w,
            int h,
            int bar,
            int top,
            int bottom,
            float gap,
            GrandBarWork work,
            float[] upperRows,
            float[] lowerRows) {
        return grandOffAxisHeads(
                labels, gray, w, h, bar, top, bottom, gap, work, upperRows, lowerRows, null);
    }

    private static boolean grandOffAxisHeads(
            byte[] labels,
            byte[] gray,
            int w,
            int h,
            int bar,
            int top,
            int bottom,
            float gap,
            GrandBarWork work,
            float[] upperRows,
            float[] lowerRows,
            BitSet owned) {
        int l = Math.max(0, bar - Math.round(gap * 3f)),
                r = Math.min(w - 1, bar + Math.round(gap * 3f));
        int t = Math.max(0, top - Math.round(gap * 1.5f)),
                b = Math.min(h - 1, bottom + Math.round(gap * 1.5f));
        int cw = r - l + 1;
        long area = (long) cw * (b - t + 1);
        if (area > 65536 || !work.pay(area * 64 + 128, area * 5 + 128)) return false;
        int nPixels = (int) area;
        boolean[] seen = new boolean[nPixels];
        int[] queue = new int[nPixels];
        boolean nearby = false;
        for (int y = t; y <= b; y++)
            for (int x = l; x <= r; x++) {
                int seed = (y - t) * cw + x - l;
                if (seen[seed] || labels[y * w + x] != NOTEHEAD) continue;
                int read = 0, n = 1, x0 = x, x1 = x, y0 = y, y1 = y;
                long sx = 0, sy = 0;
                boolean clipped = false;
                seen[seed] = true;
                queue[0] = seed;
                while (read < n) {
                    int at = queue[read++], xx = l + at % cw, yy = t + at / cw;
                    sx += xx;
                    sy += yy;
                    x0 = Math.min(x0, xx);
                    x1 = Math.max(x1, xx);
                    y0 = Math.min(y0, yy);
                    y1 = Math.max(y1, yy);
                    for (int dy = -1; dy <= 1; dy++)
                        for (int dx = -1; dx <= 1; dx++) {
                            int nx = xx + dx, ny = yy + dy;
                            if (nx < 0
                                    || ny < 0
                                    || nx >= w
                                    || ny >= h
                                    || labels[ny * w + nx] != NOTEHEAD) continue;
                            if (nx < l || nx > r || ny < t || ny > b) {
                                clipped = true;
                                continue;
                            }
                            int k = (ny - t) * cw + nx - l;
                            if (!seen[k]) {
                                seen[k] = true;
                                queue[n++] = k;
                            }
                        }
                }
                if (n < gap * gap * .3f) continue;
                if (x0 <= bar && x1 >= bar) return false;
                if (Math.min(Math.abs(bar - x0), Math.abs(bar - x1)) > gap * .9f) continue;
                nearby = true;
                float cx = sx / (float) n, cy = sy / (float) n;
                boolean right = bar > cx;
                if (clipped
                        || (right ? bar - x1 : x0 - bar) < 2
                                && (owned == null || y0 <= top || y1 >= bottom)
                        || x1 - x0 + 1 < gap * .95f
                        || x1 - x0 + 1 > gap * 2.2f
                        || y1 - y0 + 1 < gap * .7f
                        || y1 - y0 + 1 > gap * 1.5f
                        || !work.pay(
                                16L
                                                * (2 * (long) Math.ceil(gap) + 1)
                                                * (2 * (long) Math.ceil(gap) + 1)
                                        + 16L
                                                * ((long) Math.ceil(gap * 1.5f) + 2)
                                                * ((long) Math.ceil(gap * 3) + 20)
                                        + 160L * ((long) Math.ceil(gap * 3) + 2),
                                0)
                        || !(grandBodyPaper(
                                        labels, gray, w, h, bar, x0, x1, y0, y1, top, bottom, gap,
                                        upperRows, lowerRows)
                                || owned != null && y0 > top && y1 < bottom)
                        || !FilledSparseBeamHead.matches(gray, w, h, cx, cy, gap)
                        || !(grandOwnSeparatedShaft(gray, w, h, cx, cy, x0, gap, true, bar)
                                || grandOwnSeparatedShaft(gray, w, h, cx, cy, x1, gap, false, bar)))
                    return false;
                if (owned != null) for (int i = 0; i < n; i++) owned.set(queue[i]);
            }
        return nearby;
    }

    private static boolean grandBodyPaper(
            byte[] labels,
            byte[] gray,
            int w,
            int h,
            int bar,
            int x0,
            int x1,
            int y0,
            int y1,
            int top,
            int bottom,
            float gap,
            float[] upperRows,
            float[] lowerRows) {
        boolean observed = false;
        for (int y = y0; y <= y1; y++) {
            float nearest = Float.POSITIVE_INFINITY;
            for (int i = 0; i < 5; i++) {
                nearest = Math.min(nearest, Math.abs(y - upperRows[i]));
                nearest = Math.min(nearest, Math.abs(y - lowerRows[i]));
            }
            if (nearest <= gap * .22f) continue;
            int a = (x0 + x1) / 2, b = bar - 1, n = 0;
            for (int x = x0; x <= x1; x++) if (labels[y * w + x] == NOTEHEAD) n++;
            if (n < gap * .45f) continue;
            if (bar < x0) {
                a = bar + 1;
                b = (x0 + x1) / 2;
            }
            boolean paper = false;
            for (int x = a; x <= b; x++) paper |= (gray[y * w + x] & 255) >= 165;
            if (!paper) return false;
            observed = true;
        }
        return observed;
    }

    private static boolean grandOwnSeparatedShaft(
            byte[] gray,
            int w,
            int h,
            float cx,
            float cy,
            int edge,
            float gap,
            boolean down,
            int bar) {
        int from = Math.round(cy), to = Math.round(cy + (down ? 1 : -1) * gap * 2.5f);
        if (Math.min(from, to) < 0 || Math.max(from, to) >= h) return false;
        for (int x = Math.max(0, edge - 2); x <= Math.min(w - 1, edge + 2); x++) {
            if (Math.abs(x - bar) < gap * .5f) continue;
            int hit = 0, white = 0, maxWhite = 0, total = 0;
            for (int y = Math.min(from, to); y <= Math.max(from, to); y++) {
                total++;
                if ((gray[y * w + x] & 255) < 165) {
                    hit++;
                    white = 0;
                } else maxWhite = Math.max(maxWhite, ++white);
            }
            if (hit >= total * .9f && maxWhite <= 1) return true;
        }
        return false;
    }
}
