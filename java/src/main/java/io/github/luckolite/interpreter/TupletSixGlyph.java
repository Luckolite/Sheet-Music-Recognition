// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** A descending upper hook and closed lower bowl distinguish a printed six. */
final class TupletSixGlyph {
    private TupletSixGlyph() {}

    static boolean matches(byte[] gray, int width, int left, int top, int w, int h) {
        if (gray == null
                || width <= 0
                || gray.length % width != 0
                || left < 0
                || top < 0
                || w < 4
                || h < 9
                || (long) left + w > width
                || (long) top + h > gray.length / width) return false;
        int[] min = new int[h], max = new int[h], count = new int[h];
        java.util.Arrays.fill(min, w);
        java.util.Arrays.fill(max, -1);
        for (int y = 0; y < h; y++) {
            int rowBase = (top + y) * width + left;
            for (int x = 0; x < w; x++)
                if ((gray[rowBase + x] & 255) < 165) {
                    min[y] = Math.min(min[y], x);
                    max[y] = x;
                    count[y]++;
                }
        }
        int upperThin = 0, lowerPocket = 0, upperPocket = 0, footWide = 0;
        double high = 0, low = 0;
        int highRows = 0, lowRows = 0;
        int pocketWidth = Math.max(2, Math.round(w * .25f));
        for (int y = 0; y < h; y++) {
            if (y < h * .25f && count[y] > 0) {
                high += (min[y] + max[y]) * .5;
                highRows++;
            }
            if (y >= h * .27f && y < h * .47f && count[y] > 0) {
                low += (min[y] + max[y]) * .5;
                lowRows++;
            }
            if (y >= h * .1f && y < h * .4f && count[y] > 0 && max[y] - min[y] <= w * .55f)
                upperThin++;
            int blank = 0, longest = 0, rowBase = (top + y) * width + left;
            for (int x = min[y] + 1; x < max[y]; x++) {
                if ((gray[rowBase + x] & 255) >= 165) longest = Math.max(longest, ++blank);
                else blank = 0;
            }
            boolean pocket = longest >= pocketWidth;
            if (y < h * .4f && pocket) upperPocket++;
            if (y >= h * .45f && y < h * .88f && min[y] <= w * .3f && max[y] >= w * .65f && pocket)
                lowerPocket++;
            if (y >= h * .8f && max[y] - min[y] >= w * .45f) footWide++;
        }
        if (highRows == 0 || lowRows == 0
                || high / highRows - low / lowRows < w * .15f
                || lowerPocket < Math.max(3, Math.round(h * .2f))
                || footWide < 2) return false;
        if (upperThin >= Math.max(2, Math.round(h * .2f))
                && upperPocket <= Math.max(1, Math.round(h * .12f))) return true;

        // An italic six can have an open upper curl and one enclosed lower bowl.
        return upperPocket >= 2 && upperThin >= 2
                && OctaveClefDigit.holes(gray, width, left, top, w, h) == 1;
    }

    /** Source-rule removal can preserve an italic lower bowl but shorten the upper curl. */
    static boolean crossedItalicSix(byte[] gray, int width, int left, int top, int w, int h) {
        if (w < 6 || h < 12 || OctaveClefDigit.holes(gray, width, left, top, w, h) != 1) return false;
        int upperInk = 0, upperX = 0, shoulderInk = 0, shoulderX = 0, lowerPocket = 0;
        for (int y = 0; y < h; y++) {
            int first = w, last = -1, run = 0, pocket = 0;
            for (int x = 0; x < w; x++) {
                if ((gray[(top + y) * width + left + x] & 255) < 165) {
                    first = Math.min(first, x);
                    last = x;
                    pocket = Math.max(pocket, run);
                    run = 0;
                    if (y < h * .20) {
                        upperX += x;
                        upperInk++;
                    }
                    if (y >= h * .30 && y < h * .48) {
                        shoulderX += x;
                        shoulderInk++;
                    }
                } else if (last >= 0) run++;
            }
            if (y >= h * .48 && y < h * .88 && first < w * .4 && last > w * .65
                    && pocket >= Math.max(2, w / 8)) lowerPocket++;
        }
        return upperInk > 0 && shoulderInk > 0 && lowerPocket >= h * .22
                && upperX / (double) upperInk - shoulderX / (double) shoulderInk > w * .16;
    }

    /** A closed upper curl on an italic six is smaller and farther right than its bowl. */
    static boolean closedCurlSix(byte[] gray, int width, int left, int top, int w, int h) {
        if (OctaveClefDigit.holes(gray, width, left, top, w, h) != 2) return false;
        int[] count = new int[2], sumX = new int[2];
        for (int y = 0; y < h; y++) {
            int start = -1, end = -1, row = (top + y) * width + left;
            for (int x = 0; x < w; x++) {
                if ((gray[row + x] & 255) >= 165) continue;
                if (start < 0) start = x;
                end = x;
            }
            int lobe = y < h * .45f ? 0 : 1;
            for (int x = start + 1; x < end; x++) {
                if ((gray[row + x] & 255) < 165) continue;
                count[lobe]++;
                sumX[lobe] += x;
            }
        }
        return count[0] >= w * h * .012f && count[1] >= w * h * .038f
                && count[0] <= count[1] * .58f
                && sumX[0] / (float) count[0] - sumX[1] / (float) count[1] >= w * .20f;
    }
}
