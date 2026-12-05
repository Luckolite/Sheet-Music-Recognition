// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** The same printed 4 must appear in both halves of both staves at a joined opening. */
final class PairedOpeningFourInk {
    private PairedOpeningFourInk() {}

    record Bounds(int left, int right, float upper, float lower, float gap) {
        boolean owns(float x, float y, int headLeft, int headRight) {
            return x >= left && x <= right && headLeft >= left - gap * .2f && headRight <= right + gap * .2f
                    && (onStaff(y, upper) || onStaff(y, lower));
        }

        /**
         * An interrupted printed rule can leave a semantic island on the staff.
         * Require the same dashed rail on both sides, with no body above or below
         * the candidate. The paired opening meter locates the original staff.
         */
        boolean ownsDashedRuleHead(byte[] gray, int width, int height, float x, float y, float end) {
            if (x < right + gap * 1.6f || x > end - gap * 1.6f) return false;
            float phase = (y - upper) / gap;
            int rail = Math.round(phase);
            if (rail < 0 || rail > 4 || Math.abs(phase - rail) > .13f) return false;

            return staffRuleOnly(gray, width, height, x, upper + rail * gap, gap);
        }

        private boolean onStaff(float y, float top) {
            return y >= top - .15f * gap && y <= top + 4.15f * gap;
        }
    }

    static boolean staffRuleOnly(byte[] gray, int width, int height, float x, float line, float gap) {
        if (gray == null || gap < 20 || gap > 42) return false;
        int center = Math.round(x), row = Math.round(line);
        int halfSpan = Math.round(1.55f * gap), shoulderWidth = Math.round(.43f * gap);
        int railBand = Math.round(.105f * gap), inner = Math.round(.24f * gap);
        int outer = Math.round(.54f * gap);
        if (center < halfSpan || center + halfSpan >= width || row < outer || row + outer >= height)
            return false;
        for (int d = inner; d <= outer; d++) {
            int top = (row - d) * width, bottom = (row + d) * width;
            for (int u = center - shoulderWidth; u <= center + shoulderWidth; u++) {
                if ((gray[top + u] & 255) < 210 || (gray[bottom + u] & 255) < 210)
                    return false;
            }
        }
        return dashed(gray, width, center - halfSpan, center, row, railBand)
                && dashed(gray, width, center, center + halfSpan, row, railBand);
    }

    private static boolean dashed(byte[] gray, int width, int left, int right, int row, int band) {
        int occupied = 0, runs = 0, length = 0;
        for (int x = left; x <= right; x++) {
            boolean ink = false;
            for (int y = row - band; y <= row + band; y++) {
                if ((gray[y * width + x] & 255) < 184) {
                    ink = true;
                    break;
                }
            }
            if (ink) {
                occupied++;
                length++;
            } else if (length != 0) {
                if (length >= 2) runs++;
                length = 0;
            }
        }
        if (length >= 2) runs++;
        int span = right - left + 1;
        return runs >= 2 && occupied * 100 >= span * 35 && occupied * 100 <= span * 78;
    }

    record Header(float left, Bounds meter) {}

    /** The estimated measure edge can land inside the meter after fragmenting the opening. */
    static Header clippedStart(byte[] gray, int width, int height, float edge,
            float upperBottom, float lowerBottom, float gap) {
        if (gap < 20 || gap > 42 || lowerBottom - upperBottom < gap * 7
                || lowerBottom - upperBottom > gap * 13) return null;
        int first = Math.max(0, Math.round(edge - gap * 5));
        int last = Math.min(width - 1, Math.round(edge - gap * 3.7f));
        int top = Math.round(upperBottom - 4 * gap), bottom = Math.round(lowerBottom);
        if (top < 0 || bottom >= height) return null;
        for (int x = first; x <= last; x++) {
            if (!OmrMeasurePostProcessor.verticalRuleAt(gray, width, x, top, bottom, gap)) continue;
            Bounds meter = find(gray, width, height, x, upperBottom, lowerBottom, gap);
            if (meter != null && edge >= meter.left() - gap * .15f && edge <= meter.right() - gap * .35f)
                return new Header(x, meter);
        }
        return null;
    }

