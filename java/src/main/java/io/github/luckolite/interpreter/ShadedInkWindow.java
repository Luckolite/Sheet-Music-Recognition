// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** A bounded symbol window, retaining the existing threshold on unshaded paper. */
final class ShadedInkWindow {
    static int limit(
            byte[] gray, int w, int h, int left, int top, int right, int bottom, int normal) {
        return limit(gray, w, h, left, top, right, bottom, normal, 70, 35);
    }

    static int flatSpineLimit(
            byte[] gray, int w, int h, int left, int top, int right, int bottom, int normal) {
        return flatSpineLimit(gray, w, h, left, top, right, bottom, normal, null);
    }

    static int flatSpineLimit(
            byte[] gray,
            int w,
            int h,
            int left,
            int top,
            int right,
            int bottom,
            int normal,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        return limit(gray, w, h, left, top, right, bottom, normal, 100, 50, quarterBudget);
    }

    private static int limit(
            byte[] gray,
            int w,
            int h,
            int left,
            int top,
            int right,
            int bottom,
            int normal,
            int maxInk,
            int contrast) {
        return limit(gray, w, h, left, top, right, bottom, normal, maxInk, contrast, null);
    }

    private static int limit(
            byte[] gray,
            int w,
            int h,
            int left,
            int top,
            int right,
            int bottom,
            int normal,
            int maxInk,
            int contrast,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        if (gray == null) return normal;
        if (quarterBudget == null && paperKnownBright(gray, w, h, left, top, right, bottom))
            return normal;
        int[] histogram =
                (quarterBudget == null
                                || quarterBudget.allocate(
                                        (Math.max(0L, (long) (256))) + 1,
                                        32L * 1 + 8L * (Math.max(0L, (long) (256))))
                        ? new int[256]
                        : null);
        int n = 0;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int y = Math.max(0, top); y <= Math.min(h - 1, bottom); y++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    for (int x = Math.max(0, left); x <= Math.min(w - 1, right); x++) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                        histogram[gray[y * w + x] & 255]++;
                        n++;
                    }
                }
            }
        }

        if (n == 0) return normal;
        int ink = 0, paper = 255, sum = 0;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int i = 0; i < 256; i++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                sum += histogram[i];
                if (sum >= n * .02) {
                    ink = i;
                    break;
                }
            }
        }

        sum = 0;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int i = 0; i < 256; i++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                sum += histogram[i];
                if (sum >= n * .9) {
                    paper = i;
                    break;
                }
            }
        }

        if (paper >= 185 || paper < 60 || ink >= maxInk || paper - ink < contrast) return normal;
        return Math.min(paper - 12, Math.round(ink + (paper - ink) * .55f));
    }

    private static boolean paperKnownBright(
            byte[] gray, int w, int h, int left, int top, int right, int bottom) {
        if (gray == null || w <= 0 || h <= 0 || (long) w * h != gray.length) return false;
        int x0 = Math.max(0, left), x1 = Math.min(w - 1, right);
        int y0 = Math.max(0, top), y1 = Math.min(h - 1, bottom);
        if (x1 < x0 || y1 < y0) return false;
        int area = (x1 - x0 + 1) * (y1 - y0 + 1);
        // The 90th percentile cannot fall below 185 once too few darker pixels remain.
        int needBright = area - (int) Math.ceil(area * .9) + 1;
        // Bound extra scanning when the normal histogram is still needed.
        int checks = Math.max(needBright, area / 4);
        for (int y = y0; y <= y1 && checks > 0; y++) {
            int first = y * w + x0;
            int count = Math.min(checks, x1 - x0 + 1);
            for (int x = first, end = first + count; x < end; x++)
                if ((gray[x] & 255) >= 185 && --needBright == 0) return true;
            checks -= count;
        }
        return false;
    }
}
