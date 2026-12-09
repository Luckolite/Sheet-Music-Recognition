// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Counts parallel dark cores joining two independently attached stems. */
final class PairedGraceBeamInk {
    private PairedGraceBeamInk() {}

    private static final float[] CONTRASTS = {.5f, .75f, 1f};
    private static final float[] COMPACT_CONTRASTS = {.5f, .75f};
    private static final float[] COMPACT_PROBES = {.25f, .5f, .75f};
    private static final float[] TIP_INSETS = {.25f, .5f, .75f, 1f};
    private static final float[][] INNER_COMPACT_PROBES = {{.2f, .4f, .6f}, {.4f, .6f, .8f}};

    record ObservedBand(int x, int top, int bottom) {}

    record ObservedPair(
            byte[] gray,
            int width,
            int height,
            int[] first,
            int[] last,
            StaffPitchTrack track,
            java.util.List<ObservedBand> bands) {
        ObservedPair {
            first = first.clone();
            last = last.clone();
            bands = java.util.List.copyOf(bands);
        }

        public int[] first() {
            return first.clone();
        }

        public int[] last() {
            return last.clone();
        }
    }

    /** Collects the ordered evidence for each contrast that proves exactly two cores. */
    static java.util.List<ObservedPair> observeDoubleBands(
            byte[] gray,
            int w,
            int h,
            int[] a,
            int[] b,
            float gap,
            float staffTop,
            StaffPitchTrack track) {
        if (gray == null
                || a == null
                || b == null
                || a.length != 3
                || b.length != 3
                || w < 3
                || h < 3
                || gray.length != (long) w * h
                || !Float.isFinite(gap)
                || gap < 4
                || !Float.isFinite(staffTop)
                || a[0] < 1
                || b[0] >= w - 1
                || a[0] >= b[0]
                || a[1] < 0
                || a[1] >= h
                || b[1] < 0
                || b[1] >= h
                || Math.abs(a[2]) != 1
                || a[2] != b[2]
                || (long) b[0] - a[0] + 1 > gap * 40) return java.util.List.of();
        int span = b[0] - a[0];
        float edge = Math.min(.2f, Math.max(2, Math.round(gap * .15f)) / (float) span);
        float[] columns = {edge, .25f, .5f, .75f, 1 - edge};
        int[] tones = new int[columns.length];
        var results = new java.util.ArrayList<ObservedPair>();
        var bands = new java.util.ArrayList<ObservedBand>(10);
        for (float fraction : CONTRASTS) {
            bands.clear();
            int count = countAtContrast(
                    gray, w, h, a, b, gap, fraction, 2.2f, columns, staffTop, track,
                    false, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, 2, 2, tones, bands);
            if (count == 2 && bands.size() == 10)
                results.add(new ObservedPair(gray, w, h, a, b, track, bands));
        }
        return java.util.List.copyOf(results);
    }

    record ClosedDoubleBeam(float slope, float axis, int top, int bottom, int ink) {
        float offset(float x) { return (x - axis) * slope; }
    }

    /** Sloped double beams can retain a light seam even when a faint shaft stops optical tracing. */
    static ClosedDoubleBeam closedDownstemQuartet(byte[] gray, byte[] source, int width, int height,
            float[] xs, float[] ys, float gap) {
        return closedDownstemQuartet(gray, source, width, height, xs, ys, gap, false);
    }

    static ClosedDoubleBeam closedDownstemQuartet(byte[] gray, byte[] source, int width, int height,
            float[] xs, float[] ys, float gap, boolean widerOpening) {
        if (gray == null || source == null || gray.length != (long) width * height
                || source.length != gray.length || xs.length != 4 || ys.length != 4
                || gap < 11 || gap > 29) return null;
        for (int i = 0; i < xs.length; i++)
            if (!Float.isFinite(xs[i]) || !Float.isFinite(ys[i]) || ys[i] < 0 || ys[i] >= height) return null;
        int left = Math.round(xs[0] - gap * .54f), right = Math.round(xs[3] - gap * .54f);
        if (right - left < gap * 4 || right - left > gap * 7 || left < gap
                || right + gap >= width) return null;
        if (widerOpening && (xs[1] - xs[0] <= gap * 2.75f
                || xs[2] - xs[1] > gap * 1.9f || xs[3] - xs[2] > gap * 1.9f)) return null;
        for (int i = 1; i < xs.length; i++) {
            float maxGap = gap * (widerOpening && i == 1 ? 3.4f : 2.75f);
            if (xs[i] - xs[i - 1] < gap * 1.06f || xs[i] - xs[i - 1] > maxGap) return null;
        }
        var normalized = downstemQuartetPlane(gray, width, height, xs, ys, gap, left, right);
        if (normalized == null || source == gray) return normalized;
        var original = downstemQuartetPlane(source, width, height, xs, ys, gap, left, right);
        return original != null && Math.abs(original.slope - normalized.slope) <= .10f
                        && Math.abs(original.top - normalized.top) < gap * .23f
                        && Math.abs(original.bottom - normalized.bottom) < gap * .23f
                ? normalized : null;
    }

