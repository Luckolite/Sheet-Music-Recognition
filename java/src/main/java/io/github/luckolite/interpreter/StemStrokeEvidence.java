// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Checks attached stems and their strokes against nearby staff rules. */
final class StemStrokeEvidence {
    private StemStrokeEvidence() {}

    static boolean rawColumnInk(byte[] gray, int width, int x, int y) {
        return (gray[(y - 1) * width + x] & 255) < 170
                || (gray[y * width + x] & 255) < 170
                || (gray[(y + 1) * width + x] & 255) < 170;
    }

    /** A ruled frame and six level thick cores prove a horizontal blurred rule. */
    static boolean levelStrokeAcrossStem(
            byte[] gray, int width, int height, int stemX, float center, float gap, int threshold) {
        return levelStrokeAcrossStem(gray, width, height, stemX, center, gap, threshold, 0);
    }

    static boolean levelStrokeAcrossStem(
            byte[] gray,
            int width,
            int height,
            int stemX,
            float center,
            float gap,
            int threshold,
            float slope) {
        float minimum = Float.POSITIVE_INFINITY, maximum = Float.NEGATIVE_INFINITY;
        for (int side : new int[] {-1, 1})
            for (float fraction : new float[] {.4f, .65f, .9f}) {
                int x = stemX + side * Math.round(gap * fraction);
                if (x < 1 || x >= width - 1) return false;
                float localCenter = center + slope * (x - stemX);
                int first = Math.max(1, Math.round(localCenter - gap * .5f)),
                        last = Math.min(height - 2, Math.round(localCenter + gap * .5f));
                int start = -1;
                float best = Float.NaN, distance = Float.POSITIVE_INFINITY;
                for (int y = first; y <= last + 1; y++) {
                    boolean ink = y <= last && (gray[y * width + x] & 255) < threshold;
                    if (ink && start < 0) start = y;
                    if (!ink && start >= 0) {
                        int length = y - start;
                        float middle = (start + y - 1) * .5f;
                        if (start > first
                                && y <= last
                                && length >= Math.max(3, Math.round(gap * .18f))
                                && length <= gap * .85f
                                && Math.abs(middle - localCenter) < distance) {
                            best = middle - slope * (x - stemX);
                            distance = Math.abs(middle - localCenter);
                        }
                        start = -1;
                    }
                }
                if (!Float.isFinite(best)) return false;
                minimum = Math.min(minimum, best);
                maximum = Math.max(maximum, best);
            }
        return maximum - minimum <= Math.max(1, gap * .1f);
    }

    /** A finite dark patch in a thin continuous staff rule is not a tremolo wing. */
    static boolean thinStaffRuleThroughStroke(
            byte[] gray, int width, int height, int x, float center, float gap, int threshold) {
        int side = Math.max(2, Math.round(gap * .38f)), y = Math.round(center);
        if (thickStrokeInk(gray, width, height, x - side, y, gap, threshold)
                && thickStrokeInk(gray, width, height, x + side, y, gap, threshold)) return false;
        int near = Math.round(gap * 2),
                far = Math.round(gap * 4),
                level = Math.min(220, threshold + 20);
        for (int direction : new int[] {-1, 1}) {
            int hits = 0, total = 0;
            for (int d = near; d <= far; d++) {
                int xx = x + direction * d;
                if (xx < 0 || xx >= width) return false;
                total++;
                boolean ink = false;
                for (int yy = Math.max(0, y - 1); yy <= Math.min(height - 1, y + 1); yy++)
                    if ((gray[yy * width + xx] & 255) < level) ink = true;
                if (ink) hits++;
            }
            if (total == 0 || hits < total * .85f) return false;
        }
        return true;
    }

    static boolean boundedStrokeWing(
            byte[] gray, int width, int height, int stemX, float center, float gap, int side) {
        return strokeWingKey(gray, width, height, stemX, center, gap, side) >= 0;
    }

    static int strokeWingKey(
            byte[] gray, int width, int height, int stemX, float center, float gap, int side) {
        return strokeWingKey(gray, width, height, stemX, center, gap, side, 170);
    }

