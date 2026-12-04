// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static io.github.luckolite.interpreter.TripletRhythmDetector.NUMERAL_INK_LIMIT;

/** Raster shape checks for printed tuplet digits. */
final class TupletNumeralShapes {
    private TupletNumeralShapes() {}

    static boolean looksLikeFingerFour(
            byte[] gray, int width, int area, int minX, int maxX, int minY, int maxY) {
        int glyphWidth = maxX - minX + 1, glyphHeight = maxY - minY + 1;
        float fill = area / (float) (glyphWidth * glyphHeight);
        if (fill < .14f || fill > .66f) return false;
        int[] rows = new int[glyphHeight];
        int[] columns = new int[glyphWidth];
        int upperLeft = 0, lowerLeft = 0;
        for (int y = minY; y <= maxY; y++)
            for (int x = minX; x <= maxX; x++) {
                if ((gray[y * width + x] & 0xff) > 165) continue;
                int localX = x - minX, localY = y - minY;
                rows[localY]++;
                columns[localX]++;
                if (localX < glyphWidth * .55f && localY < glyphHeight * .58f) upperLeft++;
                if (localX < glyphWidth * .45f && localY > glyphHeight * .72f) lowerLeft++;
            }
        int rightSpine = 0;
        for (int x = Math.max(0, Math.round(glyphWidth * .52f)); x < glyphWidth; x++)
            rightSpine = Math.max(rightSpine, columns[x]);
        int middleCrossbar = 0;
        for (int y = Math.max(0, Math.round(glyphHeight * .36f));
                y <= Math.min(glyphHeight - 1, Math.round(glyphHeight * .74f));
                y++) middleCrossbar = Math.max(middleCrossbar, rows[y]);
        int topBar = 0;
        for (int y = 0; y < Math.max(1, Math.round(glyphHeight * .28f)); y++)
            topBar = Math.max(topBar, rows[y]);
        return rightSpine >= glyphHeight * .58f
                && middleCrossbar >= glyphWidth * .50f
                && topBar < glyphWidth * .68f
                && upperLeft >= Math.max(2, Math.round(area * .10f))
                && lowerLeft <= Math.max(2, Math.round(area * .16f));
    }

    static boolean looksLikeTwo(
            byte[] gray, int width, int area, int minX, int maxX, int minY, int maxY) {
        int glyphWidth = maxX - minX + 1, glyphHeight = maxY - minY + 1;
        float fill = area / (float) (glyphWidth * glyphHeight);
        if (fill < .13f || fill > .66f) return false;
        int[] rows = new int[glyphHeight];
        int upperRight = 0, lowerLeft = 0, lowerDiagonal = 0;
        for (int y = minY; y <= maxY; y++)
            for (int x = minX; x <= maxX; x++) {
                if ((gray[y * width + x] & 0xff) > 165) continue;
                int localX = x - minX, localY = y - minY;
                rows[localY]++;
                if (localX >= glyphWidth * .52f && localY <= glyphHeight * .48f) upperRight++;
                if (localX <= glyphWidth * .48f && localY >= glyphHeight * .52f) lowerLeft++;
                if (localX <= glyphWidth * .42f
                        && localY >= glyphHeight * .52f
                        && localY <= glyphHeight * .82f) lowerDiagonal++;
            }
        int topStroke = 0, bottomStroke = 0, rightSpine = 0, leftSpine = 0;
        for (int y = 0; y <= Math.min(glyphHeight - 1, Math.round(glyphHeight * .30f)); y++)
            topStroke = Math.max(topStroke, rows[y]);
        for (int y = Math.max(0, Math.round(glyphHeight * .70f)); y < glyphHeight; y++)
            bottomStroke = Math.max(bottomStroke, rows[y]);
        for (int x = Math.max(0, Math.round(glyphWidth * .58f)); x < glyphWidth; x++) {
            int run = 0;
            for (int y = minY; y <= maxY; y++) {
                run = (gray[y * width + minX + x] & 255) <= 165 ? run + 1 : 0;
                rightSpine = Math.max(rightSpine, run);
            }
        }
        for (int x = 0; x < Math.round(glyphWidth * .42f); x++) {
            int run = 0;
            for (int y = minY; y <= maxY; y++) {
                run = (gray[y * width + minX + x] & 255) <= 165 ? run + 1 : 0;
                leftSpine = Math.max(leftSpine, run);
            }
        }
        // A two has separated left terminals, not the long left spine of a
        // mirrored digit. Serifs must not manufacture diagonal evidence.
        return topStroke >= glyphWidth * .46f
                && bottomStroke >= glyphWidth * .52f
                && (rightSpine < glyphHeight * .90f
                        || descendingTwoStroke(gray, width, minX, minY, glyphWidth, glyphHeight))
                && leftSpine < glyphHeight * .50f
                && upperRight >= Math.max(2, Math.round(area * .10f))
                && lowerLeft >= Math.max(2, Math.round(area * .10f))
                && lowerDiagonal >= Math.max(2, (int) (area * .06f));
    }

