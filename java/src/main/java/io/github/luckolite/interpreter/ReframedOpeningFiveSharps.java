// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;

/** Prove the missing tail of a three-sharp reading from two complete printed opening copies. */
final class ReframedOpeningFiveSharps {
    private static final int[] TREBLE = {8, 5, 9, 6, 3};
    // This bass spelling prints the fifth sharp on the top-line octave of A.
    private static final int[] BASS = {6, 3, 7, 4, 8};

    private ReframedOpeningFiveSharps() {}

    record Glyph(int left, int top, int right, int bottom, int area) {
        float x() { return (left + right) * .5f; }
        float y() { return (top + bottom) * .5f; }
    }

    record Frame(float x, float bottom, float gap, float slope) {
        float line(float at, int step) { return bottom + (at - x) * slope - step * gap * .5f; }
    }

    static boolean proves(byte[] gray, byte[] original, int width, int height, float edge,
            float upperBottom, float lowerBottom, float gap, List<Glyph> symbols) {
        if (gray == null || original == null || gray.length != (long) width * height
                || original.length != gray.length || gap < 16 || gap > 25
                || edge < gap * 7 || edge + gap * 3 >= width
                || lowerBottom - upperBottom < gap * 7 || lowerBottom - upperBottom > gap * 15)
            return false;
        Frame upper = frame(gray, original, width, height, edge, upperBottom, gap);
        Frame lower = frame(gray, original, width, height, edge, lowerBottom, gap);
        if (upper == null || lower == null || Math.abs(upper.gap - lower.gap) > gap * .07f
                || Math.abs(upper.slope - lower.slope) > .045f) return false;
        int[] treble = run(gray, original, width, height, edge, upper, TREBLE);
        int[] bass = run(gray, original, width, height, edge, lower, BASS);
        if (treble == null || bass == null) return false;
        for (int i = 0; i < treble.length; i++)
            if (Math.abs(treble[i] - bass[i]) > gap * .26f) return false;
        if (extraSharp(gray, original, width, height, edge, upper, treble[4], 7)
                || extraSharp(gray, original, width, height, edge, lower, bass[4], 5)) return false;
        return pairedMeter(gray, original, width, edge, Math.max(treble[4], bass[4]), upper, lower, symbols);
    }

    /** Both planes must resolve five consecutive thin rules, not just a lower extrapolation. */
    static Frame frame(byte[] gray, byte[] original, int width, int height, float edge, float bottom, float gap) {
        int left = Math.round(edge - gap * 6.30f), right = Math.round(edge + gap * 2.24f);
        int origin = (left + right) / 2, hint = Math.round(bottom - gap);
        int radius = Math.round(gap * .24f), flank = Math.round(gap * .24f);
        int localTilt = (int) Math.ceil(Math.max(origin - left, right - origin) * .075f);
        if (left < 0 || right >= width
                || hint - radius - 4 * (gap + 1.5f) - localTilt - flank < 0
                || hint + radius + localTilt + flank >= height) return null;
        int bestScore = 0;
        Frame best = null;
        for (int row = hint - radius; row <= hint + radius; row++)
            for (int change = -3; change <= 3; change++)
                for (int tilt = -2; tilt <= 5; tilt++) {
                    float space = gap + change * .5f, slope = tilt * .015f;
                    int least = right - left + 1, sum = 0;
                    for (int rule = 0; rule < 5; rule++) {
                        int support = 0;
                        for (int x = left; x <= right; x++) {
                            int at = Math.round(row - rule * space + (x - origin) * slope) * width + x;
                            if (ruleContrast(gray, width, at, flank) >= 20
                                    && ruleContrast(original, width, at, flank) >= 14) support++;
                        }
                        least = Math.min(least, support);
                        sum += support;
                    }
                    int score = least * 5 + sum;
                    if (least >= (right - left + 1) * .47f && score > bestScore) {
                        bestScore = score;
                        best = new Frame(origin, row, space, slope);
                    }
                }
        return best;
    }