    /** A local rest can sit above a shorter downstem group with a faded terminal rail. */
    static ClosedDoubleBeam closedDownstemRestTrio(byte[] prepared, byte[] original,
            int width, int height, float[] xs, float[] ys, float gap) {
        if (prepared == null || original == null || prepared == original
                || prepared.length != (long) width * height || original.length != prepared.length
                || xs.length != 3 || ys.length != 3 || gap < 14 || gap > 27) return null;
        int left = Math.round(xs[0] - gap * .54f), right = Math.round(xs[2] - gap * .54f);
        if (left < gap || right + gap >= width || right - left < gap * 3.9f
                || right - left > gap * 5.4f) return null;
        var ready = downstemQuartetPlane(prepared, width, height, xs, ys, gap, left, right);
        if (ready == null) return null;
        var raw = downstemQuartetPlane(original, width, height, xs, ys, gap, left, right);
        if (raw == null || Math.abs(raw.slope - ready.slope) > .08f
                || Math.abs(raw.top - ready.top) > gap * .20f
                || Math.abs(raw.bottom - ready.bottom) > gap * .20f) return null;
        int readyInner = Math.round(ready.top + (ready.bottom - ready.top) * .25f);
        int rawInner = Math.round(raw.top + (raw.bottom - raw.top) * .25f);
        return quartetShaftsReach(prepared, width, xs, ys, gap, ready.axis, ready.slope, readyInner, 3)
                && quartetShaftsReach(original, width, xs, ys, gap, raw.axis, raw.slope, rawInner, 3)
                ? ready : null;
    }


    /** A closed printed quartet can survive preparation with a thinner, intermittent seam. */
    static boolean corroboratesNarrowedQuartetSeam(byte[] gray, int width, int height,
            float[] xs, float[] ys, float gap, ClosedDoubleBeam raw) {
        if (raw == null || gray == null || gray.length != (long) width * height) return false;
        int left = Math.round(xs[0] - gap * .54f), right = Math.round(xs[3] - gap * .54f);
        int inner = raw.top + Math.round((raw.bottom - raw.top) * .25f);
        int outer = raw.bottom - Math.round((raw.bottom - raw.top) * .25f);
        if (!closedQuartetRails(gray, width, left, right, gap, raw.axis, raw.slope, inner, outer, 150)
                || !quartetShaftsReach(gray, width, xs, ys, gap, raw.axis, raw.slope, inner)) return false;
        int trim = Math.round(gap * .22f);
        for (int i = 1; i < xs.length; i++) {
            int start = Math.round(xs[i - 1] - gap * .54f) + trim;
            int end = Math.round(xs[i] - gap * .54f) - trim;
            int separators = 0;
            for (int x = start; x <= end; x++) {
                int shift = Math.round(raw.offset(x));
                int a = (gray[(inner + shift) * width + x] & 255);
                int b = (gray[(outer + shift) * width + x] & 255);
                int light = 0;
                for (int row = inner + trim; row <= outer - trim; row++)
                    light = Math.max(light, gray[(row + shift) * width + x] & 255);
                if (light >= Math.max(a, b) + 30) separators++;
            }
            if (separators < (end - start + 1) * .41f) return false;
        }
        return true;
    }

    /** The printed seam can be filled in the middle while both outer bridges remain separate. */
    static boolean closedMiddleSeamQuartet(byte[] prepared, byte[] original,
            int width, int height, float[] xs, float[] ys, float gap) {
        if (prepared == original) return false;
        var raw = closedDownstemQuartet(original, original, width, height, xs, ys, gap);
        if (raw == null) return false;
        int left = Math.round(xs[0] - gap * .54f), right = Math.round(xs[3] - gap * .54f);
        int inset = Math.round((raw.bottom - raw.top) * .25f);
        int inner = raw.top + inset, outer = raw.bottom - inset;
        // The upper rail can meet a staff rule after preparation. The original
        // must still close both rails, and the prepared lower rail must also close.
        if (!quartetRail(prepared, width, left, right, gap, raw.axis, raw.slope, inner, 150, false)
                || !quartetRail(prepared, width, left, right, gap, raw.axis, raw.slope, outer, 150, true)
                || !quartetShaftsReach(prepared, width, xs, ys, gap, raw.axis, raw.slope, inner, 3))
            return false;

        int trim = Math.round(gap * .22f);
        for (int bridge = 1; bridge < 4; bridge++) {
            int start = Math.round(xs[bridge - 1] - gap * .54f) + trim;
            int end = Math.round(xs[bridge] - gap * .54f) - trim;
            byte[] plane = bridge == 2 ? original : prepared;
            int contrast = bridge == 2 ? 12 : 30;
            int separators = 0;
            for (int x = start; x <= end; x++) {
                int shift = Math.round(raw.offset(x)), light = 0;
                int a = plane[(inner + shift) * width + x] & 255;
                int b = plane[(outer + shift) * width + x] & 255;
                for (int row = inner + trim; row <= outer - trim; row++)
                    light = Math.max(light, plane[(row + shift) * width + x] & 255);
                if (light >= Math.max(a, b) + contrast) separators++;
            }
            if (separators < (end - start + 1) * (bridge == 2 ? .60f : .72f)) return false;
        }
        return true;
    }

    record ClosedSingleBeam(int left, int right, float axis, float slope, int row) {
        float at(float x) { return row + (x - axis) * slope; }
    }

