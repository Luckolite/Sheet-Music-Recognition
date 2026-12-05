// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Separates a bare shaft from branches that extend beyond both staff-rule flanks. */
final class PlainQuarterShaftInk {
    private PlainQuarterShaftInk() {}

    static boolean clear(byte[] labels, byte[] gray, int width, int height,
            int x, int tip, int direction, float gap) {
        return clear(labels, gray, width, height, x, tip, direction, gap, 0);
    }

    /** Only the outside paper sample moves past the independently proved divider. */
    static boolean clearBesideLeftDivider(byte[] labels, byte[] gray, int width, int height,
            int x, int tip, int direction, float gap) {
        return clear(labels, gray, width, height, x, tip, direction, gap, Math.round(gap * .5f));
    }

    private static boolean clear(byte[] labels, byte[] gray, int width, int height,
            int x, int tip, int direction, float gap, int leftFlankShift) {
        int wingNear = Math.round(gap * .48f), wingFar = Math.round(gap * 1.31f);
        int flankNear = Math.round(gap * 1.58f), flankFar = Math.round(gap * 2.05f);
        int beyond = Math.round(gap * .14f), within = Math.round(gap * 2.1f);
        int start = Math.min(tip + direction * beyond, tip - direction * within);
        int end = Math.max(tip + direction * beyond, tip - direction * within);
        if (x - flankFar - leftFlankShift < 0 || x + flankFar >= width || start < 0 || end >= height) return false;
        int minimumRun = Math.max(3, (int) Math.ceil(gap * .24f));
        int streak = 0, exposed = 0, rule = 0;
        for (int y = start; y <= end; y++) {
            int row = y * width;
            int left = mean(gray, row + x - flankFar - leftFlankShift, row + x - flankNear - leftFlankShift);
            int right = mean(gray, row + x + flankNear, row + x + flankFar);
            // Refuse a dark branch against the darker exposed paper flank.
            int limit = Math.min(181, Math.min(left, right) - 24);
            boolean branch = hasRun(gray, row + x - wingFar, row + x - wingNear, limit, minimumRun)
                    || hasRun(gray, row + x + wingNear, row + x + wingFar, limit, minimumRun)
                    || hasBeamMask(labels, row + x - wingFar, row + x - wingNear, minimumRun + 1)
                    || hasBeamMask(labels, row + x + wingNear, row + x + wingFar, minimumRun + 1);
            streak = branch ? streak + 1 : 0;
            if (streak >= 2) return false;
            if (!branch && Math.min(left, right) >= 187) exposed++;
            if (!branch && Math.max(left, right) <= 177) rule++;
        }
        return exposed >= gap * .7f && rule >= 2;
    }

    static boolean slurBelowTip(byte[] labels, byte[] gray, int width, int height,
            int x, int tip, float headY, float gap) {
        int near = Math.round(gap * .24f), far = (int) Math.floor(gap * .75f);
        int top = tip - Math.round(gap * .16f), bottom = tip + Math.round(gap * 1.40f);
        int bowTop = Math.round(headY - gap * .98f), bowBottom = Math.round(headY - gap * .52f);
        if (x - far < 0 || x + far >= width || top < 0 || bowBottom >= height
                || bowTop <= bottom || bowBottom < bowTop) return false;
        for (int y = top; y <= bottom; y++) {
            int row = y * width;
            for (int dx = near; dx <= far; dx++)
                if ((gray[row + x - dx] & 255) < 200 || (gray[row + x + dx] & 255) < 200
                        || labels[row + x - dx] == OmrMeasurePostProcessor.SYMBOL
                        || labels[row + x + dx] == OmrMeasurePostProcessor.SYMBOL) return false;
        }
        int narrowColumns = 0, maximumThickness = Math.round(gap * .32f);
        for (int dx = near; dx <= far; dx++) {
            int dark = 0;
            for (int y = bowTop; y <= bowBottom; y++)
                if ((gray[y * width + x + dx] & 255) < 190) dark++;
            if (dark >= 2 && dark <= maximumThickness) narrowColumns++;
        }
        return narrowColumns >= (far - near + 1) * .8f;
    }

    private static boolean hasRun(byte[] gray, int first, int last, int limit, int minimum) {
        int run = 0;
        for (int at = first; at <= last; at++) {
            run = (gray[at] & 255) < limit ? run + 1 : 0;
            if (run == minimum) return true;
        }
        return false;
    }

    private static boolean hasBeamMask(byte[] labels, int first, int last, int minimum) {
        int run = 0;
        for (int at = first; at <= last; at++) {
            run = labels[at] == OmrMeasurePostProcessor.SYMBOL ? run + 1 : 0;
            if (run == minimum) return true;
        }
        return false;
    }

    private static int mean(byte[] gray, int first, int last) {
        int sum = 0;
        for (int at = first; at <= last; at++) sum += gray[at] & 255;
        return sum / (last - first + 1);
    }
}
