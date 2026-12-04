// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Connected printed arms and row runs for bow marks. */
final class BowRasterConnectivity {
    private BowRasterConnectivity() {}

    /** Each admitted interval is literal contiguous row ink. Carry every reachable
     * interval, so no favorable branch selection or missing-row bridge is hidden.
     * Bands may share ink only where their existing geometric tolerances overlap. */
    static boolean connectedBowArmRows(
            int[] minL,
            int[] maxL,
            int[] countL,
            int[] minR,
            int[] maxR,
            int[] countR,
            int w,
            int h,
            int first,
            double top,
            double slope,
            double tol,
            boolean right) {
        int p0 = 0, q0 = -1, p1 = 0, q1 = -1;
        for (int row = first; row < h; row++) {
            double y = row / (double) (h - 1),
                    center = right ? 1 - (y - top) / slope : (y - top) / slope;
            double radius = tol * Math.sqrt(1 + slope * slope) / slope;
            int bandL = (int) Math.floor((center - radius) * (w - 1)) + 1;
            int bandR = (int) Math.ceil((center + radius) * (w - 1)) - 1;
            int a0 = 0, b0 = -1, a1 = 0, b1 = -1;
            for (int side = 0; side < 2; side++) {
                int count = side == 0 ? countL[row] : countR[row];
                if (count == 0) continue;
                int a = Math.max(bandL, side == 0 ? minL[row] : minR[row]);
                int b = Math.min(bandR, side == 0 ? maxL[row] : maxR[row]);
                if (a > b) continue;
                if (row != first
                        && !((p0 <= q0 && a <= q0 + 1 && b >= p0 - 1)
                                || (p1 <= q1 && a <= q1 + 1 && b >= p1 - 1))) continue;
                if (side == 0) {
                    a0 = a;
                    b0 = b;
                } else {
                    a1 = a;
                    b1 = b;
                }
            }
            if (a0 > b0 && a1 > b1) return false;
            p0 = a0;
            q0 = b0;
            p1 = a1;
            q1 = b1;
        }
        return true;
    }

    /** Every complete wide down-bow pixel belongs to its connected cap, one
     * attached raster shoulder, or one of two ordered independently ending legs. */
    static boolean completeWideDownBowRows(boolean[] ink, int width, int height) {
        int capEnd = 0, priorLeft = -1, priorRight = -1;
        for (; capEnd < height; capEnd++) {
            int[] bounds = new int[4];
            int runs = literalBowRowRuns(ink, width, capEnd, bounds);
            if (runs != 1) break;
            if (capEnd > 0 && (bounds[0] > priorRight + 1 || bounds[1] < priorLeft - 1))
                return false;
            priorLeft = bounds[0];
            priorRight = bounds[1];
        }
        if (capEnd < 2 || capEnd >= height) return false;
        for (int shoulder = 0; shoulder <= 1; shoulder++) {
            int first = capEnd + shoulder;
            if (first >= height) continue;
            if (shoulder == 1) {
                boolean attached = true;
                for (int x = 0; x < width; x++)
                    if (ink[capEnd * width + x] && (x < priorLeft - 1 || x > priorRight + 1))
                        attached = false;
                if (!attached) continue;
            }
            int[] previous = new int[4];
            if (literalBowRowRuns(ink, width, first, previous) != 2) continue;
            if (!bowIntervalTouchesRow(ink, width, first - 1, previous[0], previous[1])
                    || !bowIntervalTouchesRow(ink, width, first - 1, previous[2], previous[3]))
                continue;
            int leftRows = 1, rightRows = 1;
            boolean leftAlive = true, rightAlive = true, valid = true;
            for (int row = first + 1; row < height; row++) {
                int[] bounds = new int[4];
                int runs = literalBowRowRuns(ink, width, row, bounds);
                if (runs == 2) {
                    if (!leftAlive
                            || !rightAlive
                            || bounds[0] > previous[1] + 1
                            || bounds[1] < previous[0] - 1
                            || bounds[2] > previous[3] + 1
                            || bounds[3] < previous[2] - 1
                            || bounds[0] <= previous[3] + 1 && bounds[1] >= previous[2] - 1
                            || bounds[2] <= previous[1] + 1 && bounds[3] >= previous[0] - 1) {
                        valid = false;
                        break;
                    }
                    previous = bounds;
                    leftRows++;
                    rightRows++;
                } else if (runs == 1) {
                    boolean touchesLeft =
                            bounds[0] <= previous[1] + 1 && bounds[1] >= previous[0] - 1;
                    boolean touchesRight =
                            bounds[0] <= previous[3] + 1 && bounds[1] >= previous[2] - 1;
                    boolean left = leftAlive && touchesLeft, right = rightAlive && touchesRight;
                    if (left == right || touchesLeft && touchesRight) {
                        valid = false;
                        break;
                    }
                    if (left) {
                        previous[0] = bounds[0];
                        previous[1] = bounds[1];
                        rightAlive = false;
                        leftRows++;
                    } else {
                        previous[2] = bounds[0];
                        previous[3] = bounds[1];
                        leftAlive = false;
                        rightRows++;
                    }
                } else {
                    valid = false;
                    break;
                }
            }
            if (valid && leftRows >= capEnd && rightRows >= capEnd) return true;
        }
        return false;
    }

    /** Returns a refusal sentinel on a third run; no branch is discarded. */
    private static int literalBowRowRuns(boolean[] ink, int width, int row, int[] bounds) {
        int runs = 0;
        for (int x = 0; x < width; x++) {
            if (!ink[row * width + x]) continue;
            if (runs == 2) return 3;
            bounds[2 * runs] = x;
            while (x + 1 < width && ink[row * width + x + 1]) x++;
            bounds[2 * runs + 1] = x;
            runs++;
        }
        return runs;
    }

    private static boolean bowIntervalTouchesRow(
            boolean[] ink, int width, int row, int left, int right) {
        for (int x = Math.max(0, left - 1); x <= Math.min(width - 1, right + 1); x++)
            if (ink[row * width + x]) return true;
        return false;
    }
}