    /** Require one full-depth beam with paper between it and the adjacent double rail. */
    static ClosedSingleBeam closedDownstemPair(byte[] ink, int width, int height, float[] xs, float[] ys,
            float gap, ClosedDoubleBeam preceding, float previousHeadX, int strongShafts) {
        int left = Math.round(xs[0] - gap * .54f), right = Math.round(xs[1] - gap * .54f);
        int previous = Math.round(previousHeadX - gap * .54f);
        if (right - left < gap * 1.5f || right - left > gap * 3.4f
                || left - previous < gap * 1.3f || previous < gap || right + gap >= width) return null;
        float axis = (left + right) * .5f;
        int low = Math.round(Math.max(ys[0], ys[1]) + gap * 1.4f);
        int high = Math.round(Math.min(ys[0], ys[1]) + gap * 3.8f);
        int depth = Math.max(2, Math.round(gap * .20f));
        int padding = Math.round(gap * 1.5f);
        if (low < padding || high + padding >= height || low >= high) return null;
        for (int angle = -7; angle <= 7; angle++) {
            float slope = angle * .025f;
            for (int y = low; y <= high; y++) {
                if (!closedQuartetRails(ink, width, left, right, gap, axis, slope, y - depth, y + depth, 145)
                        || !quartetShaftsReach(ink, width, xs, ys, gap, axis, slope, y, strongShafts)) continue;
                if (singlePairPaper(ink, width, previous, left, right, gap, axis, slope, y, preceding))
                    return new ClosedSingleBeam(left, right, axis, slope, y);
            }
        }
        return null;
    }

    /** One descending ribbon and attached heads independently printed in both source planes. */
    static boolean provesSlopedDownstemPair(byte[] ink, byte[] original, int width, int height,
            float[] xs, float[] ys, float gap) {
        int left = Math.round(xs[0] - gap * .54f), right = Math.round(xs[1] - gap * .54f);
        if (right - left < gap * 2.5f || right - left > gap * 4.2f
                || left < gap || right + gap >= width) return false;
        float axis = (left + right) * .5f;
        int depth = Math.max(2, Math.round(gap * .16f));
        int padding = Math.round(gap * 2.8f);
        for (int angle = 7; angle <= 13; angle++) {
            float slope = angle * .04f;
            float low = 0, high = height;
            for (int i = 0; i < 2; i++) {
                float headY = i == 1 && ys.length == 3 ? Math.max(ys[1], ys[2]) : ys[i];
                float head = headY - (xs[i] - gap * .54f - axis) * slope;
                low = Math.max(low, head + gap * 1.6f);
                high = Math.min(high, head + gap * 6.0f);
            }
            if (low < padding || high + padding >= height) continue;
            for (int y = Math.round(low); y <= high; y++) {
                if (slopedDownstemRail(ink, width, left, right, xs, ys, gap, axis, slope, y, depth)
                        && slopedDownstemRail(original, width, left, right, xs, ys, gap, axis, slope, y, depth))
                    return true;
            }
        }
        return false;
    }

    private static boolean slopedDownstemRail(byte[] ink, int width, int left, int right,
            float[] xs, float[] ys, float gap, float axis, float slope, int y, int depth) {
        if (!closedQuartetRails(ink, width, left, right, gap, axis, slope, y - depth, y + depth, 145)
                || !quartetShaftsReach(ink, width, xs, ys, gap, axis, slope, y, 2)) return false;
        // Reject a second parallel ribbon toward the heads. Thin staff rules cross this slope only briefly.
        int from = left + depth * 2, to = right - depth * 2;
        for (int offset = Math.round(gap * .65f); offset <= Math.round(gap * 1.32f); offset++) {
            int dark = 0;
            for (int x = from; x <= to; x++) {
                int row = Math.round(y - offset + (x - axis) * slope);
                if (Math.max(ink[(row - depth) * width + x] & 255,
                        ink[(row + depth) * width + x] & 255) < 150) dark++;
            }
            if (dark >= .74f * (to - from + 1)) return false;
        }
        return true;
    }

    /** A grace-shaped model island inside a full rail has no independent oval or shaft contour. */
    static boolean ownsGraceAlias(byte[] ink, int width, float x, float y, float gap, ClosedSingleBeam beam) {
        if (!Float.isFinite(x + y) || x - beam.left() < gap * .80f || beam.right() - x < gap * .47f
                || Math.abs(y - beam.at(x)) > gap * .33f) return false;
        int from = Math.round(x - gap * .55f), to = Math.round(x + gap * .20f);
        int cap = Math.round(gap * .72f), clear = Math.round(gap * .57f);
        int firstTop = 0, firstBottom = 0;
        for (int col = from; col <= to; col++) {
            int row = Math.round(beam.at(col));
            if (row - cap - clear < 0 || row + cap + clear >= ink.length / width
                    || (ink[row * width + col] & 255) >= 155) return false;
            int top = row, bottom = row;
            while (top > row - cap && (ink[(top - 1) * width + col] & 255) < 165) top--;
            while (bottom < row + cap && (ink[(bottom + 1) * width + col] & 255) < 165) bottom++;
            if (bottom - top < gap * .56f || bottom - top > gap * 1.06f) return false;
            if (col == from) {
                firstTop = top - row;
                firstBottom = bottom - row;
            } else if (Math.abs(top - row - firstTop) > gap * .22f
                    || Math.abs(bottom - row - firstBottom) > gap * .22f) return false;
            for (int d = 3; d <= clear; d++) {
                if ((ink[(top - d) * width + col] & 255) < 171
                        || (ink[(bottom + d) * width + col] & 255) < 171) return false;
            }
        }
        return true;
    }

