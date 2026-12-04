// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Checks the raw raster for a compact rest tail, staff contrast, and stable accidental spines. */
final class QuarterRestRasterEvidence {
    private QuarterRestRasterEvidence() {}

    /** A rest hook can look like a continuous short stem after raster rounding.
     * This only admits the tiny component to independent complete-glyph proof. */
    static boolean compactTail(int width, int height, int area, float gap) {
        return compactTail(width, height, area, gap, null);
    }

    static boolean compactTail(
            int width, int height, int area, float gap, FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        return Float.isFinite(gap)
                && gap >= 4
                && width > 0
                && height > 0
                && area > 0
                && width <= gap * .88f
                && height <= gap * .65f
                && area <= gap * gap * .45f;
    }

    /** A sharp/natural has two long stable spines; a rest's zigzag or tail does not. */
    static boolean parallelSpines(
            byte[] gray,
            int width,
            int left,
            int right,
            int minY,
            int maxY,
            boolean[] staffLines,
            int lineTop,
            float gap) {
        return parallelSpines(gray, width, left, right, minY, maxY, staffLines, lineTop, gap, null);
    }

    static boolean parallelSpines(
            byte[] gray,
            int width,
            int left,
            int right,
            int minY,
            int maxY,
            boolean[] staffLines,
            int lineTop,
            float gap,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        if (gray == null
                || width < 1
                || gray.length % width != 0
                || gap < 4
                || maxY - minY < gap * 1.65f) return false;
        int span = Math.round(gap * 1.65f), height = gray.length / width;
        java.util.List<Integer> columns =
                (quarterBudget == null || quarterBudget.allocate(1, 256)
                        ? new java.util.ArrayList<>()
                        : null);
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int x = Math.max(0, left); x <= Math.min(width - 1, right); x++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                boolean spine = hasSpine(gray, width, height, x, left, right, minY, maxY,
                        staffLines, lineTop, gap, span, quarterBudget);

                if (spine)
                    FaintQuarterRestInk.add(
                            quarterBudget, columns, FaintQuarterRestInk.boxInt(quarterBudget, x));
            }
        }

        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 64);
            for (int a : columns) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 64);
                    for (int b : columns) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        if (b - a >= gap * .35f && b - a <= gap * .9f) return true;
                    }
                }
            }
        }

        return false;
    }

    private static boolean hasSpine(
            byte[] gray, int width, int height, int x, int left, int right, int minY, int maxY,
            boolean[] staffLines, int lineTop, float gap, int span,
            FaintQuarterRestInk.Budget quarterBudget) {
        int start = Math.max(0, minY), end = Math.min(height, maxY + 1);
        if (span > 0 && staffLines != null && end >= start && span <= end - start
                && (quarterBudget == null || quarterBudget.canPrepayLocal(
                        1L + (end - start - span + 1L) * (2L + 5L * span)))) {
            long verdict = rollingSpine(gray, width, Math.max(left, x - 1),
                    Math.min(right, x + 1), start, end, staffLines, lineTop, gap, span);
            if (quarterBudget == null || quarterBudget.tryPrepayLocal(Math.abs(verdict)))
                return verdict > 0;
        }
        // Retain fine-grained charging for linked budgets and partial refusals.
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int first = Math.max(0, minY);
                    first + span <= Math.min(height, maxY + 1);
                    first++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                int ink = 0, total = 0;
                {
                    if (quarterBudget != null)
                        FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    for (int y = first; y < first + span; y++) {
                        if (quarterBudget != null)
                            FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                        if (y - lineTop >= 0
                                && y - lineTop < staffLines.length
                                && staffLines[y - lineTop]) continue;
                        total++;
                        boolean dark = false;
                        {
                            if (quarterBudget != null)
                                FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                            for (int xx = Math.max(left, x - 1);
                                    xx <= Math.min(right, x + 1);
                                    xx++) {
                                if (quarterBudget != null)
                                    FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                                if (xx >= 0
                                        && xx < width
                                        && (gray[y * width + xx] & 255) < 125) {
                                    dark = true;
                                    break;
                                }
                            }
                        }

                        if (dark) ink++;
                    }
                }

                if (total >= gap && ink >= total * .88f) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Return the signed work charge of the first passing window or the full search. */
    private static long rollingSpine(
            byte[] gray, int width, int left, int right, int first, int end,
            boolean[] staffLines, int lineTop, float gap, int span) {
        int total = 0, ink = 0, windowWork = 0;
        for (int y = first; y < first + span; y++) {
            int row = spineRow(gray, width, left, right, y, staffLines, lineTop);
            total += (row >>> 3) & 1;
            ink += row >>> 4;
            windowWork += row & 7;
        }
        long work = 1;
        for (int next = first + span; ; next++) {
            work += 2L + windowWork;
            if (total >= gap && ink >= total * .88f) return work;
            if (next == end) return -work;
            int incoming = spineRow(gray, width, left, right, next, staffLines, lineTop);
            int outgoing = spineRow(gray, width, left, right, next - span, staffLines, lineTop);
            total += ((incoming >>> 3) & 1) - ((outgoing >>> 3) & 1);
            ink += (incoming >>> 4) - (outgoing >>> 4);
            windowWork += (incoming & 7) - (outgoing & 7);
        }
    }

    /** Pack the row charge (at most five), eligible-row flag, and ink flag. */
    private static int spineRow(
            byte[] gray, int width, int left, int right, int y, boolean[] staffLines, int lineTop) {
        int staffRow = y - lineTop;
        if (staffRow >= 0 && staffRow < staffLines.length && staffLines[staffRow]) return 1;
        int work = 2, row = y * width;
        for (int x = left; x <= right; x++) {
            work++;
            if (x >= 0 && x < width && (gray[row + x] & 255) < 125) return 24 + work;
        }
        return 8 + work;
    }


    static boolean hasContrastedInk(
            byte[] gray,
            int width,
            int left,
            int right,
            int minY,
            int maxY,
            boolean[] staffLines,
            int lineTop,
            float gap) {
        return hasContrastedInk(
                gray, width, left, right, minY, maxY, staffLines, lineTop, gap, null);
    }

    static boolean hasContrastedInk(
            byte[] gray,
            int width,
            int left,
            int right,
            int minY,
            int maxY,
            boolean[] staffLines,
            int lineTop,
            float gap,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        if (gray == null || width < 1 || gray.length % width != 0 || staffLines == null)
            return false;
        int height = gray.length / width, surround = Math.max(3, Math.round(gap));
        int firstRow = Math.max(0, minY), lastRow = Math.min(height - 1, maxY);
        int paperLeft = Math.max(0, left - surround), paperRight = Math.min(width - 1, right + surround);
        int paperWidth = paperLeft <= paperRight ? paperRight - paperLeft + 1 : 0;
        int threshold = quarterBudget == null
                        && paperAtLeast215(gray, width, paperLeft, paperWidth, firstRow, lastRow, staffLines, lineTop)
                ? 170 : contrastThreshold(
                        gray, width, paperLeft, paperWidth, firstRow, lastRow, staffLines, lineTop, quarterBudget);
        if (threshold < 0) return false;
        int supported = 0, rows = 0;
        int inkLeft = Math.max(0, left), inkRight = Math.min(width - 1, right);
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int y = firstRow, row = firstRow * width; y <= lastRow; y++, row += width) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                if (y - lineTop < 0 || y - lineTop >= staffLines.length || staffLines[y - lineTop])
                    continue;
                rows++;
                boolean dark = false;
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    for (int x = inkLeft, at = row + inkLeft; x <= inkRight; x++, at++) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        if ((gray[at] & 255) <= threshold) {
                            dark = true;
                            break;
                        }
                    }
                }

                if (dark) supported++;
            }
        }

        return rows >= Math.max(1, Math.round(gap)) && supported >= rows * .75f;
    }

    private static boolean paperAtLeast215(
            byte[] gray,
            int width,
            int paperLeft,
            int paperWidth,
            int firstRow,
            int lastRow,
            boolean[] staffLines,
            int lineTop) {
        long samples = Math.max(0L, (long) lastRow - firstRow + 1) * paperWidth;
        if (samples < 1 || samples > (Integer.MAX_VALUE - 3) / 3) return false;
        // Paper at least 215 already clamps the ink threshold to 170.
        // The bound includes excluded rows, so the proof remains valid for the sampled rows.
        int brightNeeded = (int) (samples / 4) + 1;
        int checks = Math.max(brightNeeded, (int) (samples / 2));
        for (int y = firstRow, row = firstRow * width; y <= lastRow && checks > 0; y++, row += width) {
            int line = y - lineTop;
            if (line < 0 || line >= staffLines.length || staffLines[line]) continue;
            int start = row + paperLeft;
            int count = Math.min(checks, paperWidth);
            for (int at = start, end = start + count; at < end; at++) {
                if ((gray[at] & 255) >= 215 && --brightNeeded == 0) return true;
            }
            checks -= count;
        }
        return false;
    }

    private static int contrastThreshold(
            byte[] gray,
            int width,
            int paperLeft,
            int paperWidth,
            int firstRow,
            int lastRow,
            boolean[] staffLines,
            int lineTop,
            FaintQuarterRestInk.Budget quarterBudget) {
        int[] tones =
                (quarterBudget == null
                                || quarterBudget.allocate(
                                        (Math.max(0L, (long) (256))) + 1,
                                        32L * 1 + 8L * (Math.max(0L, (long) (256))))
                        ? new int[256]
                        : null);
        // This upper bound includes masked rows. Once more than a quarter of even
        // that many samples are white, the 75th percentile is fixed at 255.
        long maxSamples = Math.max(0L, (long) lastRow - firstRow + 1) * paperWidth;
        int whiteQuota = maxSamples <= (Integer.MAX_VALUE - 3) / 3
                ? (int) (maxSamples / 4 + 1) : Integer.MAX_VALUE;
        int count = 0;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int y = firstRow, row = firstRow * width; y <= lastRow; y++, row += width) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                if (y - lineTop < 0 || y - lineTop >= staffLines.length || staffLines[y - lineTop])
                    continue;
                {
                    int first = row + paperLeft, end = first + paperWidth;
                    // Every pixel in this span is visited. Keep individual charges for
                    // parent budgets and for a local refusal at the original pixel.
                    if (quarterBudget == null || quarterBudget.tryPrepayLocal(1L + paperWidth)) {
                        if (tones[255] < whiteQuota)
                            for (int at = first; at < end; at++) tones[gray[at] & 255]++;
                    } else {
                        FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        for (int at = first; at < end; at++) {
                            FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                            tones[gray[at] & 255]++;
                        }
                    }
                    count += paperWidth;
                }
            }
        }

        if (count == 0) return -1;
        int paper = 0, target = (count * 3 + 3) / 4;
        if (quarterBudget != null && quarterBudget.canPrepayLocal(256)) {
            if (target > 0 && (gray[firstRow * width + paperLeft] & 255) >= 128) {
                int lowerCount = count;
                for (paper = 255; paper > 0; paper--) {
                    lowerCount -= tones[paper];
                    if (lowerCount < target) break;
                }
            } else {
                int seen = tones[0];
                while (seen < target && paper < 255) seen += tones[++paper];
            }
            quarterBudget.tryPrepayLocal(1L + paper);
        } else {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            int seen = tones[0];
            while (seen < target && paper < 255) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                seen += tones[++paper];
            }
        }

        return Math.min(170, Math.max(0, paper - 45));
    }

    static boolean completeRecoveredQuarter(ScoreRestEvent full, ScoreRestEvent cropped) {
        if (full.durationBeats() != 1
                || (cropped.durationBeats() != .25 && cropped.durationBeats() != .5)
                || full.pageHeight() <= cropped.pageHeight() * 1.1f) return false;
        float fullTop = full.pageY() - full.pageHeight() * .5f;
        float fullBottom = full.pageY() + full.pageHeight() * .5f;
        float croppedTop = cropped.pageY() - cropped.pageHeight() * .5f;
        float croppedBottom = cropped.pageY() + cropped.pageHeight() * .5f;
        return fullTop <= croppedTop + .000001f && fullBottom >= croppedBottom - .000001f;
    }

    /** A complete quarter may disown an overlapping crop that stops on the lower staff rule. */
    static boolean quarterOwnsRuleEdgeCrop(ScoreRestEvent quarter, ScoreRestEvent crop,
            int height, float barWidth, float gap, float staffBottom, int top, boolean[] rules) {
        if (quarter.durationBeats() != 1 || crop.durationBeats() != .25
                || Math.abs(quarter.positionInMeasure() - crop.positionInMeasure()) * barWidth > gap * .18f)
            return false;
        float quarterTop = (quarter.pageY() - quarter.pageHeight() * .5f) * height;
        float quarterBottom = (quarter.pageY() + quarter.pageHeight() * .5f) * height;
        float cropTop = (crop.pageY() - crop.pageHeight() * .5f) * height;
        float cropBottom = (crop.pageY() + crop.pageHeight() * .5f) * height;
        float raised = cropTop - quarterTop, dropped = cropBottom - quarterBottom;
        if (quarterBottom - cropTop < gap * 2.1f || raised < gap * .30f || raised > gap * .78f
                || dropped < gap * .35f || dropped > gap * .85f
                || Math.abs(cropBottom - staffBottom) > gap * .19f) return false;
        int near = Math.round(cropBottom - .5f) - top;
        for (int row = Math.max(0, near - 2); row <= Math.min(rules.length - 1, near + 1); row++)
            if (rules[row]) return true;
        return false;
    }

    /** One isolated retained pixel cannot extend an otherwise provable quarter-rest contour. */
    static int quarterTailWithoutSpeck(int[] ink, int top, int minY, int maxY, float gap) {
        return quarterTailWithoutSpeck(ink, top, minY, maxY, gap, null);
    }

    static int quarterTailWithoutSpeck(
            int[] ink,
            int top,
            int minY,
            int maxY,
            float gap,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        if (ink == null
                || !Float.isFinite(gap)
                || gap < 4
                || minY < top
                || maxY - top >= ink.length
                || maxY < minY
                || ink[maxY - top] != 1) return maxY;
        int tail = maxY - 1;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            while (tail >= minY && ink[tail - top] == 0) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                tail--;
            }
        }

        return tail - minY + 1 >= gap * 2.1f && maxY - tail >= Math.ceil(gap * .25f) ? tail : maxY;
    }

    /** A detached narrow remnant immediately below a proved bottom rule is not a rest tail. */
    static int quarterTailWithoutRuleEdge(
            int[] ink, boolean[] line, int top, int minY, int maxY, float gap, float staffBottom) {
        return quarterTailWithoutRuleEdge(ink, line, top, minY, maxY, gap, staffBottom, null);
    }

    static int quarterTailWithoutRuleEdge(
            int[] ink,
            boolean[] line,
            int top,
            int minY,
            int maxY,
            float gap,
            float staffBottom,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        if (ink == null
                || line == null
                || ink.length != line.length
                || !Float.isFinite(gap)
                || !Float.isFinite(staffBottom)
                || gap < 4
                || minY < top
                || maxY <= minY
                || maxY - top >= ink.length
                || maxY - top < 1
                || ink[maxY - top] < 1
                || ink[maxY - top] > Math.floor(gap * .25f)
                || !line[maxY - top - 1]
                || Math.abs(maxY - staffBottom) > gap * .35f) return maxY;
        int tail = maxY - 1;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            while (tail >= minY && ink[tail - top] == 0) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                tail--;
            }
        }

        return maxY - tail >= Math.ceil(gap * .5f)
                        && tail - minY + 1 >= gap * 2.1f
                        && tail < staffBottom - gap * .35f
                ? tail
                : maxY;
    }

    /** A compressed zigzag must be a whole glyph, not a cropped continuation of meter or other ink. */
    static boolean isolatedQuarterContour(
            byte[] gray,
            int width,
            int left,
            int right,
            int minY,
            int maxY,
            boolean[] line,
            int top,
            float gap) {
        return isolatedQuarterContour(gray, width, left, right, minY, maxY, line, top, gap, null);
    }

    static boolean isolatedQuarterContour(
            byte[] gray,
            int width,
            int left,
            int right,
            int minY,
            int maxY,
            boolean[] line,
            int top,
            float gap,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        int height = gray.length / width;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 64);
            for (int direction :
                    (quarterBudget == null
                                    || quarterBudget.allocate(
                                            (Math.max(0L, (long) (2))) + 1,
                                            32L * 1 + 8L * (Math.max(0L, (long) (2))))
                            ? new int[] {-1, 1}
                            : null)) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                int checked = 0, start = direction < 0 ? minY : maxY;
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    for (int dy = 1; dy <= Math.ceil(gap * .75f) && checked < 2; dy++) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                        int y = start + direction * dy;
                        if (y < 0 || y >= height) return false;
                        if (y - top >= 0 && y - top < line.length && line[y - top]) continue;
                        int ink = 0;
                        {
                            if (quarterBudget != null)
                                FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                            for (int x = left; x <= right; x++) {
                                if (quarterBudget != null)
                                    FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                                if (ShortRestContourSourcePolicy.USE_EARLY_EXITS) {
                                    if ((gray[y * width + x] & 255) < 170
                                            && ++ink > 1 && quarterBudget == null) return false;
                                } else if ((gray[y * width + x] & 255) < 170) {
                                    ink++;
                                }
                            }
                        }

                        if (ink > 1) return false;
                        checked++;
                    }
                }

                if (checked < 2) return false;
            }
        }

        return true;
    }

    /** Full zigzag with a short lower hook; allow half a raster pixel at its rounded turns. */
    static boolean shortQuarterHook(
            double start,
            double peak,
            double valley,
            double hookRight,
            double hookLeft,
            double foot,
            float gap) {
        return shortQuarterHook(start, peak, valley, hookRight, hookLeft, foot, gap, null);
    }

    static boolean shortQuarterHook(
            double start,
            double peak,
            double valley,
            double hookRight,
            double hookLeft,
            double foot,
            float gap,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        return Float.isFinite(gap)
                && gap >= 4
                && peak - start + .5 > gap * .14
                && peak - valley + .5 > gap * .18
                && hookRight - valley + .5 > gap * .08
                && hookRight - hookLeft + .5 > gap * .10
                && foot - hookLeft >= -gap * .06
                && foot - hookLeft < gap * .15;
    }

    static double bandCenter(double[] rows, double from, double to) {
        return bandCenter(rows, from, to, null);
    }

    static double bandCenter(
            double[] rows, double from, double to, FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        double sum = 0;
        int n = 0;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int i = (int) (from * (rows.length - 1));
                    i <= Math.min(rows.length - 1, (int) (to * (rows.length - 1)));
                    i++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                sum += rows[i];
                n++;
            }
        }

        return sum / Math.max(1, n);
    }
}
