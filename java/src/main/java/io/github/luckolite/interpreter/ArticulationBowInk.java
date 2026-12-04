// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.NoteArticulationDetector.Glyph;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Complete raster evidence for printed up-bow and down-bow marks. */
final class ArticulationBowInk {
    private ArticulationBowInk() {}

    private record BowRowRun(int first, int last) {
        boolean touches(BowRowRun other) {
            return other != null && first <= other.last + 1 && last >= other.first - 1;
        }

        int width() {
            return last - first + 1;
        }
    }

    record BowCapProof(int firstRow, List<BowRowRun> auxiliary) {
        BowCapProof {
            auxiliary = List.copyOf(auxiliary);
        }

        boolean contains(int x, int y) {
            int row = y - firstRow;
            return row >= 0
                    && row < auxiliary.size()
                    && x >= auxiliary.get(row).first
                    && x <= auxiliary.get(row).last;
        }
    }

    static long completeUpBowCapWork(Glyph g) {
        int glyphLeft = g.left();
        int glyphRight = g.right();
        int glyphTop = g.top();
        int glyphBottom = g.bottom();
        int pixelCount = g.count();
        long w = glyphRight - glyphLeft + 1L, h = glyphBottom - glyphTop + 1L;
        return 16L * w * h + 64L * pixelCount + 192L * h + 512;
    }

