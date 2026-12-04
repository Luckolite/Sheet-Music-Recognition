// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import static io.github.luckolite.interpreter.OmrMeasurePostProcessor.NOTEHEAD;
import static io.github.luckolite.interpreter.OmrMeasurePostProcessor.SYMBOL;

/** Determines whether ink beside a vertical rule belongs to a printed head. */
final class BarlineHeadOwnership {
    private BarlineHeadOwnership() {}

    /** Exterior paper must be observed before the independent bar, not behind it. */
    private static boolean separatedHeadRim(
            byte[] g, int w, int h, float cx, float cy, float gap, int bar) {
        float rx = gap * .69f, ry = gap * .4f;
        int reach = (int) Math.ceil(gap * 1.6f);
        if (cx - reach < 0 || cx + reach >= w || cy - reach < 0 || cy + reach >= h) return false;
        int[] q = new int[4];
        int score = 0, r = Math.max(1, Math.round(gap * .07f));
        for (int k = 0; k < 48; k++) {
            double angle = k * Math.PI / 24;
            float u = rx * (float) Math.cos(angle), v = ry * (float) Math.sin(angle) - .4f * u;
            int x = Math.round(cx + u), y = Math.round(cy + v), dark = 255;
            for (int dy = -r; dy <= r; dy++)
                for (int dx = -r; dx <= r; dx++)
                    dark = Math.min(dark, g[(y + dy) * w + x + dx] & 255);
            boolean paper = false;
            for (int step = 12; step <= 16; step++) {
                int xx = Math.round(cx + u * step / 10f), yy = Math.round(cy + v * step / 10f);
                if (Math.hypot(xx - x, yy - y) < 2
                        || bar > cx && xx >= bar - 2
                        || bar < cx && xx <= bar + 2) continue;
                if ((g[yy * w + xx] & 255) - dark >= 30) paper = true;
            }
            if (dark < 205 && paper) {
                score++;
                q[k / 12]++;
            }
        }
        return score >= 39 && q[0] >= 8 && q[1] >= 8 && q[2] >= 8 && q[3] >= 8;
    }

    /** Complete off-axis filled head on its own opposite shaft; staff-only joins are not stems. */
    static boolean separatedRuleHead(
            byte[] labels,
            byte[] gray,
            int w,
            int h,
            int bar,
            int sx,
            int sy,
            float gap,
            java.util.Map<Integer, Boolean> cache) {
        int seed = sy * w + sx;
        Boolean known = cache.get(seed);
        if (known != null) return known;
        if (!Float.isFinite(gap) || gap < 8 || gap > 32) return false;
        int reach = (int) Math.ceil(gap * 2.5f),
                l = Math.max(0, sx - reach),
                r = Math.min(w - 1, sx + reach),
                t = Math.max(0, sy - reach),
                b = Math.min(h - 1, sy + reach),
                cw = r - l + 1;
        long pixels = (long) cw * (b - t + 1);
        if (pixels > 65536) return false;
        boolean[] seen = new boolean[(int) pixels];
        int[] queue = new int[seen.length];
        int read = 0, n = 1, x0 = sx, x1 = sx, y0 = sy, y1 = sy;
        long sumX = 0, sumY = 0;
        boolean clipped = false;
        queue[0] = (sy - t) * cw + sx - l;
        seen[queue[0]] = true;
        while (read < n) {
            int at = queue[read++], x = l + at % cw, y = t + at / cw;
            sumX += x;
            sumY += y;
            x0 = Math.min(x0, x);
            x1 = Math.max(x1, x);
            y0 = Math.min(y0, y);
            y1 = Math.max(y1, y);
            for (int dy = -1; dy <= 1; dy++)
                for (int dx = -1; dx <= 1; dx++) {
                    int xx = x + dx, yy = y + dy;
                    if (xx < 0 || xx >= w || yy < 0 || yy >= h || labels[yy * w + xx] != NOTEHEAD)
                        continue;
                    if (xx < l || xx > r || yy < t || yy > b) {
                        clipped = true;
                        continue;
                    }
                    int next = (yy - t) * cw + xx - l;
                    if (!seen[next]) {
                        seen[next] = true;
                        queue[n++] = next;
                    }
                }
        }
        float cx = sumX / (float) n, cy = sumY / (float) n;
        boolean right = bar > cx;
        boolean separated =
                right ? bar - x1 > Math.max(2, gap * .2f) : x0 - bar > Math.max(2, gap * .2f);
        boolean proved =
                !clipped
                        && separated
                        && n >= gap * gap * .3f
                        && x1 - x0 + 1 >= gap * .95f
                        && x1 - x0 + 1 <= gap * 2.2f
                        && y1 - y0 + 1 >= gap * .7f
                        && y1 - y0 + 1 <= gap * 1.5f
                        && FilledSparseBeamHead.matches(gray, w, h, cx, cy, gap)
                        && separatedHeadRim(gray, w, h, cx, cy, gap, bar)
                        && PrintedStemDirection.detect(gray, w, h, cx, cy, gap) == (right ? -1 : 1);
        for (int i = 0; i < n; i++) {
            int at = queue[i];
            cache.put((t + at / cw) * w + l + at % cw, proved);
        }
        return proved;
    }

