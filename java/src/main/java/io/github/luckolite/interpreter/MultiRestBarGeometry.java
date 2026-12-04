// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;

/** Raster geometry of capped multi-measure rest bars. */
final class MultiRestBarGeometry {
    private MultiRestBarGeometry() {}

    /** A short H-rest can be much narrower than the surrounding empty engraved measure. */
    static MeasureRegion cappedRestWindow(
            byte[] gray, int width, int height, MeasureRegion region) {
        int left = clamp(Math.round(region.left() * width), 0, width - 1);
        int right = clamp(Math.round(region.right() * width), left, width - 1);
        int top = clamp(Math.round(region.top() * height), 0, height - 1);
        int bottom = clamp(Math.round(region.bottom() * height), top, height - 1);
        int regionHeight = bottom - top + 1;
        for (int y = top + Math.round(regionHeight * .18f);
                y <= bottom - Math.round(regionHeight * .12f);
                y++) {
            for (int x = left; x <= right; x++) {
                if ((gray[y * width + x] & 255) > 150) continue;
                int start = x;
                while (x < right && (gray[y * width + x + 1] & 255) <= 150) x++;
                int end = x, span = end - start + 1;
                if (span < 12 || span > regionHeight * 2.4f) continue;
                int bandTop = y, bandBottom = y;
                while (bandTop > top && filledBarRow(gray, width, start, end, bandTop - 1))
                    bandTop--;
                while (bandBottom < bottom && filledBarRow(gray, width, start, end, bandBottom + 1))
                    bandBottom++;
                if (!PrintedRestBarHeads.proved(
                        gray, width, height, start, bandTop, end, bandBottom)) continue;
                int padding = Math.max(2, Math.round(regionHeight * .08f));
                return new MeasureRegion(
                        Math.max(left, start - padding) / (float) width,
                        Math.min(right, end + padding) / (float) width,
                        region.top(),
                        region.bottom());
            }
        }
        return null;
    }

    private static boolean filledBarRow(byte[] gray, int width, int left, int right, int y) {
        int row = y * width;
        float required = (right - left + 1) * .80f;
        int ink = 0;
        for (int at = row + left, end = row + right; at <= end; at++) {
            if ((gray[at] & 255) <= 150 && ++ink >= required) return true;
            if (ink + end - at < required) return false;
        }
        return ink >= required;
    }

    static int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    record InkBand(int top, int bottom) {
        int thickness() { return bottom - top + 1; }
        int center() { return (top + bottom) / 2; }
    }

    /** The bar follows the middle rule and has a thin, bilateral cap at each end. */
    static int wideCappedRestHeads(
            byte[] labels, byte[] gray, int width, int height, MeasureRegion parent,
            MeasureNumberReconciler.NumberToken count, List<RawStaffLineDetector.StaffLines> staffs) {
        float gap = (parent.bottom() - parent.top()) * height / 8.2f;
        int left = Math.round(parent.left() * width);
        int right = Math.min(width - 1, Math.round(parent.right() * width));
        if (gap < 7 || gap > 36 || right - left < 12 * gap) return -1;
        int x = Math.round((count.left() + count.right()) * .5f * width);
        float hint = parent.bottom() * height - 2.1f * gap;
        var rails = PrintedDirectionStaff.printedRules(gray, width, height, x, hint, gap);
        float bottom;
        if (rails != null) {
            bottom = rails[0];
            gap = rails[1];
        } else {
            RawStaffLineDetector.StaffLines match = null;
            for (var staff : staffs) {
                if (staff.top() < parent.top() * height || staff.bottom() > parent.bottom() * height
                        || Math.abs(staff.bottom() - hint) > .65f * gap
                        || Math.abs(staff.gap() - gap) > .2f * gap) continue;
                if (match != null) return -1;
                match = staff;
            }
            if (match != null) {
                bottom = match.bottom();
                gap = match.gap();
            } else {
                // The thick central rule can prevent a normal five-rule fit.
                rails = outerRestRails(gray, width, height, x, hint, gap);
                if (rails == null) return -1;
                bottom = rails[0];
                gap = rails[1];
            }
        }
        int top = Math.round(bottom - 4 * gap);
        if (count.bottom() * height > top + gap * .12f || top - count.bottom() * height > gap
                || !MultiRestCountPlacement.countAboveRule(count, labels, gray, width, height, top)) return -1;
        int middle = Math.round(bottom - 2 * gap);
        var ink = inkBand(gray, width, height, x, middle);
        if (ink == null || ink.thickness() < gap * .35f || ink.thickness() > gap * 1.05f)
            return -1;
        // Geometry may place the first playable column just inside the left cap.
        // The returned caps must stay within one staff gap of the measure.
        int margin = Math.round(gap);
        int a = walkRestBar(gray, width, height, x, ink.center(), Math.max(0, left - margin), -1, gap);
        int b = walkRestBar(gray, width, height, x, ink.center(),
                Math.min(width - 1, right + margin), 1, gap);
        if (a < 0 || b < 0 || b - a < 9 * gap || Math.abs((a + b) * .5f - x) > gap)
            return -1;
        // Count the semantic NOTEHEAD pixels actually covered by the rest ink.
        int heads = 0;
        for (int px = Math.max(a, left); px <= Math.min(b, right); px++) {
            var column = inkBand(gray, width, height, px, middle);
            if (column == null) continue;
            for (int py = column.top(); py <= column.bottom(); py++)
                if (labels[py * width + px] == OmrMeasurePostProcessor.NOTEHEAD) heads++;
        }
        return heads;
    }

