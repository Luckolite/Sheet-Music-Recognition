// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;

/** Original numeral, beam and bracket witnesses for a triplet containing a sextuplet. */
final class NestedSextupletPrint {
    private NestedSextupletPrint() {}

    interface Hooks {
        boolean connected(float endpoint, int nearGlyph, int top, int bottom);
    }

    record Proof(int outerCenter, int innerCenter) {}

    static Proof prove(byte[] gray, int w, int h, float[] x, float[] y, float rest, float gap, Hooks hooks) {
        if (gray == null || gray.length != (long) w * h || gap < 6 || gap > 40
                || x.length != 6 || y.length != 6 || x[0] - rest < gap || x[0] - rest > 4 * gap) return null;
        int[][] tips = tips(gray, w, h, x, y, gap);
        if (tips == null || !rails(gray, w, h, tips, gap)) return null;
        float middle = (x[0] + x[5]) / 2, outerMiddle = (rest + x[5]) / 2;
        int left = Math.max(0, Math.round((rest + x[0]) / 2));
        int right = Math.min(w - 1, Math.round(x[5] + gap));
        int top = Math.max(0, Math.round(tips[5][1] - gap * 3.7f));
        int bottom = Math.min(h - 1, Math.round((tips[2][1] + tips[3][1]) / 2f - gap * .1f));
        if (left >= right || top >= bottom) return null;
        for (int cutoff : new int[] {155, 165}) {
            var components = RawNumeralComponents.captureLongWindow(gray, w, h, left, top, right, bottom, cutoff).components();
            for (var six : components) {
                if (!digit(six, gap) || Math.abs(middle - center(six)) > gap * .85f || !normalizedSix(six, w)) continue;
                for (var three : components) {
                    if (!digit(three, gap) || three.bottom >= six.top - gap * .15f
                            || six.top - three.top > gap * 2.25f
                            || Math.abs(center(three) - outerMiddle) > gap * 1.05f
                            || !TripletRhythmDetector.isIsolatedThree(three, w)) continue;
                    if (hooks.connected(rest, three.left - 2, three.top, three.bottom)
                            && hooks.connected(tips[5][0], three.right + 2, three.top, three.bottom))
                        return new Proof(center(three), center(six));
                }
            }
        }
        return null;
    }

    private static boolean digit(RawNumeralComponents.Component c, float gap) {
        int w = c.right - c.left + 1, h = c.bottom - c.top + 1;
        return w >= gap * .65f && w <= gap * 1.45f && h >= gap * .85f && h <= gap * 1.7f;
    }

    private static int center(RawNumeralComponents.Component c) {
        return (c.left + c.right) / 2;
    }

    private static boolean normalizedSix(RawNumeralComponents.Component c, int stride) {
        int w = c.right - c.left + 1, h = c.bottom - c.top + 1;
        byte[] glyph = new byte[w * h];
        Arrays.fill(glyph, (byte) 255);
        for (int j = 0; j < c.size(); j++) {
            int pixel = c.pixel(j);
            glyph[(pixel / stride - c.top) * w + pixel % stride - c.left] = 0;
        }
        return TupletSixGlyph.matches(glyph, w, 0, 0, w, h)
                || TupletSixGlyph.crossedItalicSix(glyph, w, 0, 0, w, h);
    }

    private static int[][] tips(byte[] gray, int w, int h, float[] xs, float[] ys, float gap) {
        int[][] out = new int[xs.length][2];
        for (int i = 0; i < xs.length; i++) {
            if (i > 0 && (xs[i] - xs[i - 1] < gap * 1.15f || xs[i] - xs[i - 1] > gap * 3.2f))
                return null;
            int start = Math.round(ys[i] - gap * .53f), best = 0;
            int lo = Math.max(0, Math.round(xs[i] + gap * .43f));
            int hi = Math.min(w - 1, Math.round(xs[i] + gap * .83f));
            if (start < 0 || start >= h) return null;
            for (int x = lo; x <= hi; x++) {
                int blank = 0;
                for (int d = 1; d <= gap * 6 && start >= d; d++) {
                    if ((gray[(start - d) * w + x] & 255) < 165) {
                        blank = 0;
                        if (d > best) {
                            best = d;
                            out[i][0] = x;
                            out[i][1] = start - d;
                        }
                    } else if (++blank > Math.round(gap * .14f)) break;
                }
            }
            if (best < gap * 1.8f) return null;
        }
        return out;
    }

    private static boolean rails(byte[] gray, int w, int h, int[][] tips, float gap) {
        var first = tips[0];
        var last = tips[tips.length - 1];
        float slope = (last[1] - first[1]) / (float) (last[0] - first[0]);
        if (Math.abs(slope) > .38f) return false;
        for (int i = 1; i < tips.length; i++) {
            if (Math.abs(tips[i][1] - (first[1] + slope * (tips[i][0] - first[0]))) > gap * .25f) return false;
            int proved = 0;
            for (int fraction : new int[] {3, 5, 7}) {
                int x = tips[i - 1][0] + (tips[i][0] - tips[i - 1][0]) * fraction / 10;
                float cap = first[1] + slope * (x - first[0]);
                int upper = band(gray, w, h, x, cap + gap * .16f, cap + gap * .46f, false);
                int lower = band(gray, w, h, x, cap + gap * .82f, cap + gap * 1.18f, false);
                int channel = band(gray, w, h, x, cap + gap * .49f, cap + gap * .77f, true);
                if (upper < 110 && lower < 110 && channel >= Math.max(upper, lower) + 55) proved++;
            }
            if (proved < 2) return false;
        }
        return true;
    }

    private static int band(byte[] gray, int w, int h, int x, float first, float last, boolean light) {
        int value = light ? 0 : 255;
        for (int y = Math.max(0, Math.round(first)); y <= Math.min(h - 1, Math.round(last)); y++) {
            int ink = gray[y * w + x] & 255;
            value = light ? Math.max(value, ink) : Math.min(value, ink);
        }
        return value;
    }
}
