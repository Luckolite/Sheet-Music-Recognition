// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;

/** Tests the page raster for evidence of a printed measure separator. */
final class PrintedMeasureBoundaryEvidence {
    private PrintedMeasureBoundaryEvidence() {}

    /** A count inferred from other systems cannot insert a barline across clear paper. */
    static boolean paperContradictsSingleSplit(
            List<MeasureRegion> original, List<MeasureRegion> fitted,
            byte[] gray, int width, int height) {
        if (original.size() != 2 || fitted.size() != 3 || gray == null
                || gray.length != (long) width * height) return false;
        var first = original.get(0);
        var second = original.get(1);
        if (!WrittenMeasureRowPreservation.sameRow(first, second) || second.left() <= first.right()) return false;
        boolean splitFirst = second.equals(fitted.get(2));
        if (!splitFirst && !first.equals(fitted.get(0))) return false;
        var originalBar = splitFirst ? first : second;
        var a = fitted.get(splitFirst ? 0 : 1);
        var b = fitted.get(splitFirst ? 1 : 2);
        if (a.left() != originalBar.left() || b.right() != originalBar.right()
                || !WrittenMeasureRowPreservation.sameRow(a, originalBar) || !WrittenMeasureRowPreservation.sameRow(b, originalBar)
                || b.left() <= a.right()) return false;
        int left = Math.max(0, Math.round(first.left() * width));
        int right = Math.min(width, Math.round(second.right() * width));
        int top = Math.max(0, Math.round(Math.min(first.top(), second.top()) * height));
        int bottom = Math.min(height, Math.round(Math.max(first.bottom(), second.bottom()) * height));
        int w = right - left, h = bottom - top;
        if (w < 24 || h < 20) return false;
        var raster = new byte[w * h];
        for (int y = 0; y < h; y++)
            System.arraycopy(gray, (top + y) * width + left, raster, y * w, w);
        var staffs = RawStaffLineDetector.detect(raster, w, h);
        if (staffs.size() != 1) return false;
        var staff = staffs.get(0);
        float floor = top + staff.bottom(), gap = staff.gap();
        float seam = (first.right() + second.left()) * width * .5f;
        float cut = (a.right() + b.left()) * width * .5f;
        if ((b.left() - a.right()) * width > gap
                || (second.left() - first.right()) * width > gap * 2) return false;
        var seamRails = PrintedDirectionStaff.printedRules(gray, width, height, seam, floor, gap);
        if (seamRails == null || !staffSpaceColumn(gray, width, height, seam, seamRails))
            return false;
        int from = Math.round(cut - gap * .5f), to = Math.round(cut + gap * .5f);
        if (from < left || to >= right) return false;
        int[] rules = new int[5];
        int radius = Math.max(2, Math.round(gap * .26f));
        for (int rule = 0; rule < rules.length; rule++) {
            int hint = Math.round(floor - (4 - rule) * gap);
            if (hint - radius < top || hint + radius >= bottom) return false;
            int darkest = -1;
            for (int y = hint - radius; y <= hint + radius; y++) {
                int ink = 0;
                for (int x = from; x <= to; x++)
                    ink += 255 - (gray[y * width + x] & 255);
                if (ink > darkest) {
                    darkest = ink;
                    rules[rule] = y;
                }
            }
            if (darkest < (to - from + 1) * 100
                    || rule > 0 && Math.abs(rules[rule] - rules[rule - 1] - gap) > gap * .26f)
                return false;
        }
        int clear = 0;
        for (int space = 0; space < 4; space++) {
            boolean paper = true;
            int step = rules[space + 1] - rules[space];
            for (int y = rules[space] + Math.round(step * .3f);
                    y <= rules[space] + Math.round(step * .7f); y++)
                for (int x = from; x <= to; x++)
                    if ((gray[y * width + x] & 255) < 225) paper = false;
            if (paper) clear++;
        }
        return clear >= 3;
    }

    private static boolean staffSpaceColumn(
            byte[] gray, int width, int height, float center, float[] rails) {
        float gap = rails[1], top = rails[0] - 4 * gap;
        if (top < 0 || rails[0] >= height) return false;
        for (int x = Math.max(0, Math.round(center - gap * .35f));
                x <= Math.min(width - 1, Math.round(center + gap * .35f)); x++) {
            boolean complete = true;
            for (int space = 0; space < 4; space++) {
                int first = Math.round(top + (space + .3f) * gap);
                int last = Math.round(top + (space + .7f) * gap);
                int ink = 0;
                for (int y = first; y <= last; y++)
                    if ((gray[y * width + x] & 255) < 160) ink++;
                if (ink < (last - first + 1) * .9f) complete = false;
            }
            if (complete) return true;
        }
        return false;
    }

