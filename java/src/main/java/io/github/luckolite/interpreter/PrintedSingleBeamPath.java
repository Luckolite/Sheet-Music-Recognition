// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** A continuous thick rail between two independently proved, same-direction stems. */
final class PrintedSingleBeamPath {
    private PrintedSingleBeamPath() {}

    /** A thick inclined beam can join filled chords without resembling a straight staff rule. */
    static boolean thickChordBeam(byte[] gray, int width, int height, int[] a, int[] b, float gap) {
        if (gray == null || gray.length != (long) width * height || a == null || b == null
                || a.length != 3 || b.length != 3 || Math.abs(a[2]) != 1 || a[2] != b[2]
                || !Float.isFinite(gap) || gap < 10) return false;
        if (a[0] > b[0]) {
            int[] t = a;
            a = b;
            b = t;
        }
        int span = b[0] - a[0], rise = Math.abs(a[1] - b[1]);
        if (span < gap * 2 || span > gap * 5 || rise <= gap * .75f || rise > gap * 1.55f)
            return false;
        int inside = -a[2];
        int from = -Math.round(gap * .42f), to = Math.round(gap * 2.2f);
        int supported = 0;
        for (int column = 1; column < 8; column++) {
            float fraction = column / 8f;
            int x = Math.round(a[0] + fraction * span);
            int y = Math.round(a[1] + fraction * (b[1] - a[1]));
            if (x < 0 || x >= width || y + Math.min(inside * from, inside * to) < 0
                    || y + Math.max(inside * from, inside * to) >= height) return false;
            int thickRuns = 0;
            boolean primary = false;
            for (int d = from; d <= to; ) {
                if ((gray[(y + d * inside) * width + x] & 255) >= 170) {
                    d++;
                    continue;
                }
                int start = d++;
                while (d <= to && (gray[(y + d * inside) * width + x] & 255) < 170) d++;
                int thickness = d - start;
                if (thickness < gap * .24f) continue;
                thickRuns++;
                if (start > from && d <= to && start >= -gap * .28f && start <= gap * .30f
                        && thickness >= gap * .62f && thickness <= gap * 1.10f) primary = true;
            }
            if (thickRuns > 1) return false;
            if (primary) supported++;
        }
        int bias = Math.round(gap * .42f) * inside;
        return supported >= 6
                && BeamInkConnectivity.connected(gray, width, height, a[0], a[1] + bias,
                        b[0], b[1] + bias, gap);
    }


    /** The prepared stem endpoints anchor one continuous beam in both optical planes. */
    static boolean closedShadedDyadRail(byte[] gray, byte[] raw, int width, int height,
            int[][] shafts, float gap, float staffTop) {
        if (shafts.length != 5 || gray == raw || !Float.isFinite(gap + staffTop) || gap < 12 || gap > 26)
            return false;
        int single = 0;
        for (int i = 1; i < shafts.length; i++) {
            var a = shafts[i - 1];
            var b = shafts[i];
            if (a == null || b == null || a[2] != 1 || b[2] != 1 || b[0] <= a[0]
                    || !connects(gray, width, height, a, b, gap)
                    || !connects(raw, width, height, a, b, gap, 185)
                    || PairedGraceBeamInk.countPrintedSize(gray, width, height, a, b, gap, staffTop, null) > 1
                    || PairedGraceBeamInk.countPrintedSize(raw, width, height, a, b, gap, staffTop, null) > 1
                    || secondaryHook(gray, width, height, a, b, gap, staffTop)
                    || secondaryHook(raw, width, height, a, b, gap, staffTop)) return false;
            if (PairedGraceBeamInk.countSinglePrinted(gray, width, height, a, b, gap, staffTop, null) == 1
                    && PairedGraceBeamInk.countSinglePrinted(raw, width, height, a, b, gap, staffTop, null) == 1)
                single++;
        }
        return single >= 3;
    }