    /** A harmonic diamond may be classed as SYMBOL while its long stem looks like a barline. */
    static boolean symbolHeadTouchesColumn(
            byte[] labels, int width, int height, int x, int top, int bottom, float gap) {
        return symbolHeadTouchesColumn(labels, width, height, x, top, bottom, gap, false)
                || symbolHeadTouchesColumn(labels, width, height, x, top, bottom, gap, true);
    }

    private static boolean symbolHeadTouchesColumn(
            byte[] labels,
            int width,
            int height,
            int x,
            int top,
            int bottom,
            float gap,
            boolean downStem) {
        int left = Math.max(0, x - Math.round(gap * (downStem ? .5f : 1.7f)));
        int right = Math.min(width - 1, x + Math.round(gap * (downStem ? 1.9f : .5f)));
        int first = Math.max(0, top - Math.round(gap * (downStem ? 2.2f : .6f)));
        int last = Math.min(height - 1, bottom + Math.round(gap * (downStem ? .6f : 1.7f)));
        int localWidth = right - left + 1, localHeight = last - first + 1;
        boolean[] seen = new boolean[localWidth * localHeight];
        int[] queue = new int[seen.length];
        for (int origin = 0; origin < seen.length; origin++) {
            if (seen[origin]
                    || labels[(first + origin / localWidth) * width + left + origin % localWidth]
                            != SYMBOL) continue;
            int read = 0, write = 0;
            queue[write++] = origin;
            seen[origin] = true;
            int minX = right, maxX = left, minY = last, maxY = first, area = 0;
            boolean clipped = false;
            while (read < write) {
                int at = queue[read++], xx = at % localWidth, yy = at / localWidth;
                int px = left + xx, py = first + yy;
                area++;
                minX = Math.min(minX, px);
                maxX = Math.max(maxX, px);
                minY = Math.min(minY, py);
                maxY = Math.max(maxY, py);
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = xx + dx, ny = yy + dy;
                        if (nx < 0 || nx >= localWidth || ny < 0 || ny >= localHeight) {
                            int outsideX = left + nx, outsideY = first + ny;
                            if (outsideX >= 0
                                    && outsideX < width
                                    && outsideY >= 0
                                    && outsideY < height
                                    && labels[outsideY * width + outsideX] == SYMBOL)
                                clipped = true;
                            continue;
                        }
                        int next = ny * localWidth + nx;
                        if (!seen[next] && labels[(first + ny) * width + left + nx] == SYMBOL) {
                            seen[next] = true;
                            queue[write++] = next;
                        }
                    }
            }
            int w = maxX - minX + 1, h = maxY - minY + 1;
            // A cropped tie/beam fragment can have head-sized bounds. Only a complete
            // symbolic component can prove ownership of the nearby vertical stroke.
            if (!clipped
                    && minX <= x + 2
                    && maxX >= x - 2
                    && w >= gap * .65f
                    && w <= gap * 1.9f
                    && h >= gap * .55f
                    && h <= gap * 1.5f
                    && area >= gap * gap * .32f
                    && (minY + maxY) * .5f >= top - gap * (downStem ? 1.7f : .5f)
                    && (minY + maxY) * .5f <= bottom + gap * (downStem ? .5f : 1.5f)
                    && hasCompactHeadBody(queue, write, localWidth, h)) return true;
        }
        return false;
    }

    /** Half of a crossing tie can match the bounds of a head. Its height is spread
     * across the curve, while a head has a tall cross-section inside its own width. */
    private static boolean hasCompactHeadBody(int[] component, int count, int width, int height) {
        int[] firstRow = new int[width];
        int[] lastRow = new int[width];
        Arrays.fill(firstRow, Integer.MAX_VALUE);
        for (int i = 0; i < count; i++) {
            int x = component[i] % width, y = component[i] / width;
            firstRow[x] = Math.min(firstRow[x], y);
            lastRow[x] = Math.max(lastRow[x], y);
            if (lastRow[x] - firstRow[x] + 1 >= height * .75f) return true;
        }
        return false;
    }
}