    static boolean printedBarline(
            MeasureRegion region, float cut, byte[] gray, int width, int height) {
        return printedBarline(region, cut, gray, width, height, false);
    }

    static boolean printedBarline(
            MeasureRegion region, float cut, byte[] gray, int width, int height, boolean strict) {
        if (gray == null || gray.length != width * height) return true;
        int top = Math.max(0, Math.round(region.top() * height));
        int bottom = Math.min(height - 1, Math.round(region.bottom() * height));
        int center = Math.round(cut * width), radius = Math.max(3, Math.round(width * .006f));
        for (int x = Math.max(0, center - radius); x <= Math.min(width - 1, center + radius); x++) {
            int ink = 0;
            for (int y = top; y <= bottom; y++) if ((gray[y * width + x] & 255) < 180) ink++;
            if (!strict && ink > (bottom - top + 1) * .55f) return true;
        }
        // Duet/orchestral separators may stop at each staff instead of crossing
        // the intervening whitespace. Require complete columns on two actual
        // five-line staffs; one note stem or a few isolated strokes cannot qualify.
        int left = Math.max(0, Math.round(region.left() * width));
        int right = Math.min(width - 1, Math.round(region.right() * width));
        int cropWidth = right - left + 1, cropHeight = bottom - top + 1;
        if (cropWidth < 24 || cropHeight < 20) return false;
        byte[] crop = new byte[cropWidth * cropHeight];
        for (int y = top; y <= bottom; y++)
            System.arraycopy(gray, y * width + left, crop, (y - top) * cropWidth, cropWidth);
        var staffs = RawStaffLineDetector.detect(crop, cropWidth, cropHeight);
        if (staffs.size() == 1) {
            var staff = staffs.get(0);
            for (int x = Math.max(left, center - radius);
                    x <= Math.min(right, center + radius);
                    x++) {
                int a = top + staff.top(), b = top + staff.bottom(), ink = 0;
                for (int y = a; y <= b; y++) if ((gray[y * width + x] & 255) < 180) ink++;
                if (ink < (b - a + 1) * .95f) continue;
                int clearance =
                        Math.max(2, Math.round(staff.gap() * .3f))
                                + Math.max(1, Math.round(staff.gap() * .22f));
                boolean clean = true;
                for (int edge : new int[] {a, b})
                    for (int dy = -clearance; dy <= clearance; dy++) {
                        int y = edge + dy;
                        if (y < 0 || y >= height) {
                            clean = false;
                            continue;
                        }
                        if (verifiedRuleBand(gray, width, height, x, edge, y, staff.gap()))
                            continue;
                        if ((edge == a && dy < -1) || (edge == b && dy > 1))
                            if ((gray[y * width + x] & 255) < 180
                                    && !verifiedRuleFringe(
                                            gray, width, height, x, x, edge, y, staff.gap()))
                                clean = false;
                        // Ignore the printed rule itself; a head spreads laterally off that rule.
                        if (Math.abs(dy) <= 1) continue;
                        int reach = Math.max(3, Math.round(staff.gap() * .45f));
                        for (int dx : new int[] {-reach, reach})
                            if (x + dx >= 0
                                    && x + dx < width
                                    && (gray[y * width + x + dx] & 255) < 180
                                    && !verifiedRuleFringe(
                                            gray, width, height, x, x + dx, edge, y, staff.gap())
                                    && !ThinBoundaryArc.proved(
                                            gray,
                                            width,
                                            height,
                                            x,
                                            edge,
                                            staff.gap(),
                                            edge == a ? 1 : -1)) clean = false;
                    }
                if (clean) return true;
            }
        }
        if (staffs.size() < 2) return false;
        for (int x = Math.max(left, center - radius); x <= Math.min(right, center + radius); x++) {
            int supported = 0;
            for (var staff : staffs) {
                int ink = 0;
                for (int y = staff.top() + top; y <= staff.bottom() + top; y++) {
                    boolean dark = false;
                    for (int dx = -1; dx <= 1; dx++)
                        if (x + dx >= 0 && x + dx < width && (gray[y * width + x + dx] & 255) < 180)
                            dark = true;
                    if (dark) ink++;
                }
                if (ink >= (staff.bottom() - staff.top() + 1) * .90f) supported++;
            }
            if (supported >= 2) return true;
        }
        return false;
    }