    private static float[] outerRestRails(
            byte[] gray, int width, int height, int x, float bottomHint, float gap) {
        int radius = Math.round(gap * 2);
        int tolerance = Math.max(2, Math.round(gap * .23f));
        if (x - radius < 0 || x + radius >= width) return null;
        int[] rows = new int[4];
        int slot = 0;
        for (int line : new int[] {0, 1, 3, 4}) {
            int center = Math.round(bottomHint - line * gap);
            if (center - tolerance < 0 || center + tolerance >= height) return null;
            int first = -1, last = -1;
            for (int y = center - tolerance; y <= center + tolerance; y++) {
                int hits = 0;
                for (int px = x - radius; px <= x + radius; px++)
                    if ((gray[y * width + px] & 255) <= 150) hits++;
                if (hits < (2 * radius + 1) * .85f) continue;
                if (first < 0) first = y;
                if (last >= 0 && y != last + 1) return null;
                last = y;
            }
            if (first < 0 || last - first + 1 > gap * .27f) return null;
            rows[slot++] = (first + last) / 2;
        }
        float spacing = (rows[0] - rows[3]) / 4f;
        if (Math.abs(spacing - gap) > gap * .12f
                || Math.abs(rows[0] - rows[1] - spacing) > 1.5f
                || Math.abs(rows[2] - rows[3] - spacing) > 1.5f) return null;
        return new float[] {rows[0], spacing};
    }

    static int walkRestBar(
            byte[] gray, int width, int height, int start, int middle, int limit, int step, float gap) {
        int capColumns = 0, fringeColumns = 0;
        for (int x = start + step; step * (limit - x) >= 0; x += step) {
            var ink = inkBand(gray, width, height, x, middle);
            if (ink == null || ink.thickness() < gap * .35f)
                return capColumns > 0 ? x - step : -1;
            if (ink.thickness() >= gap * 1.5f) {
                if (ink.thickness() > gap * 2.7f || ink.top() > middle - gap * .6f
                        || ink.bottom() < middle + gap * .6f
                        || ++capColumns > Math.max(2, Math.round(gap * .42f))) return -1;
                continue;
            }
            if (capColumns > 0) {
                if (ink.thickness() > gap * .88f && Math.abs(ink.center() - middle) > gap * .22f
                        && ++fringeColumns <= 2) continue;
                return -1;
            }
            if (ink.thickness() > gap * 1.22f
                    || Math.abs(ink.center() - middle) > 2) return -1;
            middle = ink.center();
        }
        return -1;
    }

    static InkBand inkBand(byte[] gray, int width, int height, int x, int y) {
        if (y < 0 || y >= height || (gray[y * width + x] & 255) > 150) return null;
        int top = y, bottom = y;
        while (top > 0 && (gray[(top - 1) * width + x] & 255) <= 150) top--;
        while (bottom < height - 1 && (gray[(bottom + 1) * width + x] & 255) <= 150) bottom++;
        return new InkBand(top, bottom);
    }

