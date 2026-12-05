// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Supplemental geometry for unbarred mordents. */
final class MordentContour {
    static boolean matches(byte[] gray, int width, PortableNoteOrnaments.Bounds b) {
        if (gray == null
                || width < 1
                || gray.length % width != 0
                || b == null
                || b.left < 0
                || b.top < 0
                || b.right > width
                || b.bottom > gray.length / width
                || b.width() < 12
                || b.height() < 6
                || b.width() < b.height() * 1.4
                || b.width() > b.height() * 3.5) return false;
        int w = b.width(), h = b.height();
        double[] center = new double[w];
        int firstRow = b.top * width + b.left;
        double centralStart = w * .4, centralEnd = w * .6;
        double outerStart = w * .1, outerEnd = w * .9;
        int centralTop = h, centralBottom = -1, outerTop = h, outerBottom = -1;
        for (int x = 0; x < w; x++) {
            double mass = 0, moment = 0;
            int first = h, last = -1;
            for (int y = 0, at = firstRow + x; y < h; y++, at += width) {
                int ink = 180 - (gray[at] & 255);
                if (ink <= 0) continue;
                if (last < 0) first = y;
                else if (y != last + 1) return false;
                last = y;
                mass += ink;
                moment += ink * y;
            }
            if (last < 0) return false;
            if (x >= centralStart && x <= centralEnd) {
                centralTop = Math.min(centralTop, first);
                centralBottom = Math.max(centralBottom, last);
            } else if (x >= outerStart && x <= outerEnd) {
                outerTop = Math.min(outerTop, first);
                outerBottom = Math.max(outerBottom, last);
            }
            center[x] = moment / mass;
        }
        if (centralTop < outerTop - h * .12 || centralBottom > outerBottom + h * .12) return false;
        int a = extremum(center, .05, .25, false);
        int b1 = extremum(center, .25, .50, true);
        int c = extremum(center, .50, .75, false);
        int d = extremum(center, .75, .96, true);
        double minimum = h * .13;
        if (center[b1] - center[a] < minimum
                || center[b1] - center[c] < minimum
                || center[d] - center[c] < minimum) return false;
        if (Math.abs(center[a] - center[c]) > h * .25 || Math.abs(center[b1] - center[d]) > h * .25)
            return false;
        double travel = center[b1] - center[a] + center[b1] - center[c] + center[d] - center[c];
        double maximumVariation = travel * 1.25;
        double variation = 0;
        for (int x = a + 1; x <= d; x++) {
            variation += Math.abs(center[x] - center[x - 1]);
            if (variation > maximumVariation) return false;
        }
        return true;
    }

    /** An unbarred long mordent has three similar lobes joined by one zigzag. */
    static boolean longMatches(byte[] gray, int width, PortableNoteOrnaments.Bounds b) {
        if (gray == null || width < 1 || b == null || b.left < 0 || b.top < 0
                || b.right > width || b.bottom > gray.length / width
                || b.width() < 21 || b.height() < 8
                || b.width() < b.height() * 2.18 || b.width() > b.height() * 3.35) return false;
        int w = b.width(), h = b.height();
        var center = new double[w];
        for (int x = 0; x < w; x++) {
            int mass = 0, moment = 0, first = -1, last = -1;
            for (int y = 0, at = b.top * width + b.left + x; y < h; y++, at += width) {
                int ink = 165 - (gray[at] & 255);
                if (ink <= 0) continue;
                if (first < 0) first = y;
                else if (y != last + 1) return false;
                last = y;
                mass += ink;
                moment += ink * y;
            }
            if (mass == 0 || (x >= w * .33 && x <= w * .67 && last - first + 1 >= h * .93))
                return false;
            center[x] = moment / (double) mass;
        }
        int a = extremum(center, .08, .21, false);
        int b1 = extremum(center, .22, .35, true);
        int c = extremum(center, .36, .49, false);
        int d = extremum(center, .50, .63, true);
        int e = extremum(center, .64, .77, false);
        int f = extremum(center, .78, .91, true);
        if (spread(center[a], center[c], center[e]) > h * .14
                || spread(center[b1], center[d], center[f]) > h * .14) return false;
        if (center[0] - center[a] < h * .15 || center[f] - center[w - 1] < h * .13) return false;
        double travel = 0;
        var extrema = new int[] {a, b1, c, d, e, f};
        for (int i = 1; i < extrema.length; i++) {
            int before = extrema[i - 1], after = extrema[i];
            double amplitude = Math.abs(center[after] - center[before]);
            if (after - before < w * .08 || after - before > w * .22
                    || amplitude < h * .16 || amplitude > h * .44) return false;
            travel += amplitude;
        }
        if (center[a] >= center[b1] || center[c] >= Math.min(center[b1], center[d])
                || center[e] >= Math.min(center[d], center[f])) return false;
        double variation = 0;
        for (int x = a + 1; x <= f; x++) variation += Math.abs(center[x] - center[x - 1]);
        return variation <= travel * 1.15;
    }

    private static double spread(double a, double b, double c) {
        return Math.max(a, Math.max(b, c)) - Math.min(a, Math.min(b, c));
    }


    private static int extremum(double[] values, double from, double to, boolean maximum) {
        int first = (int) Math.ceil(from * (values.length - 1));
        int last = (int) Math.floor(to * (values.length - 1)), best = first;
        for (int i = first + 1; i <= last; i++)
            if (maximum ? values[i] > values[best] : values[i] < values[best]) best = i;
        return best;
    }
}