    /** A compact beam hook may not reach middle-of-link beam counters. */
    static boolean secondaryHook(byte[] ink, int width, int height, int[] a, int[] b,
            float gap, float staffTop) {
        int across = Math.round(gap * .88f), start = Math.round(gap * .26f);
        int thickness = Math.max(4, (int) Math.ceil(gap * .25f));
        for (int side : new int[] {-1, 1}) {
            int[] end = side > 0 ? a : b;
            for (int rise = Math.round(gap * .54f); rise <= Math.round(gap * 1.15f); rise++) {
                int witnesses = 0;
                for (int from = start; from <= across; from++) {
                    int x = end[0] + side * from;
                    int root = Math.round(a[1] + (x - a[0]) * (b[1] - a[1]) / (float) (b[0] - a[0]));
                    int y = root - rise;
                    float center = y - (thickness - 1) * .5f;
                    int rule = Math.round((center - staffTop) / gap);
                    int depth = rule >= 0 && rule <= 4 && Math.abs(center - staffTop - rule * gap) <= .24f * gap
                            ? Math.round(gap * .37f) : thickness;
                    if (x < 0 || x >= width || y - depth < 0 || root >= height) return true;
                    int paper = ink[(y - depth) * width + x] & 255;
                    int gapY = (y + root - Math.round(gap * .23f)) / 2;
                    int between = ink[gapY * width + x] & 255;
                    boolean filled = true;
                    for (int d = 0; d < depth; d++) {
                        int tone = ink[(y - d) * width + x] & 255;
                        if (tone > Math.min(paper, between) - 24) filled = false;
                    }
                    if (filled) witnesses++;
                }
                if (witnesses >= (across - start + 1) * .82f) return true;
            }
        }
        return false;
    }

    static boolean connects(byte[] gray, int width, int height, int[] a, int[] b, float gap) {
        return connects(gray, width, height, a, b, gap, 225);
    }

    private static boolean connects(byte[] gray, int width, int height, int[] a, int[] b, float gap, int paperFloor) {
        if (gray == null
                || width < 3
                || height < 3
                || gray.length != (long) width * height
                || a == null
                || b == null
                || a.length != 3
                || b.length != 3
                || !Float.isFinite(gap)
                || gap < 8
                || Math.abs(a[2]) != 1
                || a[2] != b[2]) return false;
        if (a[0] > b[0]) {
            int[] t = a;
            a = b;
            b = t;
        }
        int span = b[0] - a[0];
        if (span < gap * 2 || span > gap * 5 || Math.abs(b[1] - a[1]) > gap * .75f) return false;
        int margin = Math.max(3, Math.round(gap * .3f)), radius = Math.round(gap);
        int reach = Math.max(2, Math.round(gap * .5f));
        boolean[] previous = new boolean[height];
        boolean first = true;
        for (int x = a[0] + margin; x <= b[0] - margin; x++) {
            int expected = Math.round(a[1] + (b[1] - a[1]) * (x - a[0]) / (float) span);
            if (x < 1
                    || x >= width - 1
                    || expected - radius - reach < 0
                    || expected + radius + reach >= height) return false;
            int[] values = new int[radius * 2 + 1];
            for (int d = -radius; d <= radius; d++)
                values[d + radius] = gray[(expected + d) * width + x] & 255;
            java.util.Arrays.sort(values);
            int paper = values[values.length * 4 / 5];
            if (paper < paperFloor) return false;
            int limit = Math.min(205, paper - 30);
            boolean[] current = new boolean[height];
            boolean any = false;
            for (int y = expected - reach; y <= expected + reach; y++) {
                if ((gray[(y - 1) * width + x] & 255) >= limit
                        || (gray[y * width + x] & 255) >= limit
                        || (gray[(y + 1) * width + x] & 255) >= limit) continue;
                int top = y, bottom = y;
                while (top > y - radius && (gray[(top - 1) * width + x] & 255) < limit) top--;
                while (bottom < y + radius && (gray[(bottom + 1) * width + x] & 255) < limit)
                    bottom++;
                int thickness = bottom - top + 1;
                if (thickness < Math.max(4, Math.ceil(gap * .25f)) || thickness > gap * .8f)
                    continue;
                if (first || previous[y - 1] || previous[y] || previous[y + 1]) {
                    current[y] = true;
                    any = true;
                }
            }
            if (!any) return false;
            previous = current;
            first = false;
        }
        return !first;
    }