    /** Complete literal row-run graph. One tiny cap overtrace must join exactly
     * one already proved arm within that arm's measured prior cap width. Every
     * component pixel remains in a literal run; no midpoint split or gap fill. */
    static BowCapProof completeUpBowCapProof(Glyph g, int width) {
        int glyphLeft = g.left();
        int glyphRight = g.right();
        int glyphTop = g.top();
        int glyphBottom = g.bottom();
        int[] pixels = g.pixels();
        int w = glyphRight - glyphLeft + 1, h = glyphBottom - glyphTop + 1;
        if (w < 3 || h < 3 || (long) w * h > Integer.MAX_VALUE) return null;
        boolean[] ink = new boolean[w * h];
        int leftTop = glyphBottom, rightTop = glyphBottom;
        for (int p : pixels) {
            int x = p % width, y = p / width;
            ink[(y - glyphTop) * w + x - glyphLeft] = true;
            if ((x - glyphLeft) / (double) (w - 1) < .25) leftTop = Math.min(leftTop, y);
            if ((x - glyphLeft) / (double) (w - 1) > .75) rightTop = Math.min(rightTop, y);
        }
        if (leftTop == glyphBottom || rightTop == glyphBottom) return null;
        var rows = new ArrayList<List<BowRowRun>>(h);
        for (int y = 0; y < h; y++) {
            var runs = new ArrayList<BowRowRun>(3);
            for (int x = 0; x < w; ) {
                if (!ink[y * w + x]) {
                    x++;
                    continue;
                }
                int first = x;
                while (x + 1 < w && ink[y * w + x + 1]) x++;
                runs.add(new BowRowRun(first, x));
                x++;
            }
            if (runs.isEmpty() || runs.size() > 3) return null;
            rows.add(runs);
        }
        int firstPair = Math.max(leftTop, rightTop) - glyphTop;
        BowRowRun priorLeft = null, priorRight = null, priorAux = null, priorMerged = null;
        int leftCapWidth = 0, rightCapWidth = 0, auxLeftWidth = 0, auxRightWidth = 0;
        int auxStart = -1, auxEnd = -1;
        boolean seenPair = false, joinedAux = false, merged = false;
        for (int y = 0; y < h; y++) {
            var runs = rows.get(y);
            if (y < firstPair) {
                if (runs.size() != 1 || priorMerged != null && !runs.get(0).touches(priorMerged))
                    return null;
                priorMerged = runs.get(0);
                continue;
            }
            if (merged) {
                if (runs.size() != 1 || !runs.get(0).touches(priorMerged)) return null;
                priorMerged = runs.get(0);
                continue;
            }
            if (runs.size() == 1) {
                if (!seenPair
                        || priorAux != null
                        || priorLeft == null
                        || priorRight == null
                        || !runs.get(0).touches(priorLeft)
                        || !runs.get(0).touches(priorRight)) return null;
                merged = true;
                priorMerged = runs.get(0);
                continue;
            }
            BowRowRun left = runs.get(0), right = runs.get(runs.size() - 1);
            if (!seenPair) {
                if (y != firstPair || runs.size() != 2) return null;
                if (priorMerged != null) {
                    if (leftTop < rightTop
                                    && (!left.touches(priorMerged) || right.touches(priorMerged))
                            || rightTop < leftTop
                                    && (!right.touches(priorMerged) || left.touches(priorMerged)))
                        return null;
                }
                if (left.first >= w * .25 || right.last <= w * .75) return null;
                seenPair = true;
            } else if (!left.touches(priorLeft)
                    || !right.touches(priorRight)
                    || left.touches(priorRight)
                    || right.touches(priorLeft)) return null;
            if (runs.size() == 3) {
                BowRowRun aux = runs.get(1);
                if (joinedAux
                        || auxStart < 0 && priorAux != null
                        || auxStart >= 0 && y != auxEnd + 1
                        || priorAux != null && !aux.touches(priorAux)) return null;
                if (priorLeft != null && aux.touches(priorLeft)
                        || priorRight != null && aux.touches(priorRight)
                        || priorAux != null && (left.touches(priorAux) || right.touches(priorAux)))
                    return null;
                if (auxStart < 0) {
                    auxStart = y;
                    auxLeftWidth = leftCapWidth;
                    auxRightWidth = rightCapWidth;
                    if (priorLeft != null && aux.touches(priorLeft)
                            || priorRight != null && aux.touches(priorRight)) return null;
                }
                auxEnd = y;
                priorAux = aux;
            } else if (priorAux != null) {
                boolean joinLeft = priorAux.touches(left), joinRight = priorAux.touches(right);
                if (joinLeft == joinRight) return null;
                int capWidth = joinLeft ? auxLeftWidth : auxRightWidth;
                int top = (joinLeft ? leftTop : rightTop) - glyphTop;
                if (capWidth < 1 || auxStart - top > capWidth || y - top > capWidth) return null;
                for (int row = auxStart; row <= auxEnd; row++) {
                    var pair = rows.get(row);
                    BowRowRun middle = pair.get(1), trunk = joinLeft ? pair.get(0) : pair.get(2);
                    if (joinLeft
                            ? middle.last - trunk.last > capWidth + 1
                            : trunk.first - middle.first > capWidth + 1) return null;
                }
                joinedAux = true;
                priorAux = null;
            }
            if (auxStart < 0) {
                leftCapWidth = Math.max(leftCapWidth, left.width());
                rightCapWidth = Math.max(rightCapWidth, right.width());
            }
            priorLeft = left;
            priorRight = right;
        }
        if (!seenPair || !merged || auxStart < 0 || !joinedAux) return null;
        double tip = 0;
        int tips = 0;
        for (int p : pixels)
            if (p / width >= glyphBottom - (h - 1) * .15) {
                tip += p % width;
                tips++;
            }
        if (tips == 0) return null;
        double apex = (tip / tips - glyphLeft) / (w - 1),
                ly = (leftTop - glyphTop) / (double) (h - 1),
                ry = (rightTop - glyphTop) / (double) (h - 1),
                tol = .14 + 1.0 / Math.min(w - 1, h - 1);
        if (apex < .2
                || apex > .85
                || ly > .45
                || ry > .45
                || !literalBowArmBandPath(
                        rows, leftTop - glyphTop, ly, (1 - ly) / apex, tol, false, w, h)
                || !literalBowArmBandPath(
                        rows, rightTop - glyphTop, ry, (1 - ry) / (1 - apex), tol, true, w, h))
            return null;
        var auxiliary = new ArrayList<BowRowRun>(auxEnd - auxStart + 1);
        for (int row = auxStart; row <= auxEnd; row++) auxiliary.add(rows.get(row).get(1));
        return new BowCapProof(auxStart, auxiliary);
    }

    /** Carry every actual run intersecting the old finite arm band; never bridge
     * a white row or favor one branch before its rival is checked. */
    private static boolean literalBowArmBandPath(
            List<List<BowRowRun>> rows,
            int first,
            double top,
            double slope,
            double tol,
            boolean right,
            int w,
            int h) {
        var reachable = new ArrayList<BowRowRun>();
        for (int row = first; row < h; row++) {
            double y = row / (double) (h - 1),
                    center = right ? 1 - (y - top) / slope : (y - top) / slope,
                    radius = tol * Math.sqrt(1 + slope * slope) / slope;
            int bandL = (int) Math.floor((center - radius) * (w - 1)) + 1,
                    bandR = (int) Math.ceil((center + radius) * (w - 1)) - 1;
            var next = new ArrayList<BowRowRun>();
            for (var run : rows.get(row)) {
                int a = Math.max(bandL, run.first), b = Math.min(bandR, run.last);
                if (a > b) continue;
                var actual = new BowRowRun(a, b);
                boolean connected = row == first;
                for (var prior : reachable) if (actual.touches(prior)) connected = true;
                if (connected) next.add(actual);
            }
            if (next.isEmpty()) return false;
            reachable = next;
        }
        return true;
    }

