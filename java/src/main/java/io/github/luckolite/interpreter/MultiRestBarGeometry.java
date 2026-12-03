// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Raster geometry of capped multi-measure rest bars. */
final class MultiRestBarGeometry {
    private MultiRestBarGeometry() {}

    /** A short H-rest can be much narrower than the surrounding empty engraved measure. */
    static MeasureRegion cappedRestWindow(
            byte[] gray, int width, int height, MeasureRegion region) {
        int left = clamp(Math.round(region.left() * width), 0, width - 1);
        int right = clamp(Math.round(region.right() * width), left, width - 1);
        int top = clamp(Math.round(region.top() * height), 0, height - 1);
        int bottom = clamp(Math.round(region.bottom() * height), top, height - 1);
        int regionHeight = bottom - top + 1;
        for (int y = top + Math.round(regionHeight * .18f);
                y <= bottom - Math.round(regionHeight * .12f);
                y++) {
            for (int x = left; x <= right; x++) {
                if ((gray[y * width + x] & 255) > 150) continue;
                int start = x;
                while (x < right && (gray[y * width + x + 1] & 255) <= 150) x++;
                int end = x, span = end - start + 1;
                if (span < 12 || span > regionHeight * 2.4f) continue;
                int bandTop = y, bandBottom = y;
                while (bandTop > top && filledBarRow(gray, width, start, end, bandTop - 1))
                    bandTop--;
                while (bandBottom < bottom && filledBarRow(gray, width, start, end, bandBottom + 1))
                    bandBottom++;
                if (!PrintedRestBarHeads.proved(
                        gray, width, height, start, bandTop, end, bandBottom)) continue;
                int padding = Math.max(2, Math.round(regionHeight * .08f));
                return new MeasureRegion(
                        Math.max(left, start - padding) / (float) width,
                        Math.min(right, end + padding) / (float) width,
                        region.top(),
                        region.bottom());
            }
        }
        return null;
    }

    private static boolean filledBarRow(byte[] gray, int width, int left, int right, int y) {
        int row = y * width;
        float required = (right - left + 1) * .80f;
        int ink = 0;
        for (int at = row + left, end = row + right; at <= end; at++) {
            if ((gray[at] & 255) <= 150 && ++ink >= required) return true;
            if (ink + end - at < required) return false;
        }
        return ink >= required;
    }

    static int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }
}
