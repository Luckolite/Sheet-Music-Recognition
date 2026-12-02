// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;

/** Restricts textured margins only when sustained printed staff rules prove their extent. */
final class PrintedStaffExtent {
    interface Rule {
        float at(int line, int x);
    }

    static int left(byte[] gray, int width, int height, int left, int right, float gap, Rule rule) {
        return edge(gray, width, height, left, right, gap, rule, false);
    }

    static int right(
            byte[] gray, int width, int height, int left, int right, float gap, Rule rule) {
        return edge(gray, width, height, left, right, gap, rule, true);
    }

    /** A prepared tail can end at a stem while the source still has a head and closing bar. */
    static List<MeasureRegion> restoreClippedClosing(
            List<MeasureRegion> measures, byte[] labels, byte[] gray, byte[] source, int width, int height) {
        if (measures.size() < 3 || source == null || gray == source
                || source.length != (long) width * height || labels.length != source.length
                || gray.length != source.length) return measures;
        int last = measures.size() - 1;
        var end = measures.get(last);
        float gap = (end.bottom() - end.top()) * height / 8.2f;
        int right = Math.round(end.right() * width);
        int x0 = right + Math.round(gap * 1.1f), x1 = Math.min(width, right + Math.round(gap * 8f));
        int y0 = Math.max(0, Math.round(end.top() * height + gap));
        int y1 = Math.min(height, Math.round(end.bottom() * height + gap * .5f));
        if (gap < 6 || gap > 30 || !hasClippedHead(labels, source, width, x0, x1, y0, y1, gap))
            return measures;

        var original = OmrMeasurePostProcessor.detectSystems(labels, source, width, height, null)
                .measures(labels, null);
        if (original.size() < 3) return measures;
        int rawLast = original.size() - 1;
        for (int back = 0; back < 3; back++) {
            var preparedBar = measures.get(last - back);
            var sourceBar = original.get(rawLast - back);
            if (Math.abs(sourceBar.left() - preparedBar.left()) * width > gap * .8f
                    || Math.abs(sourceBar.top() - preparedBar.top()) * height > gap
                    || back > 0 && Math.abs(sourceBar.right() - preparedBar.right()) * width > gap * .8f)
                return measures;
        }
        var raw = original.get(rawLast);
        int restored = Math.round(raw.right() * width);
        if (restored - right < gap * 2.5f || restored - right > gap * 8f
                || !hasClippedHead(labels, source, width, x0, restored - Math.round(gap), y0, y1, gap))
            return measures;
        var track = StaffPitchTrack.detectForMeasures(source, width, height,
                raw.top() * height + gap * 2.1f, raw.bottom() * height - gap * 2.1f, gap);
        if (track == null || !track.activeAt(restored)) return measures;
        boolean closingBar = false;
        int begin = restored + 1;
        int endColumn = Math.min(width - 1, restored + Math.round(gap));
        for (int x = begin; x <= endColumn && !closingBar; x++) {
            var at = track.at(x);
            int top = Math.round(at[0] - 4 * at[1]), bottom = Math.round(at[0]);
            closingBar = fullRule(gray, width, height, x, top, bottom)
                    && fullRule(source, width, height, x, top, bottom);
        }
        if (!closingBar) return measures;
        var result = new ArrayList<>(measures);
        result.set(last, new MeasureRegion(end.left(), raw.right(), Math.min(end.top(), raw.top()),
                Math.max(end.bottom(), raw.bottom()), end.cadenceQuarterBeats()));
        return List.copyOf(result);
    }

    private static boolean hasClippedHead(
            byte[] labels, byte[] source, int width, int x0, int x1, int y0, int y1, float gap) {
        int run = 0;
        for (int x = x0; x < x1; x++) {
            int ink = 0;
            for (int y = y0; y < y1; y++) {
                int at = y * width + x;
                if (labels[at] == OmrMeasurePostProcessor.NOTEHEAD && (source[at] & 255) < 170) ink++;
            }
            run = ink >= gap * .38f ? run + 1 : 0;
            if (run >= gap * .52f) return true;
        }
        return false;
    }

    private static boolean fullRule(byte[] gray, int width, int height, int x, int top, int bottom) {
        if (top < 0 || bottom >= height) return false;
        int quarter = Math.max(1, (bottom - top) / 4), upper = 0, lower = 0, dark = 0;
        for (int y = top; y <= bottom; y++) {
            if ((gray[y * width + x] & 255) >= 175) continue;
            dark++;
            if (y < top + quarter) upper++;
            if (y > bottom - quarter) lower++;
        }
        return dark >= (bottom - top + 1) * .8f && upper >= quarter * .75f && lower >= quarter * .75f;
    }

    private static int edge(
            byte[] gray,
            int width,
            int height,
            int left,
            int right,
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
        // No negative conclusion from clean or merely faded paper. Require distributed texture.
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
}