    private static boolean singlePairPaper(byte[] ink, int width, int previous, int left, int right,
            float gap, float axis, float slope, int rail, ClosedDoubleBeam preceding) {
        int margin = Math.round(gap * .30f), clear = Math.round(gap * .87f), pair = 0, corridor = 0;
        for (int x = left + margin; x <= right - margin; x++) {
            int y = Math.round(rail + (x - axis) * slope);
            if ((ink[(y - clear) * width + x] & 255) > 145
                    && (ink[(y + clear) * width + x] & 255) > 145) pair++;
        }
        for (int x = previous + margin; x <= left - margin; x++) {
            int from = Math.round(Math.min(preceding.top() + preceding.offset(x),
                    rail + (x - axis) * slope - gap * .4f));
            int to = Math.round(Math.max(preceding.bottom() + preceding.offset(x),
                    rail + (x - axis) * slope + gap * .4f));
            int dark = 0;
            for (int y = from; y <= to; y++) if ((ink[y * width + x] & 255) < 145) dark++;
            if (dark < gap * .34f) corridor++;
        }
        return pair >= (right - left - 2 * margin + 1) * .72f
                && corridor >= (left - previous - 2 * margin + 1) * .62f;
    }

    private static ClosedDoubleBeam downstemQuartetPlane(byte[] gray, int width, int height,
            float[] xs, float[] ys, float gap, int left, int right) {
        float axis = (left + right) * .5f;
        int margin = Math.round(gap * .28f);
        int[] columns = new int[16];
        for (int i = 0; i < columns.length; i++)
            columns[i] = Math.round(left + margin + (right - left - 2 * margin) * i / 15f);
        var profile = new int[Math.round(gap * 6) + 2];
        var sorted = new int[profile.length];
        ClosedDoubleBeam best = null;
        int bestContrast = 0;
        for (int angle = -26; angle <= 26; angle++) {
            float slope = angle * .015f;
            float low = -Float.MAX_VALUE, high = Float.MAX_VALUE;
            for (int i = 0; i < xs.length; i++) {
                float stem = xs[i] - gap * .54f;
                float base = ys[i] - (stem - axis) * slope;
                low = Math.max(low, base + gap * .90f);
                high = Math.min(high, base + gap * 5.90f);
            }
            int start = Math.round(low), rows = Math.round(high) - start + 1;
            int vertical = Math.round(gap * 2);
            if (rows < gap || start - vertical < 0 || start + rows + vertical >= height) continue;
            int darkest = 255;
            for (int i = 0; i < rows; i++) {
                int a = 0, b = 0;
                for (int j = 0; j < columns.length; j++) {
                    int x = columns[j], y = Math.round(start + i + (x - axis) * slope);
                    int tone = gray[y * width + x] & 255;
                    if (j < 8) a += tone;
                    else b += tone;
                }
                int tone = Math.max(a, b) / 8;
                profile[i] = tone;
                sorted[i] = tone;
                darkest = Math.min(darkest, tone);
            }
            java.util.Arrays.sort(sorted, 0, rows);
            int range = sorted[(int) (rows * .80f)] - darkest;
            if (range < 42) continue;
            int cutoff = Math.round(darkest + range * .30f);
            int first = -1, firstEnd = -1, second = -1, secondEnd = -1, runs = 0;
            for (int i = 0; i < rows;) {
                if (profile[i] > cutoff) {
                    i++;
                    continue;
                }
                int from = i++;
                while (i < rows && profile[i] <= cutoff) i++;
                if (i - from < gap * .27f) continue;
                if (++runs == 1) { first = from; firstEnd = i; }
                if (runs == 2) { second = from; secondEnd = i; }
            }
            if (runs != 2 || firstEnd - first > gap * 1.09f || secondEnd - second > gap * 1.09f
                    || second <= firstEnd || second - firstEnd > gap * .43f) continue;
            int innerRail = (first + firstEnd - 1) / 2, outerRail = (second + secondEnd - 1) / 2;
            if (outerRail - innerRail < gap * .48f || outerRail - innerRail > gap * 1.2f) continue;
            int seam = 0, a = 255, b = 255;
            for (int i = first; i < firstEnd; i++) a = Math.min(a, profile[i]);
            for (int i = firstEnd; i < second; i++) seam = Math.max(seam, profile[i]);
            for (int i = second; i < secondEnd; i++) b = Math.min(b, profile[i]);
            int contrast = seam - Math.max(a, b);
            if (contrast <= bestContrast || contrast < range * .25f) continue;
            if (!closedQuartetRails(gray, width, left, right, gap, axis, slope,
                            start + innerRail, start + outerRail, cutoff)
                    || !quartetShaftsReach(gray, width, xs, ys, gap, axis, slope, start + innerRail)) continue;
            best = new ClosedDoubleBeam(slope, axis, start + first, start + secondEnd - 1, cutoff);
            bestContrast = contrast;
        }
        return best;
    }