    /** Bold twos may share one right-hand column while their middle stroke still descends left. */
    private static boolean descendingTwoStroke(
            byte[] gray, int width, int left, int top, int w, int h) {
        double upper = 0, lower = 0;
        int upperCount = 0, lowerCount = 0;
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++)
                if ((gray[(top + y) * width + left + x] & 255) <= 165) {
                    if (y >= h * .25 && y < h * .45) {
                        upper += x;
                        upperCount++;
                    }
                    if (y >= h * .55 && y < h * .75) {
                        lower += x;
                        lowerCount++;
                    }
                }
        return upperCount >= h * .2
                && lowerCount >= h * .2
                && upper / upperCount - lower / lowerCount >= w * .20;
    }

    static boolean looksLikeSeven(byte[] gray, int width, int left, int top, int w, int h) {
        // Broad top bar followed by one descending diagonal, without the lower
        // bowl/base of 2, closed counters of 8, or two lobes of 3.
        int broad = 0, upper = 0, lower = 0, upperRows = 0, lowerRows = 0;
        int previous = Integer.MAX_VALUE, reverse = 0;
        for (int y = 0; y < h; y++) {
            int min = w, max = -1, count = 0;
            for (int x = 0; x < w; x++)
                if (TripletRhythmDetector.dark(gray, width, left + x, top + y)) {
                    min = Math.min(min, x);
                    max = x;
                    count++;
                }
            if (max < 0) return false;
            if (y < h * .3f && max - min >= w * .65f) broad++;
            if (y >= h * .35f) {
                if (max - min > w * .55f
                        || y < h * .8f && count < Math.max(1, Math.round(w * .12f))) return false;
                int center = min + max;
                if (previous != Integer.MAX_VALUE && center > previous + 2) reverse++;
                previous = center;
                if (y < h * .55f) {
                    upper += center;
                    upperRows++;
                }
                if (y >= h * .8f) {
                    lower += center;
                    lowerRows++;
                }
            }
        }
        return broad >= Math.max(1, h / 12)
                && upperRows > 0
                && lowerRows > 0
                && reverse <= h / 10
                && upper / (float) upperRows - lower / (float) lowerRows >= w * .45f;
    }

    static boolean looksLikeFive(byte[] gray, int width, int left, int top, int w, int h) {
        int bars = 0, leftStem = 0, lowerOpen = 0, lowerPocket = 0, lowerEdge = -1, foot = -1;
        for (int y = 0; y < h; y++) {
            int min = w, max = -1;
            for (int x = 0; x < w; x++)
                if (TripletRhythmDetector.dark(gray, width, left + x, top + y)) {
                    min = Math.min(min, x);
                    max = Math.max(max, x);
                }
            // Italic fives can have a narrower cap than their lower bowl.
            if (y < h * .28f && max >= min && max - min + 1 >= w * .45f) bars++;
            if (y >= h * .18f && y < h * .42f && min <= w * .4f && max <= w * .6f && max >= min)
                leftStem++;
            if (y >= h * .48f && y < h * .82f) {
                lowerEdge = Math.max(lowerEdge, max);
                if (min >= w * .45f && max >= w * .7f) lowerOpen++;
                if (hasLobePocket(gray, width, left, top + y, w)) lowerPocket++;
            }
            // Include the final pixel band even when the glyph is shorter than 17 rows.
            if (y >= Math.min(h - 1, (int) Math.ceil(h * .94f))) foot = Math.max(foot, max);
        }
        return bars >= Math.max(2, h / 12)
                && leftStem >= Math.max(1, h / 12)
                && lowerOpen >= 1
                && lowerOpen + lowerPocket >= Math.max(2, h / 8)
                // A descending accent stroke may satisfy the cap and open-right rows,
                // but a five must curve back into a lower bowl at its foot.
                && foot >= 0
                && lowerEdge - foot >= Math.max(2, Math.round(w * .20f));
    }

    /** Neighboring disconnected ink cannot supply the lobes of this component. */
    static boolean looksLikeComponentThree(
            int[] component,
            int count,
            int sourceWidth,
            int sourceLeft,
            int sourceTop,
            int left,
            int top,
            int w,
            int h) {
        byte[] pixels = new byte[w * h];
        java.util.Arrays.fill(pixels, (byte) 255);
        int[] min = new int[h], max = new int[h];
        java.util.Arrays.fill(min, w);
        java.util.Arrays.fill(max, -1);
        for (int i = 0; i < count; i++) {
            int index = component[i], row = index / sourceWidth;
            int x = sourceLeft + index - row * sourceWidth - left;
            int y = sourceTop + row - top;
            pixels[y * w + x] = 0;
            min[y] = Math.min(min[y], x);
            max[y] = Math.max(max[y], x);
        }
        return looksLikeThree(pixels, w, 0, 0, w, h, min, max, count);
    }

    static boolean looksLikeThree(byte[] gray, int width, int left, int top, int w, int h) {
        int[] min = new int[h], max = new int[h];
        int area = 0;
        for (int y = 0; y < h; y++) {
            min[y] = w;
            max[y] = -1;
            for (int x = 0; x < w; x++)
                if (TripletRhythmDetector.dark(gray, width, left + x, top + y)) {
                    area++;
                    min[y] = Math.min(min[y], x);
                    max[y] = x;
                }
        }
        return looksLikeThree(gray, width, left, top, w, h, min, max, area);
    }

    static boolean looksLikeThree(byte[] gray, int width, int left, int top, int w, int h,
            int[] min, int[] max, int area) {
        int upperOpen = 0, lowerOpen = 0, upperPocket = 0, lowerPocket = 0;
        int upperRasterPocket = 0, lowerRasterPocket = 0;
        int upperLobe = -1, lowerLobe = -1, waist = w, waistLeft = w, lowerOpenLeft = w;
        float upperEnd = .36f + 1f / h;
        int pocketStart = Math.round(w * .25f), pocketWidth = Math.max(2, Math.round(w * .22f));
        float pocketEnd = w * .55f;
        for (int y = 0; y < h; y++) {
            // Staff-rule removal can leave a blank scanline through a rest hook.
            // No ink is not an opening or an indented waist of a printed 3.
            if (max[y] < 0) continue;
            float fraction = y / (float) h;
            // A row occupies a whole pixel band; include a short opening that
            // crosses a lobe boundary instead of discarding it at small sizes.
            float nextFraction = (y + 1) / (float) h;
            if (nextFraction > .15f && fraction <= upperEnd) {
                upperLobe = Math.max(upperLobe, max[y]);
                if (min[y] >= w * .40f) upperOpen++;
                int pocket = lobePocket(gray, (top + y) * width + left,
                        pocketStart, max[y], pocketWidth, pocketEnd);
                if (pocket == 2) upperPocket++;
                if (pocket != 0) upperRasterPocket++;
            }
            if (nextFraction > .60f && fraction <= .82f) {
                // The lower curve must bulge before the baseline; a 2 only widens at its foot.
                if (fraction <= .75f) lowerLobe = Math.max(lowerLobe, max[y]);
                // An italic lower bowl sits left of the upper bowl. Its opening
                // is relative to its own right edge, not the whole glyph width.
                if (max[y] >= w * .5f && min[y] >= Math.min(w * .40f, max[y] * .50f)) {
                    lowerOpen++;
                    lowerOpenLeft = Math.min(lowerOpenLeft, min[y]);
                }
                int pocket = lobePocket(gray, (top + y) * width + left,
                        pocketStart, max[y], pocketWidth, pocketEnd);
                if (pocket == 2) lowerPocket++;
                if (pocket != 0) lowerRasterPocket++;
            }
            if (fraction >= .37f && fraction <= .55f) {
                waist = Math.min(waist, max[y]);
                waistLeft = Math.min(waistLeft, min[y]);
            }
        }
        int required = Math.max(2, h / 12);
        // Curled terminals put ink on the left of an otherwise open lobe. Allow
        // that ink only with a wide interior pocket and a truly open row in each
        // lobe: a closed 8 and the solid upper-left stem of a 5 still fail.
        boolean upper = upperOpen >= required || upperOpen >= 1 && upperPocket >= required;
        boolean lower = lowerOpen >= required || lowerOpen >= 1 && lowerPocket >= required;
        int indentation = Math.max(1, (int) Math.floor(w * .08f));
        int foot = -1;
        for (int y = (int) Math.ceil(h * .92); y < h; y++) foot = Math.max(foot, max[y]);
        if (lowerLobe - foot < indentation || upperLobe - waist < indentation) return false;
        int capLeft = w;
        for (int y = 0, capEnd = Math.max(2, (int) Math.ceil(h * .10)); y < capEnd; y++)
            capLeft = Math.min(capLeft, min[y]);
        boolean capIndented = upperLobe - capLeft >= Math.max(2, (int) Math.ceil(w * .25f));
        int diagonalReach = Math.max(2, Math.round(h * .15f));
        double diagonalGrowth = Math.max(2, Math.ceil(w * .2f));
        int extendedSolidFoot = 0;
        for (int y = (int) Math.ceil(h * .55f); y < (int) Math.ceil(h * .92f); y++) {
            if (min[y] > w * .4f || max[y] - min[y] + 1 < w * .6f) continue;
            boolean growsFromDiagonal = false;
            for (int prior = Math.max(0, y - diagonalReach); prior < y; prior++)
                if (max[prior] >= 0
                        && max[y] - max[prior] >= diagonalGrowth
                        && min[y] <= min[prior] + indentation) {
                    growsFromDiagonal = true;
                    break;
                }
            if (!growsFromDiagonal) continue;
            int occupied = 0;
            for (int x = min[y]; x <= max[y]; x++)
                if (TripletRhythmDetector.dark(gray, width, left + x, top + y)) occupied++;
            if (occupied >= (max[y] - min[y] + 1) * .9f && ++extendedSolidFoot == required)
                return false;
        }
        // A tilted 2's full terminal can end above the last antialiased rows.
        // Its solid foot extends beyond the preceding diagonal, not around a lower bowl.
        boolean strictLower =
                lowerLobe - waist >= indentation
                        || lowerLobe >= w * .5f
                                && lowerOpen >= required
                                && lowerOpenLeft - waistLeft >= indentation
                                && capIndented;
        // Reject a complete four before accepting either three recognition path.
        if (upper && lower && strictLower)
            return !completeFourCrossbar(gray, width, area, left, top, w, h);
        boolean rasterUpper =
                upperOpen >= required || upperOpen >= 1 && upperRasterPocket >= required;
        boolean rasterLower =
                lowerOpen >= required || lowerOpen >= 1 && lowerRasterPocket >= required;
        boolean curledLower =
                lowerLobe - waist >= indentation
                        || lowerLobe >= w * .5f
                                && rasterLower
                                && lowerOpenLeft - waistLeft >= indentation
                                && capIndented;
        if (!(rasterUpper && rasterLower && curledLower)) return false;
        // A four's complete spine and crossbar contradict the added two-bowl proposal.
        // Do not reinterpret a four's narrow diagonal paper pocket as a curled terminal.
        return !completeFourCrossbar(gray, width, area, left, top, w, h);
    }

    /** Return 2 for a pocket meeting both cutoffs, 1 for the pixel-center cutoff alone. */
    private static int lobePocket(byte[] gray, int row, int first, int last,
            int minimumWidth, float minimumEnd) {
        int run = 0, result = 0;
        for (int x = first; x <= last; x++) {
            if ((gray[row + x] & 255) > NUMERAL_INK_LIMIT) {
                run++;
            } else {
                if (run >= minimumWidth) {
                    if (x >= minimumEnd) return 2;
                    if (x + .5f >= minimumEnd) result = 1;
                }
                run = 0;
            }
        }
        return result;
    }

    /** A four needs a separately inked crossbar, not a terminal and bowl separated by paper. */
    static boolean completeFourCrossbar(
            byte[] gray, int width, int area, int left, int top, int w, int h) {
        if (!looksLikeFingerFour(gray, width, area, left, left + w - 1, top, top + h - 1))
            return false;
        // A waist joining two bowls is not a four's bar above a single lower stem.
        int lastLowerBowl = -1;
        for (int y = 0; y < h; y++) {
            if ((y + 1) / (float) h <= .60f || y / (float) h > .82f) continue;
            boolean leftInk = false;
            int paper = 0;
            for (int x = 0; x < w; x++) {
                if (TripletRhythmDetector.dark(gray, width, left + x, top + y)) {
                    if (leftInk && paper >= Math.max(2, Math.round(w * .22f))) lastLowerBowl = y;
                    leftInk = true;
                    paper = 0;
                } else if (leftInk) paper++;
            }
        }
        for (int y = Math.max(0, Math.round(h * .36f));
                y <= Math.min(h - 1, Math.round(h * .74f));
                y++) {
            if (y < lastLowerBowl) continue;
            int run = 0;
            for (int x = 0; x < w; x++) {
                run = TripletRhythmDetector.dark(gray, width, left + x, top + y) ? run + 1 : 0;
                if (run >= w * .50f) return true;
            }
        }
        return false;
    }

    private static boolean hasLobePocket(byte[] gray, int width, int left, int y, int w) {
        return lobePocket(gray, y * width + left, Math.round(w * .25f), w - 1,
                Math.max(2, Math.round(w * .22f)), w * .55f) == 2;
    }
}