    private static int ruleContrast(byte[] ink, int width, int at, int flank) {
        int core = Math.min(ink[at] & 255, Math.min(ink[at - width] & 255, ink[at + width] & 255));
        return Math.min(ink[at - flank * width] & 255, ink[at + flank * width] & 255) - core;
    }

    private static int[] run(byte[] gray, byte[] original, int width, int height,
            float edge, Frame frame, int[] steps) {
        int[] centers = new int[steps.length];
        float gap = frame.gap;
        for (int i = 0; i < centers.length; i++) {
            int left = Math.round(i == 0 ? edge - gap * 5.24f : centers[i - 1] + gap * .68f);
            int right = Math.round(i == 0 ? edge - gap * 4.06f : centers[i - 1] + gap * 1.14f);
            int first = -1, last = -1;
            for (int x = left; x <= right; x++) {
                if (!sharp(gray, original, width, height, x, Math.round(frame.line(x, steps[i])), gap)) continue;
                if (first < 0) first = x;
                last = x;
            }
            if (first < 0 || last - first > gap * .36f) return null;
            centers[i] = (first + last + 1) / 2;
        }
        return edge - centers[4] >= gap * .57f ? centers : null;
    }

    private static boolean extraSharp(byte[] gray, byte[] original, int width, int height,
            float edge, Frame frame, int last, int step) {
        int left = Math.round(last + frame.gap * .68f);
        int right = Math.round(Math.min(last + frame.gap * 1.14f, edge - frame.gap * .04f));
        for (int x = left; x <= right; x++)
            if (sharp(gray, original, width, height, x, Math.round(frame.line(x, step)), frame.gap))
                return true;
        return false;
    }

    /** Trace two inclined bars, a lighter counter, and the sharp's opposed ends. */
    static boolean sharp(byte[] gray, byte[] original, int width, int height, int x, int y, float gap) {
        int r = Math.round(gap * .38f), reach = Math.round(gap * 1.76f);
        if (x - r - 7 < 0 || x + r + 7 >= width || y - reach < 1 || y + reach >= height) return false;
        int near = Math.round(gap * .16f), far = Math.round(gap * .66f);
        for (int tilt = 3; tilt <= 8; tilt++)
            for (int upper = y - far; upper < y - near; upper++) {
                if (!bar(gray, original, width, x, upper, r, tilt)) continue;
                for (int lower = y + near; lower <= y + far; lower++) {
                    if (lower - upper < gap * .56f || lower - upper > gap * 1.10f
                            || !bar(gray, original, width, x, lower, r, tilt)
                            || !counter(gray, original, width, x, upper, lower, tilt, gap)) continue;
                    int side = Math.round(gap * .19f), clearance = Math.round(gap * .24f);
                    if (tip(gray, original, width, x, side - 1, r - 1, upper, tilt, -1, clearance, far)
                            && tip(gray, original, width, x, -r - 1, -side, lower, tilt, 1, clearance, far))
                        return true;
                }
            }
        return false;
    }

    private static boolean bar(byte[] gray, byte[] original, int width, int x, int y, int radius, int tilt) {
        int hits = 0, left = 0, right = 0;
        for (int dx = -radius; dx <= radius; dx++) {
            int center = (y - Math.round(dx * tilt * .1f)) * width + x + dx;
            for (int dy = -1; dy <= 1; dy++) {
                int pixel = center + dy * width;
                if ((gray[pixel] & 255) >= 162 || (original[pixel] & 255) >= 174) continue;
                hits++;
                if (dx <= -radius / 2) left++;
                if (dx >= radius / 2) right++;
                break;
            }
        }
        return hits >= (radius * 2 + 1) * .81f && left >= 3 && right >= 3;
    }

    private static boolean counter(byte[] gray, byte[] original, int width, int x, int upper, int lower,
            int tilt, float gap) {
        int mid = (upper + lower) / 2, drift = Math.round(gap * .19f);
        int prepared = Math.max(tone(gray, width, x, upper, tilt), tone(gray, width, x, lower, tilt));
        int raw = Math.max(tone(original, width, x, upper, tilt), tone(original, width, x, lower, tilt));
        for (int y = mid - drift; y <= mid + drift; y++)
            if (tone(gray, width, x, y, tilt) >= prepared + 90
                    && tone(original, width, x, y, tilt) >= raw + 60) return true;
        return false;
    }