    private static boolean closedQuartetRails(byte[] gray, int width, int left, int right, float gap,
            float axis, float slope, int first, int second, int cutoff) {
        return quartetRail(gray, width, left, right, gap, axis, slope, first, cutoff, true)
                && quartetRail(gray, width, left, right, gap, axis, slope, second, cutoff, true);
    }

    private static boolean quartetRail(byte[] gray, int width, int left, int right, float gap,
            float axis, float slope, int y, int cutoff, boolean closed) {
        int inner = Math.round(gap * .22f);
        if (closed) {
            int outer = Math.round(gap * .55f);
            int a = left - outer, b = right + outer;
            if ((gray[Math.round(y + (a - axis) * slope) * width + a] & 255) <= cutoff
                    || (gray[Math.round(y + (b - axis) * slope) * width + b] & 255) <= cutoff)
                return false;
        }
        int hits = 0;
        for (int x = left + inner; x <= right - inner; x++) {
            int row = Math.round(y + (x - axis) * slope);
            if ((gray[row * width + x] & 255) <= cutoff + 9) hits++;
        }
        return hits >= (right - left - 2 * inner + 1) * (closed ? .89f : .95f);
    }

    private static boolean quartetShaftsReach(byte[] gray, int width, float[] xs, float[] ys, float gap,
            float axis, float slope, int rail) {
        return quartetShaftsReach(gray, width, xs, ys, gap, axis, slope, rail, 2);
    }

    private static boolean quartetShaftsReach(byte[] gray, int width, float[] xs, float[] ys, float gap,
            float axis, float slope, int rail, int minimumStrong) {
        int halo = Math.max(2, Math.round(gap * .23f)), shift = Math.round(gap * .20f);
        int strong = 0;
        for (int i = 0; i < xs.length; i++) {
            int center = Math.round(xs[i] - gap * .54f), start = Math.round(ys[i] + gap * .40f);
            int end = Math.round(rail + (center - axis) * slope - gap * .14f);
            if (end - start < gap * .7f) return false;
            float best = 0;
            for (int x = center - shift; x <= center + shift; x++) {
                int hits = 0;
                for (int row = start; row < end; row++) {
                    int at = row * width + x, tone = gray[at] & 255;
                    if (tone < 195 && Math.max(gray[at - halo] & 255, gray[at + halo] & 255) - tone >= 9)
                        hits++;
                }
                best = Math.max(best, hits / (float) (end - start));
            }
            if (best < .21f) return false;
            if (best >= .45f) strong++;
        }
        return strong >= minimumStrong;
    }


    static int count(byte[] gray, int width, int height, int[] a, int[] b, float gap) {
        return count(gray, width, height, a, b, gap, 1.5f, 3f, Float.NaN, null);
    }

    static int countFullSize(byte[] gray, int width, int height, int[] a, int[] b, float gap) {
        return count(gray, width, height, a, b, gap, 2.2f, 3f, Float.NaN, null);
    }

    /** Full-size written rails may join neighboring pitches across five staff gaps.
     * Every accepted core still crosses all five existing shaft-to-shaft probes. */
    static int countPrintedSize(byte[] gray, int width, int height, int[] a, int[] b, float gap) {
        return count(gray, width, height, a, b, gap, 2.2f, 5f, Float.NaN, null);
    }

    static int countPrintedSize(
            byte[] gray,
            int width,
            int height,
            int[] a,
            int[] b,
            float gap,
            float staffTop,
            StaffPitchTrack track) {
        return count(gray, width, height, a, b, gap, 2.2f, 5f, staffTop, track);
    }

    /** Confirm full-size rails against the independent local printed rules. */
    static int countFullSize(
            byte[] gray, int width, int height, int[] a, int[] b, float gap, float staffTop) {
        return count(gray, width, height, a, b, gap, 2.2f, 3f, staffTop, null);
    }

    static int countFullSize(
            byte[] gray,
            int width,
            int height,
            int[] a,
            int[] b,
            float gap,
            float staffTop,
            StaffPitchTrack track) {
        return count(gray, width, height, a, b, gap, 2.2f, 3f, staffTop, track);
    }

    /** Five freestanding probes beyond independently transported full-size shafts. */
    static int countTransported(
            byte[] gray,
            int width,
            int height,
            int[] a,
            int[] b,
            float gap,
            float staffTop,
            StaffPitchTrack track) {
        if (gray == null
                || width <= 0
                || height <= 0
                || gray.length != (long) width * height
                || track == null
                || !track.verified()
                || a == null
                || b == null
                || a.length != 3
                || b.length != 3
                || !Float.isFinite(gap)
                || gap < 4
                || gap > Math.min(width, height) * .25f
                || a[0] < 1
                || a[0] >= width - 1
                || b[0] < 1
                || b[0] >= width - 1
                || a[1] < 0
                || a[1] >= height
                || b[1] < 0
                || b[1] >= height
                || Math.abs(a[2]) != 1
                || a[2] != b[2]) return 0;
        int span = Math.abs(a[0] - b[0]);
        if (span < gap * .95f || span > gap * 3 || Math.abs(a[1] - b[1]) > gap * .75f) return 0;
        int sample = Math.max(4, Math.round(gap));
        float slopeA = (track.at(a[0] + sample)[0] - track.at(a[0] - sample)[0]) / (2 * sample);
        float slopeB = (track.at(b[0] + sample)[0] - track.at(b[0] - sample)[0]) / (2 * sample);
        float axis = b[0] > a[0] ? 1 : -1;
        float near = (2 + Math.max(0, slopeA * a[2] * axis * gap * 2.2f)) / span;
        float far = 1 - (2 + Math.max(0, -slopeB * b[2] * axis * gap * 2.2f)) / span;
        if (near >= .25f || far <= .75f) return 0;
        float[] probes = {near, .25f, .5f, .75f, far};
        int[] tones = new int[probes.length];
        int maximum = 0;
        for (float fraction : CONTRASTS) {
            int count = countAtContrast(
                    gray, width, height, a, b, gap, fraction, 2.2f, probes, staffTop, track, tones);
            if (count == 3) return 3;
            maximum = Math.max(maximum, count);
        }
        return maximum;
    }

