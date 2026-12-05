// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Resolves blurred but separately visible crossbars of a compact printed sharp. */
final class CompactGraceSharpInk {
    private CompactGraceSharpInk() {}

    static boolean proves(byte[] original, byte[] prepared, int width, int height,
            int left, int top, int right, int bottom, float ownerY, float gap) {
        if (original == null || original == prepared || left < 3 || right + 1 >= width
                || top < 0 || bottom >= height || original.length != (long) width * height
                || prepared.length != original.length) return false;
        var raw = read(original, width, left, top, right, bottom, ownerY, gap);
        var corrected = read(prepared, width, left, top, right, bottom, ownerY, gap);
        return raw != null && corrected != null && Math.abs(raw.upper() - corrected.upper()) <= 1
                && Math.abs(raw.lower() - corrected.lower()) <= 1;
    }

    private record Bars(int upper, int lower) {}

    private static Bars read(byte[] gray, int width, int left, int top, int right, int bottom,
            float ownerY, float gap) {
        int columns = right - left + 1, rows = bottom - top + 1;
        int center = left + Math.round((columns - 1) * .39f);
        int upper = darkestRow(gray, width, center, top + Math.round(rows * .18f),
                top + Math.round(rows * .38f));
        int lower = darkestRow(gray, width, center, top + Math.round(rows * .63f),
                top + Math.round(rows * .78f));
        if (lower - upper < gap * .51f || lower - upper > gap * .85f
                || Math.abs((upper + lower) * .5f - ownerY) > gap * .25f) return null;
        int dark = Math.max(rowMean(gray, width, center, upper), rowMean(gray, width, center, lower));
        int trough = 0;
        for (int y = upper + 2; y <= lower - 2; y++)
            trough = Math.max(trough, rowMean(gray, width, center, y));
        if (dark > 120 || trough - dark < 15) return null;

        // The left lower shaft and both right shafts must protrude beyond the crossbars.
        // A natural has only one shaft beyond each of its two crossbars.
        int rightShaft = left + Math.round((columns - 1) * .52f);
        int leftShaft = left + Math.round((columns - 1) * .13f);
        int aboveFrom = top + Math.round(rows * .08f);
        int aboveTo = upper - 3;
        int belowFrom = lower + 3;
        int belowTo = bottom - 1;
        if (aboveTo < aboveFrom + 1 || belowTo < belowFrom + 1) return null;
        float upperRight = columnMean(gray, width, rightShaft, aboveFrom, aboveTo);
        if (columnMean(gray, width, center - 1, aboveFrom, aboveTo) - upperRight < 15
                || columnMean(gray, width, right - 1, aboveFrom, aboveTo) - upperRight < 20)
            return null;
        float valley = columnMean(gray, width, center - 1, belowFrom, belowTo);
        float lowerLeft = Math.min(columnMean(gray, width, leftShaft, belowFrom, belowTo),
                columnMean(gray, width, leftShaft - 1, belowFrom, belowTo));
        float lowerRight = Math.min(columnMean(gray, width, rightShaft, belowFrom, belowTo),
                columnMean(gray, width, rightShaft + 1, belowFrom, belowTo));
        return valley - lowerLeft >= 7 && valley - lowerRight >= 7
                && columnMean(gray, width, left - 2, belowFrom, belowTo) - lowerLeft >= 16
                && columnMean(gray, width, right - 1, belowFrom, belowTo) - lowerRight >= 15
                ? new Bars(upper, lower) : null;
    }

    private static int darkestRow(byte[] gray, int width, int center, int first, int last) {
        int best = first;
        for (int y = first + 1; y <= last; y++)
            if (rowMean(gray, width, center, y) < rowMean(gray, width, center, best)) best = y;
        return best;
    }

    private static int rowMean(byte[] gray, int width, int x, int y) {
        int at = y * width + x;
        return ((gray[at - 1] & 255) + (gray[at] & 255) + (gray[at + 1] & 255)) / 3;
    }

    private static float columnMean(byte[] gray, int width, int x, int first, int last) {
        int sum = 0;
        for (int y = first; y <= last; y++) sum += gray[y * width + x] & 255;
        return sum / (float) (last - first + 1);
    }
}