    /** Engraved three-bar silence can use a breve rest and a hanging whole rest. */
    static boolean compoundOpening(
            byte[] gray, int width, int height, MeasureRegion region,
            MeasureNumberReconciler.NumberToken count) {
        float gap = (region.bottom() - region.top()) * height / 8.2f;
        int left = Math.round(region.left() * width), right = Math.round(region.right() * width);
        int center = Math.round((count.left() + count.right()) * .5f * width);
        if (gap < 8 || gap > 30 || center < left + gap * 2 || center > right - gap * .6f
                || right - left > gap * 9 || (count.right() - count.left()) * width > gap * 3.3f
                || (count.bottom() - count.top()) * height < gap * 1.3f) return false;
        float bottom = region.bottom() * height - 2.1f * gap;
        var rules = PrintedDirectionStaff.printedRules(gray, width, height, center - gap, bottom, gap);
        if (rules == null || Math.abs(rules[1] - gap) > gap * .12f) return false;
        gap = rules[1];
        int firstLine = Math.round(rules[0] - gap * 4);
        int countBottom = Math.round(count.bottom() * height);
        if (countBottom > firstLine + gap * .12f || countBottom < firstLine - gap) return false;

        int from = Math.max(left, Math.round(center - gap * 1.8f));
        int to = Math.min(right, Math.round(center + gap * 1.65f));
        int firstPlate = -1, lastPlate = -1, firstHanging = -1, lastHanging = -1;
        int upper = Math.round(firstLine + gap * 1.16f), lip = Math.round(firstLine + gap * 1.36f);
        int lower = Math.round(firstLine + gap * 1.82f);
        if (from < 0 || to >= width || upper < 0 || lower >= height) return false;
        for (int x = from; x <= to; x++) {
            if (!solidRestColumn(gray, width, x, upper, lip)) continue;
            if (x < center && !solidRestColumn(gray, width, x, lip, lower)) continue;
            if (solidRestColumn(gray, width, x, lip, lower)) {
                if (firstPlate < 0) firstPlate = x;
                if (lastPlate >= 0 && x > lastPlate + 1) return false;
                lastPlate = x;
            } else if (solidRestColumn(gray, width, x, lower - 2, lower)) {
                return false;
            } else {
                if (firstHanging < 0) firstHanging = x;
                if (lastHanging >= 0 && x > lastHanging + 1) return false;
                lastHanging = x;
            }
        }
        if (firstPlate < 0 || firstHanging < 0 || firstHanging - lastPlate < gap * .4f
                || firstHanging - lastPlate > gap * 1.5f
                || Math.abs(center - (firstPlate + lastHanging) * .5f) > gap * .65f
                || !restPlateWidth(firstPlate, lastPlate, gap)
                || !restPlateWidth(firstHanging, lastHanging, gap)) return false;
        int meterLeft = Math.max(left, Math.round(firstPlate - gap * 2.85f));
        int meterRight = Math.round(firstPlate - gap * .5f);
        if (CommonTimeMeter.read(gray, width, height, meterLeft, meterRight, firstLine, gap, 0) != 4)
            return false;

        // Between the meter and the measure edge only the two plates may interrupt the rails.
        for (int space = 0; space < 4; space++) {
            for (int y = Math.round(firstLine + (space + .23f) * gap);
                    y <= Math.round(firstLine + (space + .77f) * gap); y++) {
                for (int x = meterRight + 1; x <= right; x++) {
                    if ((gray[y * width + x] & 255) >= 130) continue;
                    boolean full = space == 1 && x >= firstPlate - 2 && x <= lastPlate + 2;
                    boolean hanging = space == 1 && x >= firstHanging - 2 && x <= lastHanging + 2
                            && y <= firstLine + gap * 1.56f;
                    if (!full && !hanging) return false;
                }
            }
        }
        return true;
    }

    static boolean solidRestColumn(byte[] gray, int width, int x, int y0, int y1) {
        int ink = 0;
        for (int y = y0; y <= y1; y++) if ((gray[y * width + x] & 255) < 150) ink++;
        return ink >= (y1 - y0 + 1) * .86f;
    }

    static boolean restPlateWidth(int first, int last, float gap) {
        return last - first + 1 >= gap * .42f && last - first + 1 <= gap * 1.1f;
    }