    static Bounds find(byte[] gray, int width, int height, float left,
            float upperBottom, float lowerBottom, float gap) {
        if (gap < 20 || gap > 42 || lowerBottom - upperBottom < gap * 7
                || lowerBottom - upperBottom > gap * 13) return null;
        int start = Math.max(0, Math.round(left - gap)), end = Math.min(width - 1, Math.round(left + gap));
        int top = Math.round(upperBottom - 4 * gap), bottom = Math.round(lowerBottom);
        if (top < 0 || bottom >= height) return null;
        boolean joined = false;
        for (int x = start; x <= end && !joined; x++)
            joined = OmrMeasurePostProcessor.verticalRuleAt(gray, width, x, top, bottom, gap);
        if (!joined) return null;

        float upper = 0, lower = 0, chosenGap = 0;
        int first = -1, last = -1;
        int step = Math.max(1, Math.round(gap / 12));
        for (int x = Math.round(left + gap * 4.25f); x <= Math.round(left + gap * 6.0f); x += step) {
            float probe = x + 1.35f * gap;
            if (x - 1.15f * gap < 0 || probe + gap >= width) continue;
            var a = PrintedDirectionStaff.printedRules(gray, width, height, probe, upperBottom, gap);
            var b = PrintedDirectionStaff.printedRules(gray, width, height, probe, lowerBottom, gap);
            if (a == null || b == null || Math.abs(a[1] - b[1]) > gap * .10f) continue;
            float u = a[0] - 4 * a[1], l = b[0] - 4 * b[1];
            float localGap = (a[1] + b[1]) * .5f;
            if (u < 0 || l < 0 || Math.round(u + 2 * (a[1] + localGap)) > height
                    || Math.round(l + 2 * (b[1] + localGap)) > height) continue;
            var one = sample(gray, width, x, u, localGap);
            var two = sample(gray, width, x, u + 2 * a[1], localGap);
            var three = sample(gray, width, x, l, localGap);
            var four = sample(gray, width, x, l + 2 * b[1], localGap);
            if (!shapedFour(one) || !matchesFour(one, two) || !matchesFour(one, three) || !matchesFour(one, four))
                continue;
            if (first < 0) first = x;
            if (x - first > gap * .5f) return null;
            last = x;
            upper = u;
            lower = l;
            chosenGap = localGap;
        }
        if (first < 0) return null;
        float middle = (first + last) * .5f;
        return new Bounds(Math.round(middle - 1.15f * chosenGap), Math.round(middle + 1.15f * chosenGap),
                upper, lower, chosenGap);
    }

    private static int[] sample(byte[] gray, int width, int center, float top, float gap) {
        int[] rows = new int[10];
        float left = center - gap * 1.15f;
        for (int row = 0; row < 10; row++) {
            int first = Math.round(top + row * gap / 5), end = Math.round(top + (row + 1) * gap / 5);
            for (int column = 0; column < 10; column++) {
                int x0 = Math.round(left + column * gap * .23f), x1 = Math.round(left + (column + 1) * gap * .23f);
                int ink = 0, samples = 0;
                for (int y = first; y < end; y++) {
                    float rule = (y - top) / gap;
                    if (Math.abs(rule - Math.round(rule)) <= .07f) continue;
                    for (int x = x0; x < x1; x++) {
                        samples++;
                        if ((gray[y * width + x] & 255) < 150) ink++;
                    }
                }
                if (samples > 0 && ink * 100 >= samples * 35) rows[row] |= 1 << column;
            }
        }
        return rows;
    }

    private static boolean shapedFour(int[] rows) {
        int ink = count(rows, 0, 10, 0, 10);
        if (ink < 27 || ink > 60 || count(rows, 0, 10, 0, 1) > 2 || count(rows, 0, 10, 9, 10) > 2)
            return false;
        // A narrow crown and foot enclose the descending left stroke and right shaft.
        if (count(rows, 0, 3, 3, 7) < 7 || count(rows, 0, 3, 0, 3) > 2
                || count(rows, 4, 8, 1, 3) < 4 || count(rows, 4, 8, 5, 7) < 5
                || count(rows, 8, 10, 4, 8) < 5 || count(rows, 8, 10, 0, 3) > 1) return false;
        for (int row = 4; row < 8; row++) if (count(rows, row, row + 1, 1, 8) >= 5) return true;
        return false;
    }

    private static int count(int[] rows, int first, int end, int left, int right) {
        int columns = ((1 << right) - 1) ^ ((1 << left) - 1);
        int hits = 0;
        for (int row = first; row < end; row++) hits += Integer.bitCount(rows[row] & columns);
        return hits;
    }

    private static boolean matchesFour(int[] original, int[] copy) {
        if (!shapedFour(copy)) return false;
        int shared = 0, all = 0;
        for (int row = 0; row < original.length; row++) {
            shared += Integer.bitCount(original[row] & copy[row]);
            all += Integer.bitCount(original[row] | copy[row]);
        }
        return shared * 100 >= all * 68;
    }
}