    static int countSinglePrinted(
            byte[] gray,
            int width,
            int height,
            int[] a,
            int[] b,
            float gap,
            float staffTop,
            StaffPitchTrack track) {
        if (gray == null || a == null || b == null || gap < 4 || a[2] != b[2]) return 0;
        int span = Math.abs(a[0] - b[0]);
        if (span < gap * .95f || span > gap * 5 || Math.abs(a[1] - b[1]) > gap * .75f) return 0;
        float edge = Math.min(.2f, Math.max(2, Math.round(gap * .15f)) / (float) span);
        float[] columns = {edge, .25f, .5f, .75f, 1 - edge};
        int[] tones = new int[columns.length];
        for (float fraction : CONTRASTS)
            if (countAtContrast(
                            gray,
                            width,
                            height,
                            a,
                            b,
                            gap,
                            fraction,
                            2.2f,
                            columns,
                            staffTop,
                            track,
                            false,
                            Float.POSITIVE_INFINITY,
                            Float.POSITIVE_INFINITY,
                            1,
                            1,
                            tones,
                            null)
                    == 1) return 1;
        return 0;
    }

    private static int count(
            byte[] gray,
            int width,
            int height,
            int[] a,
            int[] b,
            float gap,
            float inside,
            float maximumSpan,
            float staffTop,
            StaffPitchTrack track) {
        if (gray == null || a == null || b == null || gap < 4 || a[2] != b[2]) return 0;
        int span = Math.abs(a[0] - b[0]);
        // Compact ornaments can rise one staff space between their stems. The
        // sampled cores below must still follow that same slope at every column.
        float maximumRise = inside == 1.5f ? gap : gap * .75f;
        if (span < gap * .95f || span > gap * maximumSpan || Math.abs(a[1] - b[1]) > maximumRise)
            return 0;
        int maximum = 0;
        // Keep the full-size probes beyond the shaft as the printed staff scales.
        float edge =
                Math.min(.2f, (inside == 1.5f ? 2f : Math.max(2, Math.round(gap * .15f))) / span);
        float[] probes =
                inside == 1.5f
                        ? COMPACT_PROBES
                        : new float[] {edge, .25f, .5f, .75f, 1 - edge};
        int[] tones = new int[probes.length];
        for (float fraction : CONTRASTS) {
            int count =
                    countAtContrast(
                            gray, width, height, a, b, gap, fraction, inside, probes, staffTop,
                            track, tones);
            if (count == 3 || (count > 0 && inside == 1.5f)) return count;
            maximum = Math.max(maximum, count);
        }
        // A full-size junction can blur the first freestanding witness into the shaft.
        // Move both end witnesses one core pixel inward, retaining all five columns
        // and accepting only three independently separated parallel printed rails.
        if (maximum == 0 && inside > 1.5f && span >= gap * 1.5f) {
            float inset = Math.min(.2f, Math.max(3, Math.round(gap * .22f)) / (float) span);
            // The three middle windows keep their geometry.
            if (inset != edge) {
                probes[0] = inset;
                probes[4] = 1 - inset;
                tones[0] = 0;
                tones[4] = 0;
            }
            for (float fraction : CONTRASTS) {
                int count =
                        countAtContrast(
                                gray, width, height, a, b, gap, fraction, inside, probes, staffTop,
                                track, false, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY,
                                3, 3, tones, null);
                if (count == 3) return 3;
            }
        }
        if (maximum != 0 || inside != 1.5f || !compactProbeSpan(a, b)) return maximum;
        // A compact blurred pair can close the white channel close to one stem.
        // Require three separated, aligned double cores on the clear inner side;
        // this path is not used for full-size notes or very short connectors.
        float parallelTolerance = Math.max(1, gap * .12f);
        for (float[] columns : INNER_COMPACT_PROBES) {
            java.util.Arrays.fill(tones, 0);
            for (float fraction : COMPACT_CONTRASTS) {
                int count =
                        countAtContrast(
                                gray, width, height, a, b, gap, fraction, inside, columns,
                                staffTop, track, tones);
                if (count == 2) return count;
            }
        }
        // Integer-spaced witnesses must also preserve the distance between both rails.
        {
            float step = (float) Math.floor(span * .2f) / span;
            for (float[] columns :
                    new float[][] {
                        {step, 2 * step, 3 * step}, {1 - 3 * step, 1 - 2 * step, 1 - step}
                    }) {
                java.util.Arrays.fill(tones, 0);
                for (float fraction : COMPACT_CONTRASTS) {
                    int count =
                            countAtContrast(
                                    gray, width, height, a, b, gap, fraction, inside, columns,
                                    staffTop, track, true, parallelTolerance,
                                    Float.POSITIVE_INFINITY, 2, 2, tones, null);
                    if (count == 2) return count;
                }
            }
        }
        // A blurred junction may leave a clear channel on only one side.
        // Three disjoint strips must still prove two consistently spaced rails.
        {
            int step = Math.max(3, (int) Math.ceil(gap * .2f));
            int lastOffset = span - 3 - 2 * step;
            float[] columns = new float[3];
            int[] slidingTones = lastOffset >= 3 ? new int[span - 2] : null;
            for (int offset = 3; offset <= lastOffset; offset++) {
                for (int probe = 0; probe < columns.length; probe++) {
                    int position = offset + probe * step;
                    columns[probe] = position / (float) span;
                    tones[probe] = slidingTones[position];
                }
                float previousFraction = 0;
                for (int contrastStep = 4; contrastStep <= 12; contrastStep++) {
                    float fraction = contrastStep / 16f;
                    // A failed scan stays failed when every measured window
                    // keeps the same integer cutoff.
                    if (previousFraction != 0
                            && sameCutoff(tones[0], previousFraction, fraction)
                            && sameCutoff(tones[1], previousFraction, fraction)
                            && sameCutoff(tones[2], previousFraction, fraction)) continue;
                    int count =
                            countAtContrast(
                                    gray,
                                    width,
                                    height,
                                    a,
                                    b,
                                    gap,
                                    fraction,
                                    inside,
                                    columns,
                                    staffTop,
                                    track,
                                    true,
                                    parallelTolerance,
                                    parallelTolerance,
                                    2,
                                    2,
                                    tones,
                                    null);
                    if (count == 2) return count;
                    previousFraction = fraction;
                }
                for (int probe = 0; probe < columns.length; probe++)
                    slidingTones[offset + probe * step] = tones[probe];
            }
        }
        // A returning slur can extend one stem beyond its actual beam tip.
        // Retry bounded inward tip positions only for compact ornaments; every
        // accepted position still proves separate parallel cores at three columns.
        int[] first = a.clone(), last = b.clone();
        for (float inset : TIP_INSETS) {
            int shift = Math.round(gap * inset);
            for (int side = 0; side < 2; side++) {
                first[1] = side == 0 ? a[1] - a[2] * shift : a[1];
                last[1] = side == 1 ? b[1] - b[2] * shift : b[1];
                if (Math.abs(first[1] - last[1]) > gap) continue;
                java.util.Arrays.fill(tones, 0);
                for (float fraction : COMPACT_CONTRASTS) {
                    int count =
                            countAtContrast(
                                    gray, width, height, first, last, gap, fraction, inside,
                                    probes, staffTop, track, tones);
                    if (count >= 2) return count;
                }
            }
        }
        return maximum;
    }