    static int strokeWingKey(
            byte[] gray,
            int width,
            int height,
            int stemX,
            float center,
            float gap,
            int side,
            int threshold) {
        int inner = Math.max(2, Math.round(gap * .32f)), outer = Math.round(gap * 1.5f);
        int top = Math.max(0, Math.round(center - gap)),
                bottom = Math.min(height - 1, Math.round(center + gap));
        int w = outer - inner + 1, h = bottom - top + 1;
        if (w < 2 || h < 2) return -1;
        boolean[] seen = new boolean[w * h];
        int[] queue = new int[w * h];
        int size = 0, take = 0;
        int seedX = Math.max(inner, Math.round(gap * .5f)) - inner;
        for (int y = Math.max(top, Math.round(center) - 2);
                y <= Math.min(bottom, Math.round(center) + 2);
                y++) {
            int at = (y - top) * w + seedX;
            if (thickStrokeInk(
                    gray, width, height, stemX + side * (inner + seedX), y, gap, threshold)) {
                seen[at] = true;
                queue[size++] = at;
            }
        }
        if (size == 0) return -1;
        int key = Integer.MAX_VALUE;
        while (take < size) {
            int at = queue[take++], x = at % w, y = at / w;
            if (x == w - 1 || y == 0 || y == h - 1) return -1;
            key = Math.min(key, (top + y) * width + stemX + side * (inner + x));
            for (int dy = -1; dy <= 1; dy++)
                for (int dx = -1; dx <= 1; dx++) {
                    int nx = x + dx, ny = y + dy;
                    if (nx < 0 || nx >= w || ny < 0 || ny >= h) continue;
                    int next = ny * w + nx;
                    if (!seen[next]
                            && thickStrokeInk(
                                    gray,
                                    width,
                                    height,
                                    stemX + side * (inner + nx),
                                    top + ny,
                                    gap,
                                    threshold)) {
                        seen[next] = true;
                        queue[size++] = next;
                    }
                }
        }
        return key;
    }

    static boolean thickStrokeInk(
            byte[] gray, int width, int height, int x, int y, float gap) {
        return thickStrokeInk(gray, width, height, x, y, gap, 170);
    }

    static boolean thickStrokeInk(
            byte[] gray, int width, int height, int x, int y, float gap, int threshold) {
        if ((gray[y * width + x] & 255) >= threshold) return false;
        int count = 1, radius = Math.max(3, Math.round(gap * .45f));
        for (int dy = 1;
                dy <= radius && y - dy >= 0 && (gray[(y - dy) * width + x] & 255) < threshold;
                dy++) count++;
        for (int dy = 1;
                dy <= radius && y + dy < height && (gray[(y + dy) * width + x] & 255) < threshold;
                dy++) count++;
        return count >= Math.max(3, Math.ceil(gap * .30f));
    }

    static boolean sideInkSeparatedFromDownstem(
            byte[] gray, int width, int height, int shaftX, int end, float gap) {
        if (!Float.isFinite(gap) || gap < 8 || gap > 32) return false;
        int left = shaftX + Math.max(2, Math.round(gap * .20f));
        int right = shaftX + Math.round(gap * .54f);
        int outside = shaftX + Math.round(gap * 1.5f);
        int top = end - Math.round(gap * 2.3f);
        if (left < 0 || right >= outside || outside >= width || top < 0 || end >= height)
            return false;
        int threshold = BeamInkThreshold.at(gray, width, height, shaftX, top, end, gap);
        int paper = Math.min(225, threshold + 35);
        boolean[] clear = new boolean[right - left + 1];
        java.util.Arrays.fill(clear, true);
        int maskedRows = 0;
        int sideRows = 0;
        for (int y = top; y <= end; y++) {
            if (rawRuleBeyondFlag(gray, width, y, shaftX, gap, Math.min(235, paper + 25))) {
                if (end - y < gap * 1.6f || ++maskedRows > Math.round(gap * .34f)) return false;
                continue;
            }
            int row = y * width;
            for (int x = left; x <= right; x++)
                clear[x - left] &= (gray[row + x] & 255) >= paper;
            for (int x = right + 1; x <= outside; x++) {
                if ((gray[row + x] & 255) <= threshold) {
                    sideRows++;
                    break;
                }
            }
        }
        if (sideRows < Math.round(gap * .62f)) return false;
        int needed = Math.max(2, Math.round(gap * .13f));
        int run = 0;
        for (boolean column : clear) {
            run = column ? run + 1 : 0;
            if (run >= needed) return true;
        }
        return false;
    }

    static boolean curvePastStemEnd(
            byte[] gray,
            int width,
            int height,
            int stemX,
            int end,
            float gap,
            boolean upward,
            int threshold) {
        return curvePastStemEndSide(gray, width, height, stemX, end, gap, upward, threshold, -1)
                || curvePastStemEndSide(gray, width, height, stemX, end, gap, upward, threshold, 1);
    }