    /** Ignore only the connected rule band independently visible on both sides of the separator. */
    private static boolean verifiedRuleBand(
            byte[] gray, int width, int height, int x, int edge, int y, float gap) {
        if (Math.abs(y - edge) > Math.max(1, Math.round(gap * .22f))) return false;
        int near = Math.max(3, Math.round(gap * .8f));
        int far = Math.max(near + 3, Math.round(gap * 2.3f));
        if (x - far < 0 || x + far >= width) return false;
        for (int row = Math.min(edge, y); row <= Math.max(edge, y); row++) {
            if (row < 0 || row >= height) return false;
            for (int side : new int[] {-1, 1}) {
                int ink = 0;
                for (int dx = near; dx <= far; dx++)
                    if ((gray[row * width + x + side * dx] & 255) < 180) ink++;
                if (ink < (far - near + 1) * .85f) return false;
            }
        }
        return true;
    }

    /** One fading raster row may border a separately proved horizontal rule. */
    private static boolean verifiedRuleFringe(
            byte[] gray,
            int width,
            int height,
            int boundaryX,
            int sampleX,
            int edge,
            int y,
            float gap) {
        int distance = Math.abs(y - edge);
        if (distance < 1 || distance > Math.max(1, Math.round(gap * .22f)) + 1) return false;
        int toward = y + (edge > y ? 1 : -1), away = y + (edge > y ? -1 : 1);
        if (toward < 0
                || away < 0
                || toward >= height
                || away >= height
                || sampleX < 0
                || sampleX >= width) return false;
        int ink = gray[y * width + sampleX] & 255, core = gray[toward * width + sampleX] & 255;
        return core < 170
                && ink >= core + 24
                && (gray[away * width + sampleX] & 255) >= ink
                && verifiedRuleBand(gray, width, height, boundaryX, toward, toward, gap);
    }

    static boolean finiteDetectedSeparator(MeasureRegion bar, float cut,
            byte[] labels, byte[] gray, int width, int height) {
        float gap = (bar.bottom() - bar.top()) * height / 8f;
        if (gap < 8 || gap > 30) return false;
        float x = cut * width;
        float center = (bar.top() + bar.bottom()) * height * .5f;
        var staff = PrintedDirectionStaff.printedRules(gray, width, height, x, center + 2 * gap, gap);
        if (staff == null) return false;
        int[] rows = new int[5];
        for (int i = 0; i < rows.length; i++) rows[i] = Math.round(staff[0] - (4 - i) * staff[1]);
        return OmrMeasurePostProcessor.provesFiniteBarline(
                labels, gray, width, height, Math.round(x), rows, staff[1], 0);
    }

    /** A detected two-rule separator can sit inside a crop with extra vertical padding. */
    static boolean printedDoubleBarline(
            MeasureRegion region, float cut, byte[] gray, int width, int height) {
        int top = Math.max(0, Math.round(region.top() * height));
        int bottom = Math.min(height - 1, Math.round(region.bottom() * height));
        int center = Math.round(cut * width);
        int left = Math.max(0, center - Math.round(width * .065f));
        int right = Math.min(width - 1, center + Math.round(width * .065f));
        int cropWidth = right - left + 1, cropHeight = bottom - top + 1;
        if (cropWidth < 24 || cropHeight < 20) return false;
        byte[] crop = new byte[cropWidth * cropHeight];
        for (int y = top; y <= bottom; y++)
            System.arraycopy(gray, y * width + left, crop, (y - top) * cropWidth, cropWidth);
        var staffs = RawStaffLineDetector.detect(crop, cropWidth, cropHeight);
        if (staffs.size() != 1) return false;
        var staff = staffs.get(0);
        int a = top + staff.top(), b = top + staff.bottom();
        float gap = staff.gap();
        int reach = Math.max(3, Math.round(gap * .8f));
        int firstRail = -1, lastRail = -1;
        for (int x = Math.max(0, center - reach); x <= Math.min(width - 1, center + reach); x++) {
            int dark = 0;
            for (int y = a; y <= b; y++) if ((gray[y * width + x] & 255) < 150) dark++;
            if (dark < (b - a + 1) * .93f) continue;
            int outside = 0;
            for (int edge = 0; edge < 2; edge++)
                for (int distance = 3; distance <= Math.round(gap * .5f); distance++) {
                    int y = edge == 0 ? a - distance : b + distance;
                    if (y < 0 || y >= height || (gray[y * width + x] & 255) < 150) outside++;
                }
            if (outside > 2) continue;
            if (firstRail < 0) firstRail = x;
            lastRail = x;
        }
        if (firstRail < 0 || lastRail - firstRail < gap * .44f) return false;
        for (int x = firstRail + 2; x <= lastRail - 2; x++) {
            boolean clear = true;
            for (int space = 0; space < 4; space++) {
                int y = Math.round(a + (space + .5f) * (b - a) / 4);
                if ((gray[y * width + x] & 255) < 180) clear = false;
            }
            if (clear) return true;
        }
        return false;
    }
}