    /**
     * A printed rule can extend a raw shaft beyond its actual beam root. Resolve only that
     * bounded contact, using independently attached shafts, an existing exclusive rail count,
     * and a straight ink corridor. The ordinary continuous-path contract above stays unchanged.
     */
    static boolean connectsAfterRuleContact(byte[] gray, int w, int h, int[] a, int[] b,
            float aHeadY, float bHeadY, float gap, float staffTop, StaffPitchTrack track) {
        if (gray == null || gray.length != (long) w * h || w < 3 || h < 3
                || a == null || b == null || a.length != 3 || b.length != 3
                || Math.abs(a[2]) != 1 || a[2] != b[2] || !Float.isFinite(gap + staffTop + aHeadY + bHeadY)
                || gap < 8 || Math.abs(aHeadY - bHeadY) > gap * 2) return false;
        for (int i = 0; i < 2; i++) {
            int[] stem = i == 0 ? a : b;
            float head = i == 0 ? aHeadY : bHeadY;
            float length = (stem[1] - head) * stem[2];
            if (stem[0] < 1 || stem[0] >= w - 1 || stem[1] < 1 || stem[1] >= h - 1
                    || length < gap * 2.3f || length > gap * 5.5f) return false;
        }
        boolean contactA = ruleContact(gray, w, h, a, gap, staffTop, track);
        boolean contactB = ruleContact(gray, w, h, b, gap, staffTop, track);
        if (!contactA && !contactB) return false;
        // Stay inside the existing .35-gap primary-root envelope so a second rail cannot replace it.
        int maximum = (int) Math.floor(gap * .30f);
        for (int da = 0; da <= (contactA ? maximum : 0); da++)
            for (int db = 0; db <= (contactB ? maximum : 0); db++) {
                if (da == 0 && db == 0) continue;
                int[] own = {a[0], a[1] - a[2] * da, a[2]};
                int[] pair = {b[0], b[1] - b[2] * db, b[2]};
                if (connects(gray, w, h, own, pair, gap)
                        && straightRoot(gray, w, h, own, pair, gap)
                        && PairedGraceBeamInk.countSinglePrinted(
                                gray, w, h, own, pair, gap, staffTop, track) == 1) return true;
            }
        return false;
    }

    private static boolean ruleContact(byte[] g, int w, int h, int[] stem, float gap,
            float top, StaffPitchTrack track) {
        float[] frame = track == null ? new float[] {top + 4 * gap, gap} : track.at(stem[0]);
        if (frame == null || !Float.isFinite(frame[0] + frame[1]) || frame[1] < gap * .8f
                || frame[1] > gap * 1.2f) return false;
        top = frame[0] - 4 * frame[1];
        int line = Math.round((stem[1] - top) / frame[1]);
        if (line < 0 || line > 4 || Math.abs(stem[1] - top - line * frame[1]) > gap * .30f)
            return false;
        int witnessedLines = 0;
        for (int k = 0; k < 5; k++) {
            int sides = 0;
            for (int side : new int[] {-1, 1}) {
                boolean seen = false;
                for (int distance : new int[] {2, 3}) {
                    int x = stem[0] + side * Math.round(gap * distance);
                    if (x < 1 || x >= w - 1) continue;
                    float[] local = track == null ? frame : track.at(x);
                    if (local == null) continue;
                    int y = Math.round(local[0] - (4 - k) * local[1]);
                    if (y < 3 || y >= h - 3) continue;
                    for (int dy = -2; dy <= 2; dy++)
                        if ((g[(y + dy) * w + x] & 255) < 165) seen = true;
                }
                if (seen) sides++;
            }
            if (sides == 2) witnessedLines++;
        }
        return witnessedLines >= 3;
    }

    /**
     * The affine corridor must intersect the thick body in every column. A rule may widen one
     * edge of that body at a crossing, so its center is not a reliable rail position there.
     */
    private static boolean straightRoot(byte[] g, int w, int h, int[] a, int[] b, float gap) {
        if (a[0] > b[0]) { int[] t = a; a = b; b = t; }
        int span = b[0] - a[0], margin = Math.max(3, Math.round(gap * .3f));
        for (int x = a[0] + margin; x <= b[0] - margin; x++) {
            float root = a[1] + (b[1] - a[1]) * (x - a[0]) / (float) span;
            float expected = root - a[2] * 2;
            int radius = Math.round(gap * .5f), start = -1;
            boolean found = false;
            int bottom = Math.min(h - 2, Math.round(expected) + radius);
            for (int y = Math.max(1, Math.round(expected) - radius); y <= bottom + 1; y++) {
                boolean ink = y <= bottom && (g[y * w + x] & 255) < 205;
                if (ink && start < 0) start = y;
                if (!ink && start >= 0) {
                    int size = y - start;
                    if (size >= Math.max(4, Math.ceil(gap * .25f)) && size <= gap * .8f
                            && expected >= start - 1.5f && expected <= y + .5f)
                        found = true;
                    start = -1;
                }
            }
            if (!found) return false;
        }
        return true;
    }
}
