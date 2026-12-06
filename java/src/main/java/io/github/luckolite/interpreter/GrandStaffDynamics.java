// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;

/** Curly braces identify a shared keyboard part, not a square-bracketed ensemble. */
final class GrandStaffDynamics {
    record Pair(PlayingTechniqueDetector.Staff upper, PlayingTechniqueDetector.Staff lower) {}

    static List<Pair> bracedPairs(
            List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures,
            byte[] gray,
            int width,
            int height) {
        return bracedPairs(staffs, measures, gray, width, height, null);
    }

    static List<Pair> bracedPairs(List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures, byte[] gray, int width, int height, byte[] original) {
        List<Pair> result = new ArrayList<>();
        if (gray == null || gray.length != width * height) return result;
        for (int i = 0; i + 1 < staffs.size(); i++) {
            var a = staffs.get(i);
            var b = staffs.get(i + 1);
            if (a.count() != b.count() || b.index() != a.index() + 1) continue;
            float left = 1;
            for (var bar : measures)
                if (bar.top() * height <= a.bottom() && bar.bottom() * height >= b.top())
                    left = Math.min(left, bar.left());
            if (left == 1) continue;
            int x = Math.round(left * width);
            float gap = (a.gap() + b.gap()) * .5f;
            if (hasBrace(gray, width, height, x, a.top(), b.bottom(), gap)
                    || a.count() == 2 && a.index() == 0 && original != null && original != gray
                            && original.length == gray.length
                            && faintBracePair(gray, original, width, height, x, a.top(), b.bottom(), gap))
                result.add(new Pair(a, b));
        }
        return result;
    }

    static PlayingTechniqueDetector.Staff between(List<Pair> pairs, float top, float bottom) {
        for (var pair : pairs)
            if (top > pair.upper.bottom() && bottom < pair.lower.top()) return pair.upper;
        return null;
    }

    /** A dynamic below a braced keyboard belongs to its part, just as one between its staves. */
    static PlayingTechniqueDetector.Staff directionPart(
            List<Pair> pairs, PlayingTechniqueDetector.Staff owner, float top, float bottom) {
        if (!Float.isFinite(top) || !Float.isFinite(bottom) || bottom <= top) return null;
        var between = between(pairs, top, bottom);
        if (between != null) return between;
        if (owner == null) return null;
        PlayingTechniqueDetector.Staff found = null;
        for (var pair : pairs) {
            var lower = pair.lower();
            // Direction ownership may refine curved printed rails by a fraction of a gap.
            // Match their physical row as well as their lane; later systems reuse lane IDs.
            float centers =
                    Math.abs((owner.top() + owner.bottom() - lower.top() - lower.bottom()) * .5f);
            if (owner.index() != lower.index()
                    || owner.count() != lower.count()
                    || centers > Math.max(owner.gap(), lower.gap()) * 1.5f
                    || top <= lower.bottom()) continue;
            if (found != null) return null;
            found = pair.upper();
        }
        return found;
    }

