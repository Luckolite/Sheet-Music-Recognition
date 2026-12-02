// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Restricts unsupported margins only when sustained printed staff rules prove their extent. */
final class PrintedStaffExtent {
    interface Rule {
        float at(int line, int x);
    }

    static int left(
            byte[] gray, byte[] labels, int width, int height, int left, int right,
            int firstBoundary, float gap, Rule rule) {
        return edge(gray, labels, width, height, left, right, firstBoundary, gap, rule, false);
    }

    static int right(
            byte[] gray, int width, int height, int left, int right, float gap, Rule rule) {
        return edge(gray, null, width, height, left, right, left, gap, rule, true);
    }

    private static int edge(
            byte[] gray,
            byte[] labels,
            int width,
            int height,
            int left,
            int right,
            int firstBoundary,
            float gap,
            Rule rule,
            boolean fromRight) {
        int original = fromRight ? right : left;
        if (gray == null
                || gray.length != (long) width * height
                || gap < 6
                || left < 0
                || right >= width
                || right <= left) return original;
        int radius = Math.max(1, Math.round(gap * .15f)),
                flank = Math.max(2, Math.round(gap * .35f)),
                needed = Math.max(24, Math.round(gap * 4)),
                run = 0,
                first = -1;
        for (int offset = 0; offset <= right - left; offset++) {
            int x = fromRight ? right - offset : left + offset;
            int hits = 0;
            for (int line = 0; line < 5; line++) {
                int center = Math.round(rule.at(line, x));
                boolean found = false;
                for (int y = Math.max(flank, center - radius);
                        y <= Math.min(height - flank - 1, center + radius);
                        y++) {
                    int ink = gray[y * width + x] & 255;
                    if (ink <= 250
                            && (gray[(y - flank) * width + x] & 255) >= ink + 4
                            && (gray[(y + flank) * width + x] & 255) >= ink + 4) {
                        found = true;
                        break;
                    }
                }
                if (found) hits++;
            }
            run = hits >= 3 ? run + 1 : 0;
            if (run >= needed) {
                first = fromRight ? x + run - 1 : x - run + 1;
                break;
            }
        }
        int result = first + (fromRight ? 1 : -1) * Math.round(gap * 2);
        if (first < 0 || (fromRight ? right - result : result - left) < gap * 4) return original;
        if (!fromRight && labels != null && labels.length == gray.length) {
            int opening = separatedOpening(gray, labels, width, height, left, first, gap, rule);
            if (opening > left && opening < firstBoundary) return opening;
        }
        // For the ordinary trim, require distributed texture outside the rules.
        int size = Math.max(4, Math.round(gap)), total = 0, textured = 0;
        int marginLeft = fromRight ? result : left, marginRight = fromRight ? right : result;
        for (int x = marginLeft; x + size < marginRight; x += size) {
            int top = Math.round(rule.at(0, x)), bottom = Math.round(rule.at(4, x));
            for (int y = Math.max(0, top); y + size <= Math.min(height, bottom + 1); y += size) {
                long sum = 0, squares = 0;
                int count = 0;
                int[] tones = new int[size * size];
                for (int yy = y; yy < y + size; yy++)
                    for (int xx = x; xx < x + size; xx++) {
                        // Interrupted or faded staff rules are notation, not artwork texture.
                        // Measure distributed variation only between the predicted rule bands.
                        boolean onRule = false;
                        for (int line = 0; line < 5; line++)
                            if (Math.abs(yy - rule.at(line, xx)) <= radius + 1) {
                                onRule = true;
                                break;
                            }
                        if (onRule) continue;
                        int v = gray[yy * width + xx] & 255;
                        tones[count] = v;
                        sum += v;
                        squares += (long) v * v;
                        count++;
                    }
                if (count < size) continue;
                double mean = sum / (double) count;
                // Black notation on flat paper is not distributed artwork texture.
                // Require variation through the middle half of the paper tones.
                java.util.Arrays.sort(tones, 0, count);
                int lower = tones[(count - 1) / 4],
                        median = tones[(count - 1) / 2],
                        upper = tones[(count - 1) * 3 / 4];
                if (squares / (double) count - mean * mean > 25
                        && median < 245
                        && lower > 96
                        && upper - lower >= 4) textured++;
                total++;
            }
        }
        return textured >= 8 && textured >= total * .2 ? result : original;
    }

    /** A broad blank strip before a clef separates a false exterior extension from the staff. */
    private static int separatedOpening(
            byte[] gray, byte[] labels, int width, int height, int left, int first, float gap, Rule rule) {
        int whiteRun = 0, opening = left;
        int required = Math.round(gap * 5);
        for (int x = Math.max(left, first - Math.round(gap * 12)); x < first; x++) {
            int top = Math.max(0, Math.round(rule.at(0, x)));
            int bottom = Math.min(height - 1, Math.round(rule.at(4, x)));
            boolean clear = bottom > top;
            for (int y = top; clear && y <= bottom; y++) {
                int index = y * width + x;
                clear = labels[index] == 0 && (gray[index] & 255) >= 190;
            }
            whiteRun = clear ? whiteRun + 1 : 0;
            if (whiteRun >= required) opening = x + 1;
        }
        if (opening == left || first - opening > gap * 3.5f) return left;
        int top = Math.max(0, Math.round(rule.at(0, opening) - gap));
        int bottom = Math.min(height - 1, Math.round(rule.at(4, opening) + gap));
        int glyphRight = Math.min(width - 1, opening + Math.round(gap * 4));
        int glyphRows = 0;
        for (int y = top; y <= bottom; y++) {
            int glyph = 0;
            for (int x = left; x < opening; x++) {
                byte label = labels[y * width + x];
                if (label == OmrMeasurePostProcessor.NOTEHEAD || label == OmrMeasurePostProcessor.CLEF_OR_KEY)
                    return left;
            }
            for (int x = opening; x <= glyphRight; x++) {
                if (labels[y * width + x] == OmrMeasurePostProcessor.CLEF_OR_KEY) glyph++;
            }
            if (glyph >= Math.max(2, Math.round(gap * .24f))) glyphRows++;
        }
        return glyphRows >= gap * 3 ? Math.max(left, opening - Math.round(gap * .25f)) : left;
    }
}