    /** Complete two-arm row support supplement; original approximate fit stays unchanged.
     * The bowMarks caller prepays 12count+64height+128 additional work.
     * No raw raster queries: only its complete immutable connected component. */
    static boolean completeUpBowRowsStrict(Glyph g, int width) {
        int glyphLeft = g.left();
        int glyphRight = g.right();
        int glyphTop = g.top();
        int glyphBottom = g.bottom();
        int[] pixels = g.pixels();
        int w = glyphRight - glyphLeft + 1, h = glyphBottom - glyphTop + 1;
        double tip = 0;
        int tips = 0, leftTop = glyphBottom, rightTop = glyphBottom;
        for (int p : pixels) {
            int x = p % width, y = p / width;
            if (y >= glyphBottom - (h - 1) * .15) {
                tip += x;
                tips++;
            }
            if ((x - glyphLeft) / (double) (w - 1) < .25) leftTop = Math.min(leftTop, y);
            if ((x - glyphLeft) / (double) (w - 1) > .75) rightTop = Math.min(rightTop, y);
        }
        if (tips == 0) return false;
        double apex = (tip / tips - glyphLeft) / (w - 1),
                ly = (leftTop - glyphTop) / (double) (h - 1),
                ry = (rightTop - glyphTop) / (double) (h - 1);
        double ls = (1 - ly) / apex,
                rs = (1 - ry) / (1 - apex),
                tol = .14 + 1.0 / Math.min(w - 1, h - 1);
        int[] minL = new int[h],
                maxL = new int[h],
                countL = new int[h],
                minR = new int[h],
                maxR = new int[h],
                countR = new int[h];
        Arrays.fill(minL, Integer.MAX_VALUE);
        Arrays.fill(minR, Integer.MAX_VALUE);
        Arrays.fill(maxL, -1);
        Arrays.fill(maxR, -1);
        for (int p : pixels) {
            int xx = p % width - glyphLeft, yy = p / width - glyphTop;
            double x = xx / (double) (w - 1), y = yy / (double) (h - 1);
            double xl = apex * (y - ly) / (1 - ly),
                    xr = 1 - (1 - apex) * (y - ry) / (1 - ry),
                    mid = (xl + xr) * .5;
            if (x <= mid) {
                minL[yy] = Math.min(minL[yy], xx);
                maxL[yy] = Math.max(maxL[yy], xx);
                countL[yy]++;
            } else {
                minR[yy] = Math.min(minR[yy], xx);
                maxR[yy] = Math.max(maxR[yy], xx);
                countR[yy]++;
            }
        }
        boolean separated = false, merged = false;
        for (int y = 0; y < h; y++) {
            if (countL[y] > 0 && countL[y] != maxL[y] - minL[y] + 1
                    || countR[y] > 0 && countR[y] != maxR[y] - minR[y] + 1) return false;
            boolean two = countL[y] > 0 && countR[y] > 0 && maxL[y] + 1 < minR[y];
            // A complete pair can close into its thick/rounded tip once. An
            // interior crossbar cannot close then reopen the two physical arms.
            if (two) {
                if (merged) return false;
                separated = true;
            } else if (separated) merged = true;
        }
        return BowRasterConnectivity.connectedBowArmRows(
                        minL,
                        maxL,
                        countL,
                        minR,
                        maxR,
                        countR,
                        w,
                        h,
                        leftTop - glyphTop,
                        ly,
                        ls,
                        tol,
                        false)
                && BowRasterConnectivity.connectedBowArmRows(
                        minL,
                        maxL,
                        countL,
                        minR,
                        maxR,
                        countR,
                        w,
                        h,
                        rightTop - glyphTop,
                        ry,
                        rs,
                        tol,
                        true);
    }

