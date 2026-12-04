// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.NoteArticulationDetector.GlyphFloodScratch;

/** Bounded glyph raster operations and connected dark evidence. */
final class ArticulationGlyphFlood {
    private ArticulationGlyphFlood() {}

    /** Append unvisited eight-connected neighbors in raster order. */
    static int appendGlyphNeighbors(long[] remaining, int width, int height, int x, int y,
            GlyphFloodScratch scratch, int end) {
        int[] queue = scratch.queue;
        int firstX = Math.max(0, x - 1), lastX = Math.min(width - 1, x + 1);
        int lastY = Math.min(height - 1, y + 1);
        for (int ny = Math.max(0, y - 1); ny <= lastY; ny++) {
            int row = ny * width;
            int first = row + firstX, last = row + lastX;
            int group = first >>> 6, endWord = last >>> 6;
            long range = -1L << first;
            for (; group <= endWord; group++, range = -1L) {
                if (group == endWord) range &= -1L >>> (63 - (last & 63));
                long hits = remaining[group] & range;
                remaining[group] &= ~hits;
                while (hits != 0) {
                    int next = (group << 6) + Long.numberOfTrailingZeros(hits);
                    hits &= hits - 1;
                    if (end == queue.length) queue = scratch.grow(end);
                    queue[end++] = next;
                }
            }
        }
        return end;
    }

    static boolean accentPaperTone(byte[] gray, int width, int height,
            int bodyLeft, int bodyTop, int bodyRight, int bodyBottom, int pad, int upperTone) {
        int left = Math.max(0, bodyLeft - pad), right = Math.min(width - 1, bodyRight + pad);
        int top = Math.max(0, bodyTop - pad), bottom = Math.min(height - 1, bodyBottom + pad);
        int samples = (right - left + 1) * (bottom - top + 1);
        if (samples == 0) return false;
        int rank = samples - samples / 4;
        // The 75th percentile is in [96, upperTone) exactly when these two counts straddle its rank.
        int dark = 0, bright = 0;
        for (int y = top, row = top * width; y <= bottom; y++, row += width) {
            for (int at = row + left, end = row + right; at <= end; at++) {
                int tone = gray[at] & 255;
                if (tone < 96) {
                    if (++dark >= rank) return false;
                } else if (tone >= upperTone && ++bright > samples - rank) return false;
            }
        }
        return true;
    }

    /** Pale blur may enlarge a complete chevron; only a connected strong stroke can replace its proportional seed budget. */
    static boolean connectedStrongSeedStroke(
            int[] pixels,
            int count,
            int stride,
            int left,
            int top,
            int right,
            int bottom,
            byte[] seedInk,
            float gap) {
        int w = right - left + 1, h = bottom - top + 1;
        boolean[] ink = new boolean[w * h], seen = new boolean[w * h];
        int[] queue = new int[w * h];
        for (int i = 0; i < count; i++)
            if ((seedInk[pixels[i]] & 255) < 200)
                ink[(pixels[i] / stride - top) * w + pixels[i] % stride - left] = true;
        for (int origin = 0; origin < ink.length; origin++) {
            if (!ink[origin] || seen[origin]) continue;
            int take = 0, size = 1, l = w, r = 0, t = h, b = 0;
            double x = 0, y = 0, xx = 0, yy = 0, xy = 0;
            queue[0] = origin;
            seen[origin] = true;
            while (take < size) {
                int at = queue[take++], px = at % w, py = at / w;
                l = Math.min(l, px);
                r = Math.max(r, px);
                t = Math.min(t, py);
                b = Math.max(b, py);
                x += px;
                y += py;
                xx += (double) px * px;
                yy += (double) py * py;
                xy += (double) px * py;
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = px + dx, ny = py + dy;
                        if (nx < 0 || nx >= w || ny < 0 || ny >= h) continue;
                        int next = ny * w + nx;
                        if (!seen[next] && ink[next]) {
                            seen[next] = true;
                            queue[size++] = next;
                        }
                    }
            }
            if (size < Math.max(3, Math.ceil(gap * .4f))
                    || Math.max(r - l + 1, b - t + 1) < gap * .45f) continue;
            double vx = xx / size - x * x / (size * (double) size),
                    vy = yy / size - y * y / (size * (double) size),
                    cov = xy / size - x * y / (size * (double) size);
            double difference = Math.hypot(vx - vy, 2 * cov),
                    major = (vx + vy + difference) * .5,
                    minor = (vx + vy - difference) * .5;
            if (major >= 3 * Math.max(.25, minor)) return true;
        }
        return false;
    }

    /** The pending pixels are already claimed. Extend each along its row and clear
     * all eight-connected ink above and below without retaining its pixel order. */
    static void discardComponent(long[] ink, int width, int height,
            GlyphFloodScratch scratch, int pending, int end) {
        int[] queue = scratch.queue;
        // The FIFO prefix has already been expanded and can be reused for new seeds.
        int size = end - pending;
        System.arraycopy(queue, pending, queue, 0, size);
        while (size != 0) {
            int seed = queue[--size];
            int y = seed / width, row = y * width;
            int left = seed, right = seed;
            while (left > row && (ink[(left - 1) >>> 6] & (1L << (left - 1))) != 0) {
                left--;
                ink[left >>> 6] &= ~(1L << left);
            }
            while (right < row + width - 1 && (ink[(right + 1) >>> 6] & (1L << (right + 1))) != 0) {
                right++;
                ink[right >>> 6] &= ~(1L << right);
            }
            if (left > row) left--;
            if (right < row + width - 1) right++;
            for (int dy = -1; dy <= 1; dy += 2) {
                if (y + dy < 0 || y + dy >= height) continue;
                int first = left + dy * width, last = right + dy * width;
                int firstWord = first >>> 6, lastWord = last >>> 6;
                for (int word = firstWord; word <= lastWord; word++) {
                    long hits = ink[word];
                    if (word == firstWord) hits &= -1L << first;
                    if (word == lastWord) hits &= -1L >>> (63 - (last & 63));
                    ink[word] &= ~hits;
                    while (hits != 0) {
                        if (size == queue.length) queue = scratch.grow(size);
                        queue[size++] = (word << 6) + Long.numberOfTrailingZeros(hits);
                        hits &= hits - 1;
                    }
                }
            }
        }
    }

    static long[] articulationInk(byte[] plane, boolean raw) {
        if (raw) return PackedGrayInk.classify(plane, 0, plane.length, 155);
        long[] ink = new long[(int) ((plane.length + 63L) >>> 6)];
        PackedGrayInk.fillSymbols(plane, 0, plane.length, ink, 0);
        return ink;
    }
}