    // Each three-pixel core witness must sample pixels independent of its neighbors.
    private static boolean compactProbeSpan(int[] a, int[] b) {
        for (float[] probes : INNER_COMPACT_PROBES) {
            int previous = -1;
            for (float f : probes) {
                int x = Math.round(a[0] + (b[0] - a[0]) * f);
                if (Math.abs(x - a[0]) < 2
                        || Math.abs(x - b[0]) < 2
                        || previous >= 0 && Math.abs(x - previous) < 3) return false;
                previous = x;
            }
        }
        return true;
    }

    private static int countAtContrast(
            byte[] gray, int width, int height, int[] a, int[] b, float gap, float fraction,
            float inside, float[] columns, float staffTop, StaffPitchTrack track, int[] tones) {
        return countAtContrast(
                gray, width, height, a, b, gap, fraction, inside, columns, staffTop, track,
                false, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, 2, 3, tones, null);
    }

    private static boolean sameCutoff(int tones, float previous, float current) {
        int range = (tones >>> 8) - (tones & 255);
        return Math.round(range * previous) == Math.round(range * current);
    }

    private static int countAtContrast(
            byte[] gray, int width, int height, int[] a, int[] b, float gap, float fraction,
            float inside, float[] columns, float staffTop, StaffPitchTrack track,
            boolean strictParallel, float parallelTolerance, float coreTolerance,
            int minimumCores, int maximumCores, int[] tones,
            java.util.List<ObservedBand> observation) {
        int wanted = 0;
        float firstSeparation = Float.NaN;
        float[] previous = null;
        float firstCore = 0, secondCore = 0;
        float[] cores = null;
        boolean compact = inside == 1.5f;
        boolean hasStaffTop = Float.isFinite(staffTop);
        boolean verifiedTrack = track != null && track.verified();
        int minimumSize = Math.max(3, Math.round(gap * (compact ? .18f : .28f)));
        float maximumSize = gap * (compact ? .6f : .8f);
        double roundedSize = Math.ceil(gap * .4f);
        float minimumSpacing = gap * .3f, maximumSpacing = gap * .9f;
        float alignmentTolerance = gap * .22f;
        boolean compareFirstCores = Float.isFinite(coreTolerance);
        int span = b[0] - a[0], rise = b[1] - a[1];
        float above = (a[2] < 0 ? .35f : inside) * gap;
        float below = (a[2] < 0 ? inside : .35f) * gap;
        for (int probe = 0; probe < columns.length; probe++) {
            float f = columns[probe];
            int x = Math.round(a[0] + span * f);
            float end = a[1] + rise * f;
            int top = Math.max(1, Math.round(end - above));
            int bottom = Math.min(height - 2, Math.round(end + below));
            int packed = tones[probe];
            int threshold, darkest;
            if (packed == 0) {
                threshold = BeamInkThreshold.at(gray, width, height, x, top, bottom, gap);
                darkest = threshold;
                for (int y = top, pixel = top * width + x;
                        darkest > 0 && y <= bottom; y++, pixel += width)
                    darkest = Math.min(darkest, gray[pixel] & 255);
                // A cache belongs to a single probe geometry. Zero means that
                // previous attempts ended before reaching this probe.
                tones[probe] = (threshold << 8) | darkest;
            } else {
                threshold = packed >>> 8;
                darkest = packed & 255;
            }
            threshold = darkest + Math.round((threshold - darkest) * fraction);
            if (threshold == darkest) return 0;
            int requiredCores = wanted == 0 ? minimumCores : wanted;
            int allowedCores = wanted == 0 ? maximumCores : wanted;
            int coreCount = 0, start = -1;
            float[] physical = null;
            for (int y = top, pixel = top * width + x; y <= bottom + 1; y++, pixel += width) {
                boolean ink =
                        y <= bottom
                                && (gray[pixel - 1] & 255) < threshold
                                && (gray[pixel] & 255) < threshold
                                && (gray[pixel + 1] & 255) < threshold;
                if (ink && start < 0) start = y;
                if (!ink && start >= 0) {
                    int size = y - start;
                    if (!(size >= minimumSize && size <= maximumSize)) {
                        start = -1;
                        continue;
                    }
                    boolean staffCandidate = (hasStaffTop || verifiedTrack)
                            && (compact || (size <= roundedSize && exactRoundedCore(
                                    gray, width, height, x, start, y - 1, roundedSize, threshold)));
                    if (staffCandidate
                            && hasStaffTop
                            && LocalPrintedStaffBand.matches(
                                    gray, width, height, x, staffTop, gap, threshold, start,
                                    y - 1)) {
                        start = -1;
                        continue;
                    }
                    if (inside > 1.5f
                            && hasStaffTop
                            && staffCandidate
                            && LocalPrintedStaffBand.matchesRoundedBeyondStem(
                                    gray, width, height, x, staffTop, gap, threshold, start, y - 1,
                                    0, track)) {
                        start = -1;
                        continue;
                    }
                    if (staffCandidate && verifiedTrack) {
                        if (physical == null) physical = track.at(x);
                        if (LocalPrintedStaffBand.matches(
                                        gray,
                                        width,
                                        height,
                                        x,
                                        physical[0] - 4 * physical[1],
                                        physical[1],
                                        threshold,
                                        start,
                                        y - 1)
                                || PrintedRuleInkOwnership.matchesWithNarrowReference(
                                        gray,
                                        width,
                                        height,
                                        x,
                                        start,
                                        y - 1,
                                        physical[0] - 4 * physical[1],
                                        physical[1],
                                        0,
                                        track)) {
                            start = -1;
                            continue;
                        }
                    }
                    if (coreCount == allowedCores) return 0;
                    float core = (start + y - 1) * .5f - end;
                    if (coreCount > 0) {
                        float spacing = core - cores[coreCount - 1];
                        if (spacing < minimumSpacing || spacing > maximumSpacing) return 0;
                        if (strictParallel && wanted != 0
                                && Math.abs(spacing - firstSeparation) > parallelTolerance)
                            return 0;
                    }
                    if (previous != null
                            && Math.abs(core - previous[coreCount]) > alignmentTolerance) return 0;
                    if (compareFirstCores && wanted != 0
                            && Math.abs(core - (coreCount == 0 ? firstCore : secondCore))
                                    > coreTolerance) return 0;
                    if (cores == null) cores = new float[3];
                    cores[coreCount++] = core;
                    if (observation != null) observation.add(new ObservedBand(x, start, y - 1));
                    start = -1;
                }
            }
            if (coreCount < requiredCores) return 0;
            if (strictParallel && wanted == 0) firstSeparation = cores[1] - cores[0];

            // Only the strict two-core sliding probes supply a finite tolerance.
            if (compareFirstCores && wanted == 0) {
                firstCore = cores[0];
                secondCore = cores[1];
            }
            wanted = coreCount;
            float[] current = cores;
            cores = previous;
            previous = current;
        }
        return wanted;
    }

    // A nearby narrow rule cannot supply the mass of a different, wider beam core.
    private static boolean exactRoundedCore(
            byte[] gray,
            int width,
            int height,
            int x,
            int first,
            int last,
            double maximumSize,
            int threshold) {
        int top = first, bottom = last;
        double allowance = maximumSize - (last - first + 1);
        while (top > 0 && (gray[(top - 1) * width + x] & 255) < threshold) {
            top--;
            // The lower edge must grow almost as far to preserve the center.
            if (2L * (first - top) - 1 > allowance) return false;
        }
        while (bottom + 1 < height && (gray[(bottom + 1) * width + x] & 255) < threshold) {
            bottom++;
            if (bottom - top + 1 > maximumSize) return false;
        }
        return Math.abs((top + bottom) - (first + last)) <= 1;
    }
}
