// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** The diagonal raster scan used by this build's slashed grace flag proof. */
final class SlashedGraceFlagScan {
    static final boolean REJECT_SHORT_SCAN = true;

    private SlashedGraceFlagScan() {}

    static int scan(
            byte[] gray,
            int width,
            int height,
            int left,
            int right,
            int top,
            int bottom,
            int threshold,
            float gap,
            boolean[] rules) {
        int maxRootSpacing = Math.max(2, Math.round(gap * .16f));
        int span = right - left;
        int total = left > right ? 0 : span + 1;
        float minimum = total * .90f;
        for (float contrast : new float[] {.8f, 1f}) {
            int th = Math.round(threshold * contrast);
            int bands = 0, previous = -1;
            boolean slash = false;
            for (int y = top; y <= bottom; y++) {
                int rootRow = Math.round((float) y);
                if (total != 0 && (rootRow < 1 || rootRow >= height - 1)) continue;
                int rootMisses = total == 0 || hasColumnInk(gray, width, left, rootRow, th, rules)
                        ? 0 : 1;
                if (total - rootMisses < minimum) continue;
                boolean down = false;
                for (float slope = .75f; slope <= 2f; slope += .25f) {
                    if (!down && y + span * slope <= bottom) {
                        down = line(gray, width, height, left, right, y, slope, th, rules, rootMisses, total, minimum);
                    }
                    if (!slash) {
                        slash = line(gray, width, height, left, right, y, -slope, th, rules, rootMisses, total, minimum);
                    }
                    if (down && slash) break;
                }
                if (down) {
                    if (bands == 0 || y - previous > maxRootSpacing) bands++;
                    if (bands > 3) break;
                    previous = y;
                }
            }
            if (slash && bands > 0 && bands <= 3) return bands;
        }
        return 0;
    }

    private static boolean line(
            byte[] gray,
            int width,
            int height,
            int left,
            int right,
            int y,
            float slope,
            int threshold,
            boolean[] rules,
            int misses,
            int total,
            float minimum) {
        if (left > right) return true;
        for (int x = left + 1; x <= right; x++) {
            int yy = Math.round(y + (x - left) * slope);
            if (yy < 1 || yy >= height - 1) return false;
            if (!hasColumnInk(gray, width, x, yy, threshold, rules)
                    && total - ++misses < minimum) return false;
        }
        return true;
    }

    private static boolean hasColumnInk(
            byte[] gray, int width, int x, int y, int threshold, boolean[] rules) {
        int at = (y - 1) * width + x;
        for (int row = y - 1; row <= y + 1; row++, at += width) {
            if ((rules == null || !rules[row]) && (gray[at] & 255) < threshold) return true;
        }
        return false;
    }
}
