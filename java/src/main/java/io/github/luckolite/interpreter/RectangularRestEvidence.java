// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.SixteenthRestDetector.Staff;

/** Checks literal half-rest and whole-rest geometry. */
final class RectangularRestEvidence {
    private RectangularRestEvidence() {}

    /**
     * A half-rest is a filled rectangle sitting on the middle staff rule. Require flat, wide rows:
     * an oval head or thin articulation is not a rest.
     */
    static boolean halfRest(
            Staff staff,
            int top,
            boolean[] line,
            int[] ink,
            int left,
            int right,
            int minY,
            int maxY) {
        return halfRest(staff, top, line, ink, left, right, minY, maxY, null);
    }

    static boolean halfRest(
            Staff staff,
            int top,
            boolean[] line,
            int[] ink,
            int left,
            int right,
            int minY,
            int maxY,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        float gap = staff.gap(), middle = staff.top() + 2 * gap;
        int h = maxY - minY + 1, w = right - left + 1;
        // The last retained row lies on an integer raster after line-edge removal.
        // Round its allowed distance up so a fractional staff gap cannot reject
        // an otherwise complete rectangle by less than one pixel.
        if (h < gap * .25f
                || h > gap * .65f
                || minY < middle - gap * .7f
                || maxY > middle
                || middle - maxY > Math.ceil(gap * .25f)) return false;
        int rows = 0;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int y = minY; y <= maxY; y++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                if (!line[y - top]) {
                    if (ink[y - top] < w * .80f) return false;
                    rows++;
                }
            }
        }

        return rows >= Math.max(3, Math.round(gap * .25f));
    }

    /**
     * A whole-rest rectangle hangs below the second rule, unlike a half rest resting above the
     * middle rule. Retain the same flat-row/height proof.
     */
    static int[] wholeRest(
            byte[] gray, int width, Staff staff, int top, int[] ink, int left, int right) {
        return wholeRest(gray, width, staff, top, ink, left, right, null);
    }

    static int[] wholeRest(
            byte[] gray,
            int width,
            Staff staff,
            int top,
            int[] ink,
            int left,
            int right,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        float gap = staff.gap(), rule = staff.top() + gap;
        int w = right - left + 1, first = ink.length + top, last = -1, outside = 0;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int i = 0; i < ink.length; i++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                int y = top + i;
                if (y >= rule && y <= rule + gap * .7f && ink[i] >= w * .45f) {
                    first = Math.min(first, y);
                    last = y;
                }
            }
        }

        if (last < first) return null;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int i = 0; i < ink.length; i++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                if (top + i < first || top + i > last) outside += ink[i];
            }
        }

        // An isolated scan speck is not part of the hanging rectangle; a stem,
        // hook, oval edge or any substantial disconnected ink still rejects it.
        if (outside > Math.max(1, Math.round(gap * .12f))) return null;
        int minY = first, maxY = last, h = maxY - Math.round(rule);
        if (h < gap * .25f
                || h > gap * .65f
                || maxY > rule + gap * .7f
                || minY < rule
                || minY - rule > Math.ceil(gap * .25f)) return null;
        // A detached rectangle between the rules is not a hanging rest. The
        // broad rule mask may hide the join, so inspect the original pixels.
        int blankRows = 0;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int y = Math.max(0, Math.round(rule) + 1); y < minY; y++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                int dark = 0;
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    for (int x = left; x <= right; x++) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        if ((gray[y * width + x] & 255) < 170) dark++;
                    }
                }

                if (dark < w * .8f && ++blankRows > 1) return null;
            }
        }

        int rows = 0;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int y = Math.max(0, Math.round(rule) + 1); y <= maxY; y++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                int dark = 0;
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    for (int x = left; x <= right; x++) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        if ((gray[y * width + x] & 255) < 170) dark++;
                    }
                }

                if (dark < w * .80f) {
                    if (y >= minY && (y != maxY || dark < w * .45f)) return null;
                } else rows++;
            }
        }

        return rows >= Math.max(3, Math.round(gap * .25f))
                ? (quarterBudget == null
                                || quarterBudget.allocate(
                                        (Math.max(0L, (long) (2))) + 1,
                                        32L * 1 + 8L * (Math.max(0L, (long) (2))))
                        ? new int[] {minY, maxY}
                        : null)
                : null;
    }
}
