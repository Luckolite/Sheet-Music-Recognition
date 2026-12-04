// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;

/** Separates printed octave evidence from background texture and prose. */
final class OctaveMarkInkEvidence {
    private OctaveMarkInkEvidence() {}

    /** The loops of a letter in a typeset paragraph can look like a bare octave numeral. */
    static boolean proseOwned(PlayingTechniqueDetector.Word candidate,
            List<PlayingTechniqueDetector.Word> words, int width, int height) {
        for (var row : words) {
            if (candidate.left() < row.left() || candidate.right() > row.right()
                    || candidate.top() < row.top() || candidate.bottom() > row.bottom()
                    || !proseLine(row, width, height)) continue;
            float rowsHigh = row.bottom() - row.top();
            float leftTolerance = rowsHigh * height / width * .55f;
            for (var neighboring : words) {
                float rowDistance = Math.abs(row.top() - neighboring.top());
                if (rowDistance >= rowsHigh * .75f && rowDistance <= rowsHigh * 1.55f
                        && Math.abs(neighboring.left() - row.left()) <= leftTolerance
                        && neighboring.bottom() - neighboring.top() >= rowsHigh * .65f
                        && neighboring.bottom() - neighboring.top() <= rowsHigh * 1.5f
                        && proseLine(neighboring, width, height)) return true;
            }
        }
        return false;
    }

    private static boolean proseLine(PlayingTechniqueDetector.Word row, int width, int height) {
        float rowWidth = (row.right() - row.left()) * width;
        float rowHeight = (row.bottom() - row.top()) * height;
        if (rowWidth < rowHeight * 7 || rowWidth < width * .12f || rowHeight <= 0
                || row.text() == null) return false;
        var matcher = OctaveMarkDetector.PROSE_BODY.matcher(row.text());
        return matcher.find() && matcher.find() && matcher.find();
    }

    /** Remove dark paper texture from octave text and its dash evidence together. */
    static byte[] contrastedInk(byte[] gray, int width, int height) {
        if (gray == null || gray.length != (long) width * height || width <= 0 || height <= 0)
            return gray;
        byte[] result = gray;
        final int tile = 64;
        int[] histogram = new int[256];
        for (int top = 0; top < height; top += tile)
            for (int left = 0; left < width; left += tile) {
                int bottom = Math.min(height, top + tile), right = Math.min(width, left + tile);
                int pixels = (bottom - top) * (right - left);
                int target = (pixels * 85 + 99) / 100;
                if (hasBrightBackground(gray, width, top, bottom, left, right, pixels - target + 1))
                    continue;
                java.util.Arrays.fill(histogram, 0);
                for (int y = top; y < bottom; y++)
                    for (int x = left; x < right; x++) histogram[gray[y * width + x] & 255]++;
                int total = 0,
                        background = 255;
                for (int value = 0; value < 256; value++) {
                    total += histogram[value];
                    if (total >= target) {
                        background = value;
                        break;
                    }
                }
                // Ordinary high-contrast scans retain their exact pixels. On darker
                // paper, a stroke must lie below its local paper by the same margin
                // used for the numeral counters, suffixes and dotted-line chain.
                int shift = Math.max(0, 165 - (background - 24));
                if (shift == 0) continue;
                if (result == gray) result = gray.clone();
                for (int y = top; y < bottom; y++)
                    for (int x = left; x < right; x++)
                        result[y * width + x] =
                                (byte) Math.min(255, (gray[y * width + x] & 255) + shift);
            }
        return result;
    }

    private static boolean hasBrightBackground(
            byte[] gray, int width, int top, int bottom, int left, int right, int required) {
        // Enough pixels at or above 189 prove that the 85th percentile needs no shift.
        // Limit the probe on shaded tiles, which still use the exact histogram.
        int end = top + (bottom - top + 3) / 4;
        for (int y = top; y < end; y++) {
            int row = y * width;
            for (int i = row + left; i < row + right; i++)
                if ((gray[i] & 255) >= 189) required--;
            if (required <= 0) return true;
        }
        return false;
    }
}