    /** Old-style two- and four-bar rests fill one or two staff spaces with a solid rectangle. */
    static boolean printedBlockRest(
            byte[] labels, byte[] gray, int width, int height, MeasureRegion parent,
            MeasureRegion noteRegion, int noteheadPixels, int noteFreeLimit,
            MeasureNumberReconciler.NumberToken count, List<RawStaffLineDetector.StaffLines> staffs) {
        for (var staff : staffs) {
            int[] rows = staff.rows();
            float gap = staff.gap();
            if (staff.top() < parent.top() * height || staff.bottom() > parent.bottom() * height
                    || count.bottom() * height > staff.top() + gap * .12f
                    || staff.top() - count.bottom() * height > gap
                    || !MultiRestCountPlacement.countAboveRule(count, labels, gray, width, height, staff.top())) continue;
            int top = rows[1] + Math.max(2, Math.round(gap * .15f));
            int lastRule = count.value() == 4 ? 3 : 2;
            int bottom = rows[lastRule] - Math.max(2, Math.round(gap * .12f));
            if (bottom - top < 4) continue;
            int center = Math.round((count.left() + count.right()) * .5f * width);
            int left = Math.max(Math.round(parent.left() * width), center - Math.round(gap));
            int right = Math.min(Math.round(parent.right() * width), center + Math.round(gap));
            int coreLeft = right, coreRight = left;
            int minInk = Math.max(2, Math.round(gap * .35f));
            int maxInk = Math.round(gap * .85f);
            boolean rectangle = true;
            for (int y = top; y <= bottom; y++) {
                if (lastRule == 3 && Math.abs(y - rows[2]) <= Math.max(1, Math.round(gap * .12f))) continue;
                int first = right, last = left, ink = 0;
                for (int x = left; x <= right; x++) {
                    if ((gray[y * width + x] & 255) > 150) continue;
                    first = Math.min(first, x);
                    last = x;
                    ink++;
                }
                if (ink < minInk || ink > maxInk || last - first + 1 != ink
                        || first == left || last == right) {
                    rectangle = false;
                    break;
                }
                coreLeft = Math.min(coreLeft, first);
                coreRight = Math.max(coreRight, last);
            }
            if (!rectangle || coreRight - coreLeft + 1 > maxInk
                    || Math.abs((coreLeft + coreRight) * .5f - center) > gap * .25f) continue;
            var glyph = new MeasureRegion(
                    (coreLeft - 1f) / width, (coreRight + 1f) / width,
                    rows[1] / (float) height, rows[lastRule] / (float) height);
            int glyphHeads = MultiRestCountPlacement.countLabel(labels, width, height, glyph, OmrMeasurePostProcessor.NOTEHEAD)
                    + MultiRestCountPlacement.countGlyphHeads(count, labels, width, height, noteRegion);
            if (noteheadPixels - glyphHeads <= noteFreeLimit) return true;
        }
        return false;
    }

    /** Staff numbering copies can be false noteheads. Each linked staff must prove the same rest. */
    static MeasureRegion sharedStaffRest(
            byte[] labels, byte[] gray, int width, int height, MeasureRegion parent, MeasureRegion noteRegion,
            int noteheadPixels, int noteFreeLimit, List<MeasureNumberReconciler.NumberToken> counts,
            List<RawStaffLineDetector.StaffLines> staffs) {
        int read = 0, removed = 0, staffCount = 0;
        int firstRow = height;
        MeasureRegion firstRest = null;
        for (var staff : staffs) {
            int[] rows = staff.rows();
            float gap = staff.gap();
            if (rows[0] < parent.top() * height || rows[4] > parent.bottom() * height) continue;
            staffCount++;
            var local = new MeasureRegion(parent.left(), parent.right(),
                    Math.max(parent.top(), (rows[0] - gap) / height),
                    Math.min(parent.bottom(), (rows[4] + gap) / height));
            if (!MultiMeasureRestDetector.hasThickHorizontalBar(gray, width, height, local)) return null;
            MeasureNumberReconciler.NumberToken tokenForStaff = null;
            for (var token : counts) {
                float above = rows[0] - (token.top() + token.bottom()) * .5f * height;
                if (above <= 0 || above > 4.5f * gap
                        || !MultiRestCountPlacement.aboveStaff(token, labels, gray, width, height, local)) continue;
                if (tokenForStaff != null && (tokenForStaff.value() != token.value()
                        || !MultiRestCountPlacement.sameCountGlyph(tokenForStaff, token))) return null;
                tokenForStaff = token;
            }
            if (tokenForStaff == null || (read != 0 && tokenForStaff.value() != read)) return null;
            read = tokenForStaff.value();
            removed += MultiRestCountPlacement.countGlyphHeads(tokenForStaff, labels, width, height, noteRegion);
            if (rows[0] < firstRow) {
                firstRow = rows[0];
                firstRest = local;
            }
        }
        return staffCount >= 2 && noteheadPixels - removed <= noteFreeLimit ? firstRest : null;
    }
}