    /** A complete cap and two measured legs, including a thick engraved cap. */
    static boolean measuredDownBowShape(Glyph g, int width) {
        int glyphLeft = g.left();
        int glyphRight = g.right();
        int glyphTop = g.top();
        int glyphBottom = g.bottom();
        int[] pixels = g.pixels();
        int h = glyphBottom - glyphTop + 1, w = glyphRight - glyphLeft + 1;
        if (w < 5 || h < 5) return false;
        // The caller prepays the larger contrast rectangle. This local occupancy
        // table uses only the already extracted complete component, not gray reads.
        boolean[] ink = new boolean[w * h];
        int[] count = new int[h], left = new int[h], right = new int[h];
        java.util.Arrays.fill(left, Integer.MAX_VALUE);
        java.util.Arrays.fill(right, -1);
        for (int p : pixels) {
            int y = p / width - glyphTop, x = p % width - glyphLeft;
            ink[y * w + x] = true;
            count[y]++;
            left[y] = Math.min(left[y], x);
            right[y] = Math.max(right[y], x);
        }
        int first = 0;
        if (count[0] < w * .9f) {
            if (count[1] < w * .9f || count[0] == 0 || left[0] < left[1] || right[0] > right[1])
                return false;
            first = 1;
        }
        int capEnd = first;
        while (capEnd < h && count[capEnd] >= w * .9f) capEnd++;
        int capRows = capEnd - first;
        if (capRows < 2) return false;
        // One raster shoulder is permitted only when each of its actual pixels
        // touches the fully observed cap above. All subsequent rows are two legs.
        for (int shoulder = 0; shoulder <= 1; shoulder++) {
            int legStart = capEnd + shoulder;
            if (h - legStart < capRows || legStart >= h) continue;
            boolean valid = true;
            if (shoulder == 1)
                for (int x = 0; x < w; x++)
                    if (ink[capEnd * w + x]) {
                        boolean attached = false;
                        for (int dx = -1; dx <= 1; dx++)
                            if (x + dx >= 0 && x + dx < w && ink[(capEnd - 1) * w + x + dx])
                                attached = true;
                        if (!attached) {
                            valid = false;
                            break;
                        }
                    }
            int lastL0 = -1, lastL1 = -1, lastR0 = -1, lastR1 = -1;
            for (int y = legStart; valid && y < h; y++) {
                int[] bounds = new int[4];
                int runs = 0;
                boolean in = false;
                for (int x = 0; x < w; x++) {
                    boolean at = ink[y * w + x];
                    if (at && !in) {
                        if (runs == 2) {
                            valid = false;
                            break;
                        }
                        bounds[runs * 2] = x;
                        in = true;
                    }
                    if (in && (!at || x == w - 1)) {
                        bounds[runs * 2 + 1] = at ? x : x - 1;
                        runs++;
                        in = false;
                    }
                }
                if (!valid || runs != 2 || bounds[1] >= w * .30f || bounds[2] <= w * .70f) {
                    valid = false;
                    break;
                }
                if (y > legStart
                        && (bounds[0] > lastL1 + 1
                                || bounds[1] < lastL0 - 1
                                || bounds[2] > lastR1 + 1
                                || bounds[3] < lastR0 - 1)) {
                    valid = false;
                    break;
                }
                lastL0 = bounds[0];
                lastL1 = bounds[1];
                lastR0 = bounds[2];
                lastR1 = bounds[3];
            }
            if (valid) return true;
        }
        return false;
    }

    static boolean completeDownBowShape(Glyph g, int width) {
        int glyphLeft = g.left();
        int glyphRight = g.right();
        int glyphTop = g.top();
        int glyphBottom = g.bottom();
        int[] pixels = g.pixels();
        int pixelCount = g.count();
        float gw = glyphRight - glyphLeft, gh = glyphBottom - glyphTop;
        int hits = 0, interior = 0;
        boolean[] cap = new boolean[10], legL = new boolean[10], legR = new boolean[10];
        for (int pixel : pixels) {
            float x = (pixel % width - glyphLeft) / Math.max(1, gw),
                    y = (pixel / width - glyphTop) / Math.max(1, gh);
            if (y < .35f || x < .30f || x > .70f) hits++;
            else interior++;
            if (y < .35f) cap[Math.min(9, (int) (x * 10))] = true;
            if (x < .30f) legL[Math.min(9, (int) (y * 10))] = true;
            if (x > .70f) legR[Math.min(9, (int) (y * 10))] = true;
        }
        int a = 0, b = 0, c = 0;
        for (int i = 0; i < 10; i++) {
            if (cap[i]) a++;
            if (legL[i]) b++;
            if (legR[i]) c++;
        }
        // One quantized shoulder pixel may cross the cap/leg boundary.
        return hits >= pixelCount * .9f && interior < pixelCount * .08f + 1 && a >= 9 && b >= 9 && c >= 9;
    }
}