    private static boolean curvePastStemEndSide(
            byte[] gray,
            int width,
            int height,
            int stemX,
            int end,
            float gap,
            boolean upward,
            int threshold,
            int side) {
        int direction = upward ? -1 : 1, previous = -1, first = -1, columns = 0;
        for (int dx = Math.max(3, Math.round(gap * .3f));
                dx <= Math.round(gap * (side == 1 ? 1.5f : 1.2f));
                dx++) {
            int x = stemX + side * dx;
            if (x < 0 || x >= width) return false;
            int found = -1;
            for (int d = 2; d <= Math.round(gap * 1.8f); d++) {
                int y = end + direction * d;
                if (y < 0 || y >= height) continue;
                if ((gray[y * width + x] & 255) <= threshold
                        && (previous < 0 || Math.abs(d - previous) <= 2)) {
                    found = d;
                    break;
                }
            }
            if (found < 0) {
                if (side == 1 && first < 0 && dx < gap * .6f) continue;
                return false;
            }
            if (first < 0) first = found;
            previous = found;
            columns++;
        }
        return columns >= Math.max(5, Math.round(gap * .8f)) && previous - first >= gap * .25f;
    }

    static boolean rawRuleBeyondFlag(byte[] gray, int width, int y, int stemX, float gap) {
        return rawRuleBeyondFlag(gray, width, y, stemX, gap, 165);
    }

    static boolean rawRuleBeyondFlag(
            byte[] gray, int width, int y, int stemX, float gap, int threshold) {
        for (int direction : new int[] {-1, 1}) {
            int samples = 0, ink = 0;
            for (int dx = Math.round(gap * 2); dx <= Math.round(gap * 4); dx++) {
                int x = stemX + direction * dx;
                if (x < 0 || x >= width) continue;
                samples++;
                if ((gray[y * width + x] & 255) <= threshold) ink++;
            }
            if (samples < Math.max(6, Math.round(gap)) || ink < samples * .85f) return false;
        }
        return true;
    }

    static int rowLabelCount(
            byte[] labels, int width, int y, int left, int right, byte wanted) {
        int count = 0;
        for (int x = left; x <= right; x++) if (labels[y * width + x] == wanted) count++;
        return count;
    }

    static int findStemEnd(
            byte[] labels, int width, int stemX, boolean upward, int top, int bottom) {
        int end = upward ? bottom : top;
        for (int y = top; y <= bottom; y++) {
            boolean stem = false;
            for (int dx = -2; dx <= 2; dx++) {
                int x = stemX + dx;
                if (x >= 0
                        && x < width
                        && labels[y * width + x] == OmrMeasurePostProcessor.STEM_OR_REST) {
                    stem = true;
                    break;
                }
            }
            if (stem && (upward ? y < end : y > end)) end = y;
        }
        return end;
    }

    static int darkRunAtStem(
            byte[] gray,
            int width,
            int y,
            int left,
            int right,
            int stemX,
            int tolerance,
            int allowedGap) {
        int best = 0;
        int clusterLeft = -1, clusterRight = -1, previousInk = -1;
        for (int x = left; x <= right; x++) {
            if ((gray[y * width + x] & 0xff) > 165) continue;
            if (clusterLeft < 0 || x - previousInk > allowedGap + 1) {
                if (clusterLeft >= 0
                        && clusterLeft <= stemX + tolerance
                        && clusterRight >= stemX - tolerance)
                    best = Math.max(best, clusterRight - clusterLeft + 1);
                clusterLeft = x;
            }
            clusterRight = x;
            previousInk = x;
        }
        if (clusterLeft >= 0
                && clusterLeft <= stemX + tolerance
                && clusterRight >= stemX - tolerance)
            best = Math.max(best, clusterRight - clusterLeft + 1);
        return best;
    }

    static int horizontalRunAtStem(
            byte[] labels,
            int width,
            int y,
            int left,
            int right,
            int stemX,
            int tolerance,
            int allowedGap) {
        int best = 0;
        int clusterLeft = -1, clusterRight = -1, previousInk = -1;
        for (int x = left; x <= right; x++) {
            if (labels[y * width + x] != OmrMeasurePostProcessor.STEM_OR_REST) continue;
            if (clusterLeft < 0 || x - previousInk > allowedGap + 1) {
                if (clusterLeft >= 0
                        && clusterLeft <= stemX + tolerance
                        && clusterRight >= stemX - tolerance)
                    best = Math.max(best, clusterRight - clusterLeft + 1);
                clusterLeft = x;
            }
            clusterRight = x;
            previousInk = x;
        }
        if (clusterLeft >= 0
                && clusterLeft <= stemX + tolerance
                && clusterRight >= stemX - tolerance)
            best = Math.max(best, clusterRight - clusterLeft + 1);
        return best;
    }
}
