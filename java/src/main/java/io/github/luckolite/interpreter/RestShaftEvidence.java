// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;

/** Checks vertical raster evidence for straight shafts across a printed rest crop. */
final class RestShaftEvidence {
    private RestShaftEvidence() {}

    /** A fixed shaft spanning every printed staff space cannot be a wide rest's diagonal tail. */
    static boolean staffSpanningShaft(
            byte[] gray,
            int width,
            int height,
            int left,
            int right,
            float staffTop,
            float staffBottom) {
        return staffSpanningShaft(gray, width, height, left, right, staffTop, staffBottom, null);
    }

    static boolean staffSpanningShaft(
            byte[] gray,
            int width,
            int height,
            int left,
            int right,
            float staffTop,
            float staffBottom,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        if (gray == null
                || gray.length != (long) width * height
                || !Float.isFinite(staffTop)
                || !Float.isFinite(staffBottom)
                || left < 0
                || right >= width
                || right < left
                || staffTop < 0
                || staffBottom >= height
                || staffBottom - staffTop < 16) return false;
        int top = Math.round(staffTop), bottom = Math.round(staffBottom);
        if (top < 0 || bottom >= height) return false;
        if (ShortRestContourSourcePolicy.USE_EARLY_EXITS) {
            float minDark = (bottom - top + 1) * .94f;
            int maxBlank = Math.max(1, Math.round((staffBottom - staffTop) * .03f));
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int x = left; x <= right; x++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                int dark = 0, blank = 0;
                boolean gapTooLong = false;
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                for (int y = top, at = top * width + x; y <= bottom; y++, at += width) {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    if ((gray[at] & 255) < 170) {
                        dark++;
                        blank = 0;
                    } else if (++blank > maxBlank) {
                        gapTooLong = true;
                        if (quarterBudget == null) break;
                    }
                }
                if (!gapTooLong && dark >= minDark) return true;
            }
            return false;
        } else {
            {if(quarterBudget!=null)FaintQuarterRestInk.charge(quarterBudget,1,0);
    for (int x = left; x <= right; x++) {if(quarterBudget!=null)FaintQuarterRestInk.charge(quarterBudget,1,0);

                int dark = 0, blank = 0, longest = 0;
                {if(quarterBudget!=null)FaintQuarterRestInk.charge(quarterBudget,1,0);
    for (int y = top; y <= bottom; y++)
                    {if(quarterBudget!=null)FaintQuarterRestInk.charge(quarterBudget,1,0);
    if ((gray[y * width + x] & 255) < 170) {
                        dark++;
                        blank = 0;
                    } else longest = Math.max(longest, ++blank);}
    }

                if (dark >= (bottom - top + 1) * .94f
                        && longest <= Math.max(1, Math.round((staffBottom - staffTop) * .03f)))
                    return true;
            }}

            return false;
        }
    }

    static boolean straightShafts(
            byte[] gray,
            int width,
            int left,
            int right,
            int minY,
            int maxY,
            boolean[] line,
            int top,
            float gap,
            boolean pair) {
        return straightShafts(gray, width, left, right, minY, maxY, line, top, gap, pair, null);
    }

    static boolean straightShafts(
            byte[] gray,
            int width,
            int left,
            int right,
            int minY,
            int maxY,
            boolean[] line,
            int top,
            float gap,
            boolean pair,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        return straightShafts(
                gray, width, left, right, minY, maxY, line, top, gap, pair, false, quarterBudget);
    }

    /**
     * Faded shaft evidence is allowed only beside an independently recognized sharp. Applying it to
     * unowned rest shapes can erase real paired-bulb rests.
     */
    static boolean straightShafts(
            byte[] gray,
            int width,
            int left,
            int right,
            int minY,
            int maxY,
            boolean[] line,
            int top,
            float gap,
            boolean pair,
            boolean faded) {
        return straightShafts(
                gray, width, left, right, minY, maxY, line, top, gap, pair, faded, null);
    }

    static boolean straightShafts(
            byte[] gray,
            int width,
            int left,
            int right,
            int minY,
            int maxY,
            boolean[] line,
            int top,
            float gap,
            boolean pair,
            boolean faded,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget == null && gray != null && left >= 0 && right < width && minY >= 0
                && width > 0 && maxY < gray.length / width && gap >= 2 && gap <= 128)
            return scanStraightShafts(gray, width, left, right, minY, maxY, line, top, gap, pair, faded);
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        int span = Math.round(gap * 1.65f);
        List<Integer> shafts =
                (quarterBudget == null || quarterBudget.allocate(1, 256)
                        ? new ArrayList<>()
                        : null);
        int flank = Math.max(2, Math.round(gap * .25f));
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int x = left; x <= right; x++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    for (int start = minY; start + span <= maxY + 1; start++) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                        int ink = 0, total = 0;
                        {
                            if (quarterBudget != null)
                                FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                            for (int y = start; y < start + span; y++) {
                                if (quarterBudget != null)
                                    FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                                if (y < top || y - top >= line.length || !line[y - top]) {
                                    total++;
                                    int shade = gray[y * width + x] & 255;
                                    boolean contrasted =
                                            faded
                                                    && pair
                                                    && shade < 185
                                                    && x >= flank
                                                    && x + flank < width
                                                    && ((gray[y * width + x - flank] & 255)
                                                                                    + (gray[
                                                                                                    y
                                                                                                                    * width
                                                                                                            + x
                                                                                                            + flank]
                                                                                            & 255))
                                                                            * .5f
                                                                    - shade
                                                            >= 30;
                                    if (shade < 125 || contrasted) ink++;
                                }
                            }
                        }

                        // Broad staff-rule masks can hide over half of a short shaft. Require
                        // a full-space span, but count only the independently visible rows.
                        if (total >= gap * .65f && ink >= total * .9f) {
                            FaintQuarterRestInk.add(
                                    quarterBudget,
                                    shafts,
                                    FaintQuarterRestInk.boxInt(quarterBudget, x));
                            break;
                        }
                    }
                }
            }
        }

        if (!pair) return !shafts.isEmpty();
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 64);
            for (int a : shafts) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 64);
                    for (int b : shafts) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        if (b - a >= gap * .35f && b - a <= gap * .9f) return true;
                    }
                }
            }
        }

        return false;
    }

    /** Count the next window by dropping its first row and adding its new last row. */
    private static boolean scanStraightShafts(
            byte[] gray,
            int width,
            int left,
            int right,
            int minY,
            int maxY,
            boolean[] line,
            int top,
            float gap,
            boolean pair,
            boolean faded) {
        int span = Math.round(gap * 1.65f);
        if (span > maxY - minY + 1) return false;
        int flank = Math.max(2, Math.round(gap * .25f));
        int[] rows = new int[span];
        int firstShaft = 0, nextShaft = 0;
        int[] shafts = pair ? new int[right < left ? 0 : Math.min(right - left + 1,
                (int) Math.ceil(gap * .9f) + 1)] : null;
        // Every qualifying window needs this much ink, even before masked rows
        // and faded-ink contrast are checked.
        int minInk = (int) Math.ceil(Math.ceil(gap * .65f) * .9f);
        for (int x = left; x <= right; x++) {
            boolean contrast = faded && pair && x >= flank && x + flank < width;
            int cutoff = contrast ? 185 : 125;
            int possibleInk = 0;
            for (int y = minY; y <= maxY && possibleInk < minInk; y++)
                if ((gray[y * width + x] & 255) < cutoff) possibleInk++;
            if (possibleInk < minInk) continue;
            int ink = 0, total = 0, oldest = 0;
            for (int y = minY; y <= maxY; y++) {
                int previous = y - minY >= span ? rows[oldest] : 0;
                int current = 0;
                if (y < top || y - top >= line.length || !line[y - top]) {
                    int at = y * width + x, shade = gray[at] & 255;
                    boolean dark = shade < 125 || contrast && shade < 185
                            && ((gray[at - flank] & 255) + (gray[at + flank] & 255)) * .5f
                                    - shade >= 30;
                    current = dark ? 2 : 1;
                }
                rows[oldest] = current;
                if (++oldest == span) oldest = 0;
                total += (current == 0 ? 0 : 1) - (previous == 0 ? 0 : 1);
                ink += (current == 2 ? 1 : 0) - (previous == 2 ? 1 : 0);
                if (y - minY + 1 < span || total < gap * .65f || ink < total * .9f) continue;
                if (!pair) return true;
                while (firstShaft < nextShaft && x - shafts[firstShaft % shafts.length] > gap * .9f)
                    firstShaft++;
                // The oldest remaining shaft has the largest possible separation.
                if (firstShaft < nextShaft && x - shafts[firstShaft % shafts.length] >= gap * .35f)
                    return true;
                shafts[nextShaft++ % shafts.length] = x;
                break;
            }
        }
        return false;
    }
}