    private static int tone(byte[] ink, int width, int x, int y, int tilt) {
        int sum = 0;
        for (int dx = -2; dx <= 2; dx++)
            sum += ink[(y - Math.round(dx * tilt * .1f)) * width + x + dx] & 255;
        return sum;
    }

    private static boolean tip(byte[] gray, byte[] original, int width, int x,
            int left, int right, int bar, int tilt, int direction, int clearance, int reach) {
        for (int dx = left; dx <= right; dx++) {
            int hits = 0, y = bar - Math.round(dx * tilt * .1f);
            for (int distance = clearance; distance <= reach; distance++) {
                int at = (y + direction * distance) * width + x + dx;
                if (contrastingTip(gray, at, 202, 13) && contrastingTip(original, at, 191, 8)
                        && ++hits >= 2) return true;
            }
        }
        return false;
    }

    private static boolean contrastingTip(byte[] ink, int at, int limit, int contrast) {
        int value = Math.min(ink[at] & 255, Math.min(ink[at - 1] & 255, ink[at + 1] & 255));
        return value < limit && Math.min(ink[at - 4] & 255, ink[at + 4] & 255) - value >= contrast;
    }

    private static boolean pairedMeter(byte[] gray, byte[] original, int width, float edge,
            int lastSharp, Frame upper, Frame lower, List<Glyph> symbols) {
        Glyph[] u = meterDigits(symbols, upper, edge, lastSharp);
        Glyph[] l = meterDigits(symbols, lower, edge, lastSharp);
        return u != null && l != null && Math.abs(u[0].x() - l[0].x()) <= upper.gap * .34f
                && Math.abs(u[1].x() - l[1].x()) <= upper.gap * .34f
                && digitSimilarity(gray, width, u[0], l[0], 176) >= .74f
                && digitSimilarity(gray, width, u[1], l[1], 176) >= .74f
                && digitSimilarity(original, width, u[0], l[0], 177) >= .68f
                && digitSimilarity(original, width, u[1], l[1], 177) >= .68f
                && digitSimilarity(original, width, u[0], u[1], 177) <= .58f;
    }

    private static Glyph[] meterDigits(List<Glyph> symbols, Frame frame, float edge, int lastSharp) {
        Glyph[] result = new Glyph[2];
        float gap = frame.gap;
        for (Glyph g : symbols) {
            float w = g.right - g.left + 1, h = g.bottom - g.top + 1;
            if (g.left < lastSharp + gap * .84f || g.x() > edge + gap * 1.36f
                    || w < gap * .78f || w > gap * 1.4f || h < gap * 1.27f || h > gap * 1.85f
                    || g.area < gap * gap * .62f) continue;
            float depth = (g.y() - frame.line(g.x(), 8)) / gap;
            int part = depth >= .56f && depth <= 1.55f ? 0
                    : depth >= 2.44f && depth <= 3.58f ? 1 : -1;
            if (part >= 0 && (result[part] == null || g.area > result[part].area)) result[part] = g;
        }
        if (result[0] == null || result[1] == null
                || Math.abs(result[0].x() - result[1].x()) > gap * .35f
                || result[0].bottom >= result[1].top) return null;
        return result;
    }

    private static float digitSimilarity(byte[] gray, int width, Glyph a, Glyph b, int ink) {
        int common = 0, filled = 0;
        for (int row = 0; row < 34; row++)
            for (int col = 0; col < 23; col++) {
                boolean first = sample(gray, width, a, row, col) < ink;
                boolean second = sample(gray, width, b, row, col) < ink;
                if (first && second) common++;
                if (first || second) filled++;
            }
        return filled == 0 ? 0 : common / (float) filled;
    }

    private static int sample(byte[] gray, int width, Glyph glyph, int row, int col) {
        int y = glyph.top + Math.round(row * (glyph.bottom - glyph.top) / 33f);
        int x = glyph.left + Math.round(col * (glyph.right - glyph.left) / 22f);
        return gray[y * width + x] & 255;
    }
}
