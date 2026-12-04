// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/**
 * An octave-clef 8 has two enclosed counters; an isolated page/fingering number is not near a clef.
 */
final class OctaveClefDigit {
    static boolean above(
            byte[] gray,
            int width,
            int height,
            int left,
            int top,
            int right,
            float staffTop,
            float gap) {
        return above(gray, width, height, left, top, right, staffTop, gap, false);
    }

    /** Retain the pixel-rounded boundary used by the standalone interpreter. */
    static boolean aboveAtRoundedBoundary(
            byte[] gray, int width, int height, int left, int top, int right, float staffTop, float gap) {
        return above(gray, width, height, left, top, right, staffTop, gap, true);
    }

    private static boolean above(
            byte[] gray, int width, int height, int left, int top, int right, float staffTop, float gap,
            boolean roundedBoundary) {
        if (gray == null) return false;
        int x0 = Math.max(0, left),
                x1 = Math.min(width - 1, right),
                y0 = Math.max(0, Math.round(top - gap * 1.8f));
        int y1 = Math.min(height - 1, Math.round(staffTop - gap * .45f));
        if (y1 <= y0) return false;
        int w = x1 - x0 + 1, h = y1 - y0 + 1;
        float leftBoundary = left + (right - left) * .25f;
        if (roundedBoundary) leftBoundary = Math.round(leftBoundary);
        boolean[] seen = new boolean[w * h];
        int[] queue = new int[w * h];
        for (int origin = 0; origin < seen.length; origin++) {
            if (seen[origin] || (gray[(y0 + origin / w) * width + x0 + origin % w] & 255) > 175)
                continue;
            int count = 1, at = 0, minX = w, maxX = 0, minY = h, maxY = 0;
            queue[0] = origin;
            seen[origin] = true;
            while (at < count) {
                int n = queue[at++], x = n % w, y = n / w;
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int xx = x + dx, yy = y + dy;
                        if (xx < 0 || xx >= w || yy < 0 || yy >= h) continue;
                        int next = yy * w + xx;
                        if (!seen[next] && (gray[(y0 + yy) * width + x0 + xx] & 255) <= 175) {
                            seen[next] = true;
                            queue[count++] = next;
                        }
                    }
            }
            // In tightly engraved clefs, the 8 can touch the clef's upper tip.
            // Examine the narrow prefix as well as isolated components. Two closed
            // counters must fit within a digit-sized box above the staff.
            for (int end = minY + Math.max(1, Math.round(gap * .6f));
                    end <= Math.min(maxY, minY + Math.round(gap * 2.2f) - 1);
                    end++) {
                int a = w, b = -1;
                for (int i = 0; i < count; i++)
                    if (queue[i] / w <= end) {
                        a = Math.min(a, queue[i] % w);
                        b = Math.max(b, queue[i] % w);
                    }
                int gw = b - a + 1, gh = end - minY + 1;
                // A system number can sit inside the clef box at its left edge.
                // Require alignment with the body before interpreting its counters.
                float center = x0 + (a + b) * .5f;
                if (roundedBoundary) center = Math.round(center);
                if (center < leftBoundary) continue;
                boolean legacyDimensions = gw >= gap * .3f && gw <= gap * 1.1f && gh >= gw * 1.1f;
                if (!legacyDimensions
                        && !ClefEightWaist.proves(gray, width, height, x0 + a, y0 + minY, gw, gh))
                    continue;
                if (holes(gray, width, x0 + a, y0 + minY, gw, gh) == 2
                        && !neighboringDigit(gray, width, height, x0 + a, y0 + minY, gw, gh, gap))
                    return true;
            }
        }
        return false;
    }

    private static boolean neighboringDigit(
            byte[] gray, int width, int height, int left, int top, int w, int h, float gap) {
        for (int direction : new int[] {-1, 1}) {
            int x0 = direction < 0 ? Math.max(0, Math.round(left - gap * 1.6f)) : left + w + 1;
            int x1 =
                    direction < 0
                            ? left - 2
                            : Math.min(width - 1, Math.round(left + w + gap * 1.6f));
            int rows = 0, area = 0;
            for (int y = top; y < Math.min(height, top + h); y++) {
                boolean ink = false;
                for (int x = x0; x <= x1; x++)
                    if ((gray[y * width + x] & 255) < 175) {
                        ink = true;
                        area++;
                    }
                if (ink) rows++;
            }
            if (rows >= Math.min(h, gap * 1.5f) * .7f
                    && area >= gap * gap * .15f
                    && !ClefOctaveNumerals.separateNeighbor(
                            gray, width, height, left, top, w, h, x0, x1)) return true;
        }
        return completeNeighbor(gray, width, height, left, top, w, h, gap);
    }

    /** A thin neighboring character still needs a complete, aligned letter-sized body. */
    private static boolean completeNeighbor(
            byte[] gray, int width, int height, int left, int top, int w, int h, float gap) {
        int x0 = Math.max(0, Math.round(left - gap * 1.6f));
        int x1 = Math.min(width - 1, Math.round(left + w + gap * 1.6f));
        int y0 = Math.max(0, top - Math.max(3, Math.round(h * .5f)));
        int y1 = Math.min(height - 1, top + h + Math.max(3, Math.round(h * .5f)));
        int rw = x1 - x0 + 1, rh = y1 - y0 + 1;
        if (rw <= 0 || rh <= 0) return false;
        boolean[] seen = new boolean[rw * rh];
        int[] queue = new int[rw * rh];
        for (int origin = 0; origin < seen.length; origin++) {
            if (seen[origin] || (gray[(y0 + origin / rw) * width + x0 + origin % rw] & 255) > 175)
                continue;
            int count = 1, at = 0, l = rw, r = -1, t = rh, b = -1;
            boolean clipped = false;
            queue[0] = origin;
            seen[origin] = true;
            while (at < count) {
                int p = queue[at++], x = p % rw, y = p / rw;
                l = Math.min(l, x);
                r = Math.max(r, x);
                t = Math.min(t, y);
                b = Math.max(b, y);
                clipped |= x == 0 || x == rw - 1 || y == 0 || y == rh - 1;
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int xx = x + dx, yy = y + dy;
                        if (xx < 0 || xx >= rw || yy < 0 || yy >= rh) continue;
                        int n = yy * rw + xx;
                        if (!seen[n] && (gray[(y0 + yy) * width + x0 + xx] & 255) <= 175) {
                            seen[n] = true;
                            queue[count++] = n;
                        }
                    }
            }
            int cw = r - l + 1, ch = b - t + 1;
            int separation =
                    x0 + r < left
                            ? left - (x0 + r) - 1
                            : x0 + l >= left + w ? x0 + l - (left + w) : -1;
            int tolerance = Math.max(2, Math.round(h * .25f));
            if (clipped
                    || separation < 1
                    || separation > h * .5f
                    || cw < Math.max(3, h * .2f)
                    || cw > h * 1.1f
                    || ch < h * .65f
                    || ch > h * 1.3f
                    || Math.abs(y0 + t - top) > tolerance
                    || Math.abs(y0 + b + 1 - (top + h)) > tolerance
                    || count < cw + ch
                    || count > cw * ch * .75f) continue;
            return true;
        }
        return false;
    }

    static int holes(byte[] gray, int stride, int left, int top, int w, int h) {
        if (w < 3 || h < 3) return 0;
        int size = w * h;
        boolean[] seen = new boolean[size];
        int[] queue = new int[size];
        int holes = 0;
        for (int origin = 0; origin < size; origin++) {
            if (seen[origin]
                    || (gray[(top + origin / w) * stride + left + origin % w] & 255) <= 175)
                continue;
            boolean edge = false;
            int count = 1, at = 0;
            queue[0] = origin;
            seen[origin] = true;
            while (at < count) {
                int n = queue[at++], y = n / w, x = n - y * w;
                int pixel = (top + y) * stride + left + x;
                edge |= x == 0 || y == 0 || x == w - 1 || y == h - 1;
                if (x > 0) count = queuePaper(gray, pixel - 1, seen, queue, n - 1, count);
                if (x < w - 1) count = queuePaper(gray, pixel + 1, seen, queue, n + 1, count);
                if (y > 0) count = queuePaper(gray, pixel - stride, seen, queue, n - w, count);
                if (y < h - 1) count = queuePaper(gray, pixel + stride, seen, queue, n + w, count);
            }
            if (!edge && count >= 2) holes++;
        }
        return holes;
    }

    private static int queuePaper(byte[] gray, int pixel, boolean[] seen, int[] queue, int point, int count) {
        if (!seen[point] && (gray[pixel] & 255) > 175) {
            seen[point] = true;
            queue[count++] = point;
        }
        return count;
    }
}