    static boolean hasBrace(
            byte[] gray, int width, int height, int beforeX, float top, float bottom, float gap) {
        int left = Math.max(0, Math.round(beforeX - 14 * gap)), right = Math.min(width, beforeX);
        int y0 = Math.max(0, Math.round(top - gap)),
                y1 = Math.min(height, Math.round(bottom + gap));
        int w = right - left, h = y1 - y0;
        if (w <= 0 || h <= 0) return false;
        boolean[] seen = new boolean[w * h];
        int[] queue = new int[w * h];
        for (int p = 0; p < seen.length; p++) {
            if (seen[p] || (gray[(p / w + y0) * width + p % w + left] & 255) >= 145) continue;
            int n = 1, start = 0;
            queue[0] = p;
            seen[p] = true;
            int minX = p % w, maxX = minX, minY = p / w, maxY = minY;
            while (start < n) {
                int at = queue[start++], x = at % w, y = at / w;
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = x + dx, ny = y + dy;
                        if (nx < 0 || nx >= w || ny < 0 || ny >= h) continue;
                        int next = ny * w + nx;
                        if (!seen[next] && (gray[(ny + y0) * width + nx + left] & 255) < 145) {
                            seen[next] = true;
                            queue[n++] = next;
                        }
                    }
            }
            if (Math.abs(minY + y0 - top) > gap
                    || Math.abs(maxY + y0 - bottom) > gap
                    || maxX - minX < gap * .4
                    || maxX - minX > gap * 2.5) continue;
            double[] sum = new double[3];
            int[] count = new int[3];
            for (int q = 0; q < n; q++) {
                int at = queue[q];
                double fraction = (at / w - minY) / (double) Math.max(1, maxY - minY);
                for (int band = 0; band < 3; band++)
                    if (Math.abs(fraction - (.35 + band * .15)) < .025) {
                        sum[band] += at % w;
                        count[band]++;
                    }
            }
            if (count[0] == 0 || count[1] == 0 || count[2] == 0) continue;
            double a = sum[0] / count[0], mid = sum[1] / count[1], b = sum[2] / count[2];
            // A brace has an outward central cusp and inward shoulders. A bracket is straight.
            if (a - mid > gap * .22 && b - mid > gap * .22 && Math.abs(a - b) < gap * .35)
                return true;
        }
        return braceBesideOpeningRule(gray, width, height, beforeX, top, bottom, gap);
    }

    /**
     * A shared opening rule can touch one brace end, and the cusp can lose a few scan rows.
     * Crop away that separate rule and verify the entire brace contour again.
     */
    static boolean braceBesideOpeningRule(byte[] gray, int width, int height,
            int beforeX, float top, float bottom, float gap) {
        return braceBesideOpeningRule(gray, width, height, beforeX, top, bottom, gap, false);
    }

    static boolean braceBesideOpeningRule(byte[] gray, int width, int height,
            int beforeX, float top, float bottom, float gap, boolean allowSmallRuleGaps) {
        float span = bottom - top;
        if (!Float.isFinite(gap + top + bottom) || gap < 6 || gap > 36
                || span < gap * 8 || span > gap * 27) return false;
        int inkThreshold = 145;
        int rule = openingRule(gray, width, height, beforeX, top, bottom, gap, 0, inkThreshold, gap, 0);
        // A thin scanned rule can drift into the neighboring column.
        if (rule < 0) rule = openingRule(gray, width, height, beforeX, top, bottom, gap, 1, inkThreshold, gap, 0);
        if (rule < 0 && allowSmallRuleGaps)
            rule = openingRule(gray, width, height, beforeX, top, bottom, gap,
                    1, inkThreshold, gap, Math.round(.22f * gap));
        if (rule < 0) {
            // A washed-out opening rule can sit within the quantized first-bar boundary.
            // It still needs the long rule and a separate verified brace contour.
            inkThreshold = 161;
            rule = openingRule(gray, width, height, beforeX, top, bottom, gap,
                    1, inkThreshold, 0, 0);
        }
        if (rule < 0) return false;
        int left = Math.max(0, Math.round(rule - gap * 4));
        int right = Math.min(width, Math.round(rule - gap * .22f));
        int y0 = Math.max(0, Math.round(top - gap * 1.65f));
        int y1 = Math.min(height, Math.round(bottom + gap * 1.65f) + 1);
        int w = right - left, h = y1 - y0;
        if (w <= 0 || h <= 0) return false;
        boolean[] seen = new boolean[w * h];
        int[] queue = new int[seen.length];
        var fragments = new ArrayList<BraceTrace>();
        for (int p = 0; p < seen.length; p++) {
            if (seen[p] || (gray[(p / w + y0) * width + p % w + left] & 255) >= inkThreshold)
                continue;
            int size = 1;
            queue[0] = p;
            seen[p] = true;
            int minX = p % w, maxX = minX, minY = p / w, maxY = minY;
            for (int at = 0; at < size; at++) {
                int x = queue[at] % w, y = queue[at] / w;
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
                for (int ny = Math.max(0, y - 1); ny <= Math.min(h - 1, y + 1); ny++)
                    for (int nx = Math.max(0, x - 1); nx <= Math.min(w - 1, x + 1); nx++) {
                        int p2 = ny * w + nx;
                        if (!seen[p2] && (gray[(ny + y0) * width + nx + left] & 255) < inkThreshold) {
                            seen[p2] = true;
                            queue[size++] = p2;
                        }
                    }
            }
            if (maxY - minY < span * .23 || maxX - minX > gap * 2.75f) continue;
            float[] centers = new float[maxY - minY + 1];
            int[] counts = new int[centers.length];
            for (int i = 0; i < size; i++) {
                int row = queue[i] / w - minY;
                centers[row] += queue[i] % w;
                counts[row]++;
            }
            for (int i = 0; i < centers.length; i++) centers[i] /= counts[i];
            var trace = new BraceTrace(minX, maxX, minY + y0, maxY + y0, centers);
            if (braceContour(trace, top, bottom, gap)) return true;
            fragments.add(trace);
        }
        fragments.sort(Comparator.comparingInt(BraceTrace::top));
        for (int i = 0; i + 1 < fragments.size(); i++) {
            var upper = fragments.get(i);
            for (int j = i + 1; j < fragments.size(); j++) {
                var lower = fragments.get(j);
                int breakSize = lower.top() - upper.bottom();
                if (breakSize > gap * .6f) break;
                if (breakSize < 1 || Math.min(upper.right(), lower.right())
                        - Math.max(upper.left(), lower.left()) < gap * .35f) continue;
                float[] centers = new float[lower.bottom() - upper.top() + 1];
                Arrays.fill(centers, Float.NaN);
                System.arraycopy(upper.centers(), 0, centers, 0, upper.centers().length);
                System.arraycopy(lower.centers(), 0, centers, lower.top() - upper.top(),
                        lower.centers().length);
                var joined = new BraceTrace(Math.min(upper.left(), lower.left()),
                        Math.max(upper.right(), lower.right()), upper.top(), lower.bottom(), centers);
                if (braceContour(joined, top, bottom, gap)) return true;
            }
        }
        return false;
    }

    /** A shaded brace can lose its cusp while the joining rule and both curved shoulders survive. */
    private static boolean faintBracePair(byte[] prepared, byte[] original, int width, int height,
            int beforeX, float top, float bottom, float gap) {
        float span = bottom - top;
        if (!Float.isFinite(gap + top + bottom) || gap < 10 || gap > 26
                || span < gap * 9 || span > gap * 23) return false;
        int start = Math.max(0, Math.round(top)), end = Math.min(height - 1, Math.round(bottom));
        if (end <= start + 8 || end - start < span * .9f) return false;
        int side = Math.max(3, Math.round(gap * .24f));
        int from = Math.max(2 * side, beforeX - Math.round(gap * 13));
        int to = Math.min(width - side - 2, beforeX - side);
        int rule = -1, longest = 0;
        int ruleTop = Math.round(start + gap * .6f), ruleBottom = Math.round(end - gap);
        for (int x = from; x <= to; x++) {
            int support = 0;
            for (int y = ruleTop; y <= ruleBottom; y++)
                if (faintStroke(prepared, width, x, y, side, 2, 26) >= 0
                        && faintStroke(original, width, x, y, side, 2, 13) >= 0) support++;
            if (support > longest) {
                rule = x;
                longest = support;
            }
        }
        if (rule < 0 || longest < (ruleBottom - ruleTop + 1) * .83f) return false;
        int left = Math.max(side, Math.round(rule - gap * 2.6f));
        int right = rule - Math.round(gap * .34f);
        if (right - left < gap) return false;
        var a = faintBraceTrace(prepared, width, left, right, start, end, side, 25);
        var b = faintBraceTrace(original, width, left, right, start, end, side, 12);
        if (!braceContour(a, top, bottom, gap) || !braceContour(b, top, bottom, gap)) return false;
        int aligned = 0, upper = 0, lower = 0;
        for (int i = 0; i < a.centers().length; i++) {
            if (Math.abs(a.centers()[i] - b.centers()[i]) > gap * .23f
                    || !Float.isFinite(a.centers()[i]) || !Float.isFinite(b.centers()[i])) continue;
            aligned++;
            if (i < span * .37f) upper++;
            if (i > span * .63f) lower++;
        }
        return aligned >= span * .76f && upper >= span * .25f && lower >= span * .25f;
    }

    private static BraceTrace faintBraceTrace(byte[] ink, int width, int left, int right,
            int start, int end, int side, int minimum) {
        float[] centers = new float[end - start + 1];
        int min = right, max = left;
        for (int y = start; y <= end; y++) {
            int ridge = faintStroke(ink, width, (left + right) / 2, y, side, (right - left) / 2, minimum);
            centers[y - start] = ridge < 0 ? Float.NaN : ridge;
            if (ridge >= 0) {
                min = Math.min(min, ridge);
                max = Math.max(max, ridge);
            }
        }
        return new BraceTrace(min, max, start, end, centers);
    }

    private static int faintStroke(byte[] ink, int width, int center, int y,
            int side, int reach, int minimum) {
        int best = minimum - 1, axis = -1;
        int row = y * width;
        for (int x = Math.max(side, center - reach); x <= Math.min(width - side - 1, center + reach); x++) {
            int contrast = Math.min(ink[row + x - side] & 255, ink[row + x + side] & 255)
                    - (ink[row + x] & 255);
            if (contrast > best) {
                best = contrast;
                axis = x;
            }
        }
        return axis;
    }

    private static int openingRule(byte[] gray, int width, int height, int beforeX,
            float top, float bottom, float gap, int tolerance, int inkThreshold, float clearance, int gapLimit) {
        int a = Math.max(0, Math.round(top + gap * .4f));
        int b = Math.min(height - 1, Math.round(bottom - gap * .4f));
        float reach = clearance == 0 ? gap : gap * 13;
        int start = Math.max(tolerance, Math.round(beforeX - reach));
        int end = Math.min(width - 1 - tolerance, Math.round(beforeX - clearance));
        int best = -1, support = 0;
        for (int x = start; x <= end; x++) {
            int ink = 0, run = 0, longest = 0, blank = 0, longestBlank = 0;
            for (int y = a; y <= b; y++) {
                int pixel = y * width + x;
                boolean dark = (gray[pixel] & 255) < inkThreshold;
                if (tolerance != 0) dark |= (gray[pixel - 1] & 255) < inkThreshold
                        || (gray[pixel + 1] & 255) < inkThreshold;
                if (dark) {
                    ink++;
                    longest = Math.max(longest, ++run);
                    blank = 0;
                } else {
                    run = 0;
                    longestBlank = Math.max(longestBlank, ++blank);
                }
            }
            int span = b - a + 1;
            boolean continuous = gapLimit > 0 ? longestBlank <= gapLimit && ink >= span * .96f
                    : longest >= span * .68f;
            if (continuous && ink >= support && ink >= span * .94f) {
                best = x;
                support = ink;
            }
        }
        return best;
    }

    private record BraceTrace(int left, int right, int top, int bottom, float[] centers) {}

    private static boolean braceContour(BraceTrace trace, float top, float bottom, float gap) {
        if (Math.abs(trace.top() - top) > gap * 1.6f
                || Math.abs(trace.bottom() - bottom) > gap * 1.6f
                || trace.bottom() - trace.top() < (bottom - top) * .72f
                || trace.right() - trace.left() < gap * .52f
                || trace.right() - trace.left() > gap * 2.75f) return false;
        float uphill = traceBand(trace.centers(), .16f, .31f, false);
        float innerTop = traceBand(trace.centers(), .32f, .445f, true);
        float cusp = traceBand(trace.centers(), .445f, .56f, false);
        float innerBottom = traceBand(trace.centers(), .56f, .69f, true);
        float downhill = traceBand(trace.centers(), .70f, .85f, false);
        return Math.abs(innerTop - innerBottom) <= gap * .48f
                && Math.min(innerTop, innerBottom) - cusp >= gap * .34f
                && innerTop - uphill >= gap * .18f && innerBottom - downhill >= gap * .18f;
    }

    private static float traceBand(float[] trace, float from, float through, boolean high) {
        int first = Math.round(from * (trace.length - 1));
        int last = Math.round(through * (trace.length - 1));
        float edge = high ? Float.NEGATIVE_INFINITY : Float.POSITIVE_INFINITY;
        for (int i = first; i <= last; i++) {
            float sum = 0;
            int count = 0;
            for (int j = Math.max(0, i - 2); j <= Math.min(trace.length - 1, i + 2); j++)
                if (Float.isFinite(trace[j])) {
                    sum += trace[j];
                    count++;
                }
            if (count >= 3) edge = high ? Math.max(edge, sum / count) : Math.min(edge, sum / count);
        }
        return edge;
    }
}
