// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Two continuous beam levels with an inner-level break at both ends of a printed group. */
final class BoundedTupletBeam {
    private BoundedTupletBeam() {}

    static boolean five(
            byte[] gray,
            int width,
            int height,
            float firstX,
            float lastX,
            float nextX,
            float numeralTop,
            float numeralBottom,
            float gap,
            boolean above) {
        if (gray == null
                || width < 1
                || height < 1
                || gray.length != width * height
                || gap < 4
                || lastX - firstX < gap * 3
                || nextX - lastX < gap) return false;
        int direction = above ? 1 : -1;
        float center = (firstX + lastX) * .5f;
        int radius = Math.max(1, Math.round(gap * .08f));
        // A stem sits beside the oval. The numeral is centred over the stem-to-stem beam.
        for (float stemOffset : new float[] {gap * .45f, -gap * .45f}) {
            float left = firstX + stemOffset, right = lastX + stemOffset;
            int beamStart = Math.round(left + gap * .15f);
            int beamEnd = Math.round(right - gap * .15f);
            int beforeStart = Math.round(left - gap * .45f);
            int beforeEnd = Math.round(left - gap * .2f);
            int afterStart = Math.round(right + gap * .2f);
            int afterEnd = Math.round(right + gap * .45f);
            float axis = center + stemOffset;
            for (int slopeIndex = -20; slopeIndex <= 20; slopeIndex++) {
                float slope = slopeIndex * .02f;
                for (int distance = Math.round(gap * .3f); distance <= gap * 2; distance++) {
                    float outer = (above ? numeralBottom : numeralTop) + direction * distance;
                    if (!hasCoverage(gray, width, height, beamStart, beamEnd, axis, outer,
                            slope, radius, .94, true)) continue;
                    for (int separation = Math.round(gap * .35f);
                            separation <= gap * .8f;
                            separation++) {
                        float inner = outer + direction * separation;
                        if (!hasCoverage(gray, width, height, beamStart, beamEnd, axis, inner,
                                slope, radius, .94, true)) continue;
                        // A following hook can approach the group. Check the gap just outside each stem.
                        if (hasCoverage(gray, width, height, beforeStart, beforeEnd, axis, inner,
                                        slope, radius, .2, false)
                                && hasCoverage(gray, width, height, afterStart, afterEnd, axis, inner,
                                        slope, radius, .2, false)) return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Establish two dense rails and their terminal breaks independently of the estimated
     * note-level beam counts. The two rails can remain distinct in contrast when the
     * printed paper seam has darkened in the scan.
     */
    static boolean repeatedTwo(byte[] gray, int width, int height,
            float[] xs, float y, float gap, int direction) {
        if (gray == null || gray.length != (long) width * height || xs == null || xs.length < 3
                || !Float.isFinite(y + gap) || gap < 8 || gap > 42 || Math.abs(direction) != 1) return false;
        float span = xs[xs.length - 1] - xs[0];
        if (span < gap * 5 || span > gap * 14) return false;
        int inset = Math.round(gap * .21f);
        int firstDepth = Math.round(gap * 1.6f), lastDepth = Math.round(gap * 4.5f);
        int[] nearHalf = new int[lastDepth - firstDepth + 1];
        int[] farHalf = new int[nearHalf.length];
        for (float offset : new float[] {.42f, .54f, .66f}) {
            int left = Math.round(xs[0] - direction * gap * offset);
            int right = Math.round(xs[xs.length - 1] - direction * gap * offset);
            int center = (left + right) / 2;
            int from = left + inset, to = right - inset;
            int before = left - inset, after = right + inset;
            int reach = Math.round(gap * .55f);
            if (left - reach < 0 || right + reach >= width || from >= center || center >= to
                    || direction < 0 && y - lastDepth - gap < 0
                    || direction > 0 && y + lastDepth + gap >= height) continue;
            for (int angle = -2; angle <= 2; angle++) {
                float slope = angle * .02f;
                for (int i = 0; i < nearHalf.length; i++) {
                    float railY = y + direction * (firstDepth + i);
                    nearHalf[i] = mean(gray, width, from, center, center, railY, slope);
                    farHalf[i] = mean(gray, width, center + 1, to, center, railY, slope);
                }
                int first = -1, second = -1, endOfFirst = -1, bands = 0;
                for (int i = 0; i < nearHalf.length;) {
                    if (Math.max(nearHalf[i], farHalf[i]) > 32) {
                        i++;
                        continue;
                    }
                    int at = i++;
                    while (i < nearHalf.length && Math.max(nearHalf[i], farHalf[i]) <= 32) i++;
                    if (i - at < gap * .26f) continue;
                    bands++;
                    if (bands == 1) {
                        first = (at + i - 1) / 2;
                        endOfFirst = i;
                    }
                    if (bands == 2) second = (at + i - 1) / 2;
                }
                if (bands != 2 || second - first < gap * .47f || second - first > gap * 1.18f) continue;
                boolean seam = false;
                for (int i = endOfFirst; i < second; i++)
                    if (Math.min(nearHalf[i], farHalf[i]) >= 53) {
                        seam = true;
                        break;
                    }
                if (!seam) continue;
                float inner = y + direction * (firstDepth + first);
                float outer = y + direction * (firstDepth + second);
                int radius = Math.max(1, Math.round(gap * .075f));
                if (!hasCoverage(gray, width, height, from, to, center, inner, slope, radius, .94, true)
                        || !hasCoverage(gray, width, height, from, to, center, outer, slope, radius, .94, true)
                        || !hasCoverage(gray, width, height, left - reach, before,
                                center, outer, slope, radius, .2, false)
                        || !hasCoverage(gray, width, height, after, right + reach,
                                center, outer, slope, radius, .2, false)) continue;
                int attached = 0;
                for (float x : xs)
                    if (joinsRail(gray, width, x - direction * gap * offset, y, center,
                            inner, slope, gap)) attached++;
                if (attached >= xs.length - 1) return true;
            }
        }
        return false;
    }

    private static int mean(byte[] gray, int width, int left, int right, float center,
            float baseline, float slope) {
        int total = 0;
        for (int x = left; x <= right; x++)
            total += gray[rayY(x, center, baseline, slope) * width + x] & 255;
        return total / (right - left + 1);
    }

    private static boolean joinsRail(byte[] gray, int width, float x, float noteY,
            float center, float railY, float slope, float gap) {
        int cx = Math.round(x), beam = rayY(cx, center, railY, slope), ink = 0;
        int lo = Math.min(Math.round(noteY), beam), hi = Math.max(Math.round(noteY), beam);
        int reach = Math.max(1, Math.round(gap * .12f));
        for (int y = lo; y <= hi; y++)
            for (int dx = -reach; dx <= reach; dx++)
                if ((gray[y * width + cx + dx] & 255) < 205) {
                    ink++;
                    break;
                }
        return ink >= (hi - lo + 1) * .76f;
    }



    private static boolean hasCoverage(
            byte[] gray, int width, int height, int start, int end, float center, float baseline,
            float slope, int radius, double threshold, boolean minimum) {
        // A clipped ray has the original full-coverage value. The rounded ray is monotone.
        if (start > end || start < 0 || end >= width
                || !inBounds(rayY(start, center, baseline, slope), radius, height)
                || !inBounds(rayY(end, center, baseline, slope), radius, height)) return minimum;
        int total = end - start + 1;
        int cutoff = (int) (total * threshold);
        // Keep the original division-based comparison at the rounding boundary.
        if (minimum && cutoff / (double) total < threshold) cutoff++;
        if (!minimum && (cutoff + 1) / (double) total <= threshold) cutoff++;
        int ink = 0;
        for (int x = start; x <= end; x++) {
            int y = rayY(x, center, baseline, slope);
            int d = -radius;
            for (; d <= radius; d++) {
                if ((gray[(y + d) * width + x] & 255) >= 165) break;
            }
            if (d > radius) ink++;
            int possibleInk = ink + (end - x);
            if (minimum) {
                if (ink >= cutoff) return true;
                if (possibleInk < cutoff) return false;
            } else {
                if (ink > cutoff) return false;
                if (possibleInk <= cutoff) return true;
            }
        }
        return minimum;
    }

    private static int rayY(int x, float center, float baseline, float slope) {
        return Math.round(baseline + slope * (x - center));
    }

    private static boolean inBounds(int y, int radius, int height) {
        return y >= radius && y < height - radius;
    }
}
