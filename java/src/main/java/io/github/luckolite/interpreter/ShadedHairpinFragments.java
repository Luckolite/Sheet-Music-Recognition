// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;

/** Bounded collinear fragments propose a wedge only after both original raw arms prove it. */
final class ShadedHairpinFragments {
    record Rail(
            PlayingTechniqueDetector.Staff staff,
            int left,
            int right,
            double slope,
            double intercept) {}

    record Shape(PlayingTechniqueDetector.Staff staff, int left, int right, int direction) {}

    private ShadedHairpinFragments() {}

    static List<Rail> pieces(
            PlayingTechniqueDetector.Staff staff, int left, int right, int[] upper, int[] lower) {
        Rail single = fragment(staff, left, right, upper, lower);
        if (single != null) return List.of(single);
        if (staff == null
                || upper == null
                || lower == null
                || upper.length != right - left + 1
                || lower.length != upper.length
                || !Float.isFinite(staff.gap())
                || staff.gap() < 3
                || left < 0
                || right < left) return List.of();
        var result = new ArrayList<Rail>();
        for (int side = 0; side < 2; side++) {
            int[] edge = side == 0 ? upper : lower;
            int start = 0;
            while (start < edge.length) {
                while (start < edge.length
                        && (edge[start] == Integer.MAX_VALUE || edge[start] == Integer.MIN_VALUE))
                    start++;
                if (start >= edge.length) break;
                int end = start;
                while (end + 1 < edge.length
                        && edge[end + 1] != Integer.MAX_VALUE
                        && edge[end + 1] != Integer.MIN_VALUE
                        && Math.abs(edge[end + 1] - edge[end]) <= Math.max(2, staff.gap() * .2))
                    end++;
                if (end - start + 1 >= staff.gap() * 2) {
                    int[] boundary = new int[end - start + 1];
                    for (int x = 0; x < boundary.length; x++)
                        boundary[x] = edge[start + x] + (side == 0 ? 1 : -1);
                    Rail rail = fragment(staff, left + start, left + end, boundary, boundary);
                    if (rail != null) result.add(rail);
                }
                start = end + 1;
            }
        }
        return List.copyOf(result);
    }

    static Rail fragment(
            PlayingTechniqueDetector.Staff staff, int left, int right, int[] upper, int[] lower) {
        if (staff == null
                || upper == null
                || lower == null
                || !Float.isFinite(staff.gap())
                || staff.gap() < 3
                || right < left
                || left < 0) return null;
        float gap = staff.gap();
        int w = right - left + 1;
        if (w < gap * 2 || upper.length != w || lower.length != w) return null;
        int n = 0;
        double sx = 0, sy = 0, sxx = 0, sxy = 0;
        for (int x = 0; x < w; x++) {
            if (upper[x] == Integer.MAX_VALUE || lower[x] - upper[x] > Math.max(3, gap * .4))
                continue;
            double y = (upper[x] + lower[x]) * .5;
            n++;
            sx += x;
            sy += y;
            sxx += (double) x * x;
            sxy += x * y;
        }
        if (n < w * .85) return null;
        double d = n * sxx - sx * sx;
        if (d <= 0) return null;
        double slope = (n * sxy - sx * sy) / d, at = (sy - slope * sx) / n;
        if (Math.abs(slope) > .15) return null;
        int capOutliers = 0, capWidth = (int) Math.ceil(gap * .75);
        for (int x = 0; x < w; x++)
            if (upper[x] != Integer.MAX_VALUE
                    && lower[x] - upper[x] <= Math.max(3, gap * .4)
                    && Math.abs((upper[x] + lower[x]) * .5 - (at + slope * x))
                            > Math.max(1.5, gap * .12)) {
                if (x >= capWidth && x < w - capWidth) return null;
                capOutliers++;
            }
        if (capOutliers > n * .05) return null;
        return new Rail(staff, left, right, slope, at - slope * left);
    }

    static List<Shape> recover(List<Rail> fragments, byte[] gray, int width, int height) {
        if (gray == null || width <= 0 || height <= 0 || gray.length != (long) width * height)
            return List.of();
        var rails = new ArrayList<Rail>(fragments);
        rails.sort(Comparator.comparingInt(Rail::left));
        boolean changed = true;
        while (changed) {
            changed = false;
            outer:
            for (int i = 0; i < rails.size(); i++)
                for (int j = i + 1; j < rails.size(); j++) {
                    Rail a = rails.get(i), b = rails.get(j);
                    double g = a.staff().gap();
                    if (!a.staff().equals(b.staff())
                            || b.left() - a.right() > g
                            || Math.abs(a.slope() - b.slope()) > .035) continue;
                    int near = Math.max(a.left(), Math.min(a.right(), b.left()));
                    // Both fragments carry their own bounded raster fitting error.
                    if (Math.abs(row(a, near) - row(b, near)) > Math.max(3, g * .24)) continue;
                    int overlapRight = Math.min(a.right(), b.right());
                    if (overlapRight - near > g
                            && Math.abs(row(a, overlapRight) - row(b, overlapRight))
                                    > Math.max(3, g * .24)) continue;
                    if (b.left() > a.right() + 1 && !rawGap(a, b, gray, width, height)) continue;
                    int left = Math.min(a.left(), b.left()), right = Math.max(a.right(), b.right());
                    Rail first = a.left() <= b.left() ? a : b,
                            last = a.right() >= b.right() ? a : b;
                    double slope =
                            (row(last, right) - row(first, left)) / Math.max(1, right - left);
                    Rail merged =
                            new Rail(
                                    a.staff(), left, right, slope, row(first, left) - slope * left);
                    rails.set(i, merged);
                    rails.remove(j);
                    changed = true;
                    break outer;
                }
        }
        var result = new ArrayList<Shape>();
        for (int i = 0; i < rails.size(); i++)
            for (int j = i + 1; j < rails.size(); j++) {
                Rail a = rails.get(i), b = rails.get(j);
                double g = a.staff().gap();
                if (!a.staff().equals(b.staff())
                        || a.right() - a.left() < g * 4
                        || b.right() - b.left() < g * 4) continue;
                int commonLeft = Math.max(a.left(), b.left()),
                        commonRight = Math.min(a.right(), b.right());
                if (commonRight - commonLeft
                        < Math.min(a.right() - a.left(), b.right() - b.left()) * .8) continue;
                int middle = (commonLeft + commonRight) / 2;
                if (row(a, middle) > row(b, middle)) {
                    Rail t = a;
                    a = b;
                    b = t;
                }
                double change = b.slope() - a.slope();
                if (Math.abs(change) < .008) continue;
                double closing = (a.intercept() - b.intercept()) / change;
                int left = Math.min(a.left(), b.left()),
                        right = Math.max(a.right(), b.right()),
                        direction = change > 0 ? 1 : -1;
                if (direction == 1) {
                    if (closing < left - g * 8
                            || closing > left && Math.abs(row(b, left) - row(a, left)) > g * .25)
                        continue;
                    if (closing < left && Math.abs(row(b, left) - row(a, left)) > g * .25)
                        left = (int) Math.round(closing);
                } else {
                    if (closing > right + g * 8
                            || closing < right && Math.abs(row(b, right) - row(a, right)) > g * .25)
                        continue;
                    if (closing > right && Math.abs(row(b, right) - row(a, right)) > g * .25)
                        right = (int) Math.round(closing);
                }
                int w = right - left + 1;
                if (left < 0
                        || right >= width
                        || w < g * 6
                        || Math.min(a.right() - a.left(), b.right() - b.left()) < w * .5
                        || Math.max(a.right() - a.left(), b.right() - b.left()) < w * .85) continue;
                double open =
                        direction == 1
                                ? row(b, right) - row(a, right)
                                : row(b, left) - row(a, left);
                if (open < g * .55 || open > g * 3) continue;
                double ymin =
                        Math.min(
                                Math.min(row(a, left), row(a, right)),
                                Math.min(row(b, left), row(b, right)));
                double ymax =
                        Math.max(
                                Math.max(row(a, left), row(a, right)),
                                Math.max(row(b, left), row(b, right)));
                if (!(ymin > a.staff().bottom() + g * .25 || ymax < a.staff().top() - g * .25))
                    continue;
                if (!rawPair(a, b, left, right, gray, width, height)) continue;
                Shape shape = new Shape(a.staff(), left, right, direction);
                boolean duplicate = false;
                for (Shape old : result)
                    if (old.staff().equals(shape.staff())
                            && old.direction() == direction
                            && Math.abs(old.left() - left) < g
                            && Math.abs(old.right() - right) < g) duplicate = true;
                if (!duplicate) result.add(shape);
            }
        return List.copyOf(result);
    }

    /** Long crescendos can have two separate upper cores and a lower arm broken by light paper. */
    static List<Shape> recoverLongInterrupted(List<Rail> cores, byte[] prepared, byte[] original,
            int width, int height) {
        if (prepared == null || original == null || prepared == original
                || prepared.length != (long) width * height || original.length != prepared.length
                || cores.size() > 160) return List.of();
        var sorted = new ArrayList<>(cores);
        sorted.sort(Comparator.comparingInt(Rail::left));
        var result = new ArrayList<Shape>();
        long budget = 4_000_000L;
        for (var start : sorted) {
            var staff = start.staff();
            float gap = staff.gap();
            if (staff.count() != 2 || staff.index() != 0
                    || start.right() - start.left() < gap * 8 || Math.abs(start.slope()) > .055) continue;
            int left = start.left();
            double tip = row(start, left);
            if (tip < staff.bottom() + gap * 3.6 || tip > staff.bottom() + gap * 6.4) continue;
            for (var jaw : sorted) {
                if (jaw.left() - start.right() > gap * 6) break;
                int right = jaw.right(), length = right - left + 1;
                if (!jaw.staff().equals(staff) || jaw.left() <= start.right()
                        || jaw.right() - jaw.left() < gap * 4.5 || Math.abs(jaw.slope()) > .055
                        || length < gap * 15 || length > gap * 29
                        || start.right() - left < length * .42
                        || jaw.right() - jaw.left() < length * .20) continue;
                double end = row(jaw, right), slope = (end - tip) / (right - left);
                var upper = new Rail(staff, left, right, slope, tip - slope * left);
                if (Math.abs(row(upper, start.right()) - row(start, start.right())) > gap * .22
                        || Math.abs(row(upper, jaw.left()) - row(jaw, jaw.left())) > gap * .22) continue;
                for (var lower : sorted) {
                    if (lower.left() >= right) break;
                    if (!lower.staff().equals(staff) || lower.left() < left + length * .35
                            || Math.abs(lower.right() - right) > gap * 1.4
                            || lower.right() - lower.left() < gap * 4.5
                            || lower.slope() - slope < .027 || lower.slope() - slope > .11
                            || Math.abs(row(lower, left) - tip) > gap * .18) continue;
                    double mouth = row(lower, right) - end;
                    if (mouth < gap * .65 || mouth > gap * 2.0) continue;
                    budget -= 2L * length * (18 + 3 * Math.round(gap));
                    if (budget < 0) return List.of();
                    if (!interruptedArms(upper, lower, prepared, width, height)
                            || !interruptedArms(upper, lower, original, width, height)) continue;
                    var shape = new Shape(staff, left, right, 1);
                    if (!result.contains(shape)) result.add(shape);
                    break;
                }
            }
        }
        return List.copyOf(result);
    }


    /** A joined tip and two separated arms can survive when their component labels are fragmented. */
    static boolean provesAttackBoundCrescendo(byte[] prepared, byte[] original, int width, int height,
            PlayingTechniqueDetector.Staff upper, PlayingTechniqueDetector.Staff lower,
            int openingAttack, int closingAttack) {
        if (prepared == null || original == null || prepared == original
                || prepared.length != (long) width * height || original.length != prepared.length) return false;
        float gap = upper.gap();
        int first = openingAttack + Math.round(gap * .52f), last = openingAttack + Math.round(gap * .95f);
        int right = closingAttack - Math.round(gap * .60f);
        int from = Math.round(Math.max(upper.bottom() + gap * 4.2f, lower.top() - gap * 5.5f));
        int through = Math.round(Math.min(upper.bottom() + gap * 6.3f, lower.top() - gap * 3.8f));
        int flank = Math.round(gap * .51f), radius = Math.round(gap * .17f);
        if (first < 0 || right >= width || right - last < gap * 12 || right - first > gap * 22
                || from - gap * 1.7f < 0 || through + gap * 2.5f >= height) return false;
        int riseMin = Math.round(gap * .27f), riseMax = Math.round(gap * .87f);
        int dropMin = Math.round(gap * .66f), dropMax = Math.round(gap * 1.40f);
        for (int left = first; left <= last; left++) {
            for (int tip = from; tip <= through; tip++) {
                if (!terminalArm(prepared, width, left, tip, flank, radius, gap)
                        || !terminalArm(original, width, left, tip, flank, radius, gap)) continue;
                for (int top = tip - riseMax; top <= tip - riseMin; top += 2) {
                    if (!terminalArm(prepared, width, right, top, flank, radius, gap)
                            || !terminalArm(original, width, right, top, flank, radius, gap)) continue;
                    var a = ray(upper, left, right, tip, top);
                    for (int bottom = tip + dropMin; bottom <= tip + dropMax; bottom += 2) {
                        if (bottom - top > gap * 2.1f
                                || !terminalArm(prepared, width, right, bottom, flank, radius, gap)
                                || !terminalArm(original, width, right, bottom, flank, radius, gap)) continue;
                        var b = ray(upper, left, right, tip, bottom);
                        if (interruptedArms(a, b, original, width, height)
                                && interruptedArms(a, b, prepared, width, height)) return true;
                    }
                }
            }
        }
        return false;
    }

    private static Rail ray(PlayingTechniqueDetector.Staff staff, int left, int right, int tip, int end) {
        double slope = (end - tip) / (double) (right - left);
        return new Rail(staff, left, right, slope, tip - slope * left);
    }

    private static boolean interruptedArms(Rail upper, Rail lower, byte[] gray, int width, int height) {
        double gap = upper.staff().gap();
        int left = upper.left(), right = upper.right(), len = right - left + 1;
        int flank = Math.max(4, (int) Math.round(gap * .5));
        int radius = Math.max(2, (int) Math.round(gap * .21));
        int cap = Math.max(6, (int) Math.round(gap * .45));
        int upperHits = 0, lowerHits = 0, upperGap = 0, lowerGap = 0;
        int tip = 0, jaws = 0, clear = 0, aperture = 0;
        for (int x = left; x <= right; x++) {
            int a = (int) Math.round(row(upper, x)), b = (int) Math.round(row(lower, x));
            if (x < 0 || x >= width || a - flank < 0 || b + flank >= height || b < a - radius)
                return false;
            int paper = Math.max(gray[(a - flank) * width + x] & 255, gray[(b + flank) * width + x] & 255);
            boolean u = thinInk(gray, width, x, a, paper, radius, flank, gap);
            boolean d = thinInk(gray, width, x, b, paper, radius, flank, gap);
            if (!u && !d && paper < 150) return false;
            if (u) upperHits++;
            if (d) lowerHits++;
            upperGap = u ? 0 : upperGap + 1;
            lowerGap = d ? 0 : lowerGap + 1;
            if (upperGap > gap * 3.5 || lowerGap > gap * 3.5) return false;
            if (x - left < cap && u && d
                    && joinedApexInk(gray, width, x, Math.min(a, b), Math.max(a, b),
                            paper, radius, flank, gap)) tip++;
            if (right - x < cap && u && d) jaws++;
            if (b - a >= gap * .48) {
                aperture++;
                if ((gray[((a + b) / 2) * width + x] & 255) >= paper - 13) clear++;
            }
        }
        return upperHits >= len * .76 && lowerHits >= len * .76
                && tip >= cap * .55 && jaws >= cap * .8
                && aperture >= len * .35 && clear >= aperture * .94;
    }


    /** A flat lower arm can fade near the closing point while its opposing arm stays visible. */
    static boolean provesFlatClosing(Rail lower, int noteX, byte[] prepared, byte[] original, int width, int height) {
        float gap = lower.staff().gap();
        int left = lower.left(), right = -1;
        int tipRadius = Math.round(gap * .17f), flank = Math.round(gap * .51f);
        int min = Math.max(left + Math.round(gap * 5.5f), noteX - Math.round(gap * .85f));
        int max = Math.min(left + Math.round(gap * 8.4f), noteX + Math.round(gap * .45f));
        if (left < 0 || max >= width || tipRadius < 2 || flank <= tipRadius
                || min > max || row(lower, left) - gap * 2.1 < 0
                || row(lower, max) + gap * 1.1 >= height) return false;
        for (int x = max; x >= min; x--) {
            int y = (int) Math.round(row(lower, x) - gap * .18f);
            if (thinInk(prepared, width, x, y, flatPaper(prepared, width, x, y, y, flank),
                        tipRadius, flank, gap)
                    && thinInk(original, width, x, y, flatPaper(original, width, x, y, y, flank),
                        tipRadius, flank, gap)) {
                right = x;
                break;
            }
        }
        if (right < 0 || lower.right() - left < (right - left) * .48f) return false;
        double end = row(lower, right) - gap * .18f;
        int minOpening = Math.round(gap * .65f), maxOpening = Math.round(gap * 1.15f);
        for (int opening = minOpening; opening <= maxOpening; opening++) {
            double start = row(lower, left) - opening, slope = (end - start) / (right - left);
            var upper = new Rail(lower.staff(), left, right, slope, start - slope * left);
            if (flatClosingContour(upper, lower, prepared, width, height)
                    && flatClosingContour(upper, lower, original, width, height)) return true;
        }
        return false;
    }

    /** Long closing wedges may reach the last attack despite broken ink in both arms. */
    static boolean provesTerminalDiminuendo(byte[] prepared, byte[] original, int width, int height,
            PlayingTechniqueDetector.Staff upper, PlayingTechniqueDetector.Staff lower,
            int openingAttack, int closingAttack, int divider) {
        float gap = upper.gap();
        int first = openingAttack + Math.round(gap * .35f);
        int last = closingAttack + Math.round(gap * .12f);
        if (first < 0 || divider < last || divider + gap >= width
                || divider - last > gap * 1.45f || last - first < gap * 13 || last - first > gap * 24)
            return false;
        if (!heavyDivider(prepared, width, divider, upper, lower, 80)
                || !heavyDivider(original, width, divider, upper, lower, 145)) return false;
        int firstRow = Math.round(Math.max(upper.bottom() + gap * 3.7f, lower.top() - 5.8f * gap));
        int lastRow = Math.round(lower.top() - gap * 3.8f);
        int flank = Math.round(gap * .51f), radius = Math.round(gap * .17f);
        int minOpening = Math.round(gap * 1.25f), maxOpening = Math.round(gap * 1.73f);
        int maxDrift = Math.round(gap * .59f);
        if (firstRow - flank < 0 || lastRow + maxOpening + maxDrift + flank >= height) return false;
        for (int y = firstRow; y <= lastRow; y++) {
            if (!terminalArm(prepared, width, first, y, flank, radius, gap)
                    || !terminalArm(original, width, first, y, flank, radius, gap)) continue;
            for (int opening = minOpening; opening <= maxOpening; opening++) {
                if (!terminalArm(prepared, width, first, y + opening, flank, radius, gap)
                        || !terminalArm(original, width, first, y + opening, flank, radius, gap)) continue;
                for (int end = y - maxDrift; end <= y + maxDrift; end++) {
                    if (!terminalArm(prepared, width, last, end, flank, radius, gap)
                            || !terminalArm(original, width, last, end, flank, radius, gap)
                            || !terminalAperture(original, width, first, last, y, y + opening, end, gap, true)
                            || !terminalAperture(prepared, width, first, last, y, y + opening, end, gap, false))
                        continue;
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean terminalArm(byte[] gray, int width, int x, int y, int flank, int radius, float gap) {
        int paper = flatPaper(gray, width, x, y, y, flank);
        return paper >= 153 && thinInk(gray, width, x, y, paper, radius, flank, gap);
    }

    private static boolean terminalAperture(byte[] gray, int width, int first, int last,
            int top, int bottom, int tip, float gap, boolean raw) {
        int radius = Math.round(gap * .17f), flank = Math.round(gap * .51f);
        int count = 0, upper = 0, lower = 0, brokenUpper = 0, brokenLower = 0, visible = 0, clear = 0;
        int openAtStart = 0, closedAtEnd = 0;
        int openingLength = Math.round(gap * .7f);
        for (int x = first; x <= last; x += 2) {
            float p = (x - first) / (float) (last - first);
            int a = Math.round(top + (tip - top) * p), b = Math.round(bottom + (tip - bottom) * p);
            boolean u = terminalArm(gray, width, x, a, flank, radius, gap);
            boolean l = terminalArm(gray, width, x, b, flank, radius, gap);
            count++;
            if (u) upper++;
            if (l) lower++;
            brokenUpper = u ? 0 : brokenUpper + 2;
            brokenLower = l ? 0 : brokenLower + 2;
            if (Math.max(brokenUpper, brokenLower) > gap * (raw ? 1.75f : 3.15f)) return false;
            if (b - a >= gap * .58f) {
                visible++;
                int paper = flatPaper(gray, width, x, a, b, flank);
                if ((gray[((a + b) / 2) * width + x] & 255) >= paper - 18) clear++;
            }
            if (u && l && x - first <= openingLength) openAtStart++;
            if (u && l && last - x <= openingLength) closedAtEnd++;
        }
        return openAtStart * 2 >= openingLength * .8f && closedAtEnd * 2 >= openingLength * .8f
                && Math.min(upper, lower) >= count * (raw ? .80f : .715f)
                && visible >= count * .54f && clear >= visible * .83f;
    }

    private static boolean heavyDivider(byte[] gray, int width, int divider,
            PlayingTechniqueDetector.Staff upper, PlayingTechniqueDetector.Staff lower, int threshold) {
        float gap = upper.gap();
        int radius = Math.round(gap);
        int first = Math.round(upper.bottom() + gap), last = Math.round(lower.top() - gap);
        if (last <= first) return false;
        int hits = 0;
        for (int i = 0; i < 7; i++) {
            int offset = (first + i * (last - first) / 6) * width;
            int x = Math.max(0, divider - radius), bound = Math.min(width - 1, divider + radius);
            while (x < bound && (gray[offset + x] & 255) >= threshold) x++;
            int a = x;
            while (x < bound && (gray[offset + x] & 255) < threshold) x++;
            int b = x;
            while (x < bound && (gray[offset + x] & 255) >= threshold) x++;
            int c = x;
            while (x < bound && (gray[offset + x] & 255) < threshold) x++;
            if (b > a && b - a <= gap * .34f && c - b >= gap * .10f && c - b <= gap * .55f
                    && x - c >= gap * .37f) hits++;
        }
        return hits >= 5;
    }



    private static int flatPaper(byte[] gray, int width, int x, int top, int bottom, int flank) {
        return Math.max(gray[(top - flank) * width + x] & 255, gray[(bottom + flank) * width + x] & 255);
    }

    private static boolean flatClosingContour(Rail upper, Rail lower, byte[] gray, int width, int height) {
        float gap = lower.staff().gap();
        int left = upper.left(), right = upper.right(), span = right - left + 1;
        int half = (int) Math.ceil(span * .53f), cap = Math.round(gap * .4f);
        int flank = Math.round(gap * .51f), radius = Math.round(gap * .17f);
        int upperHits = 0, upperGap = 0, lowerHits = 0, lowerOpening = 0, jaws = 0, tip = 0, clear = 0;
        for (int x = left; x <= right; x++) {
            int top = (int) Math.round(row(upper, x)), bottom = (int) Math.round(row(lower, x));
            if (top - flank < 0 || bottom + flank >= height || top >= bottom) return false;
            int paper = flatPaper(gray, width, x, top, bottom, flank);
            boolean u = thinInk(gray, width, x, top, paper, radius, flank, gap);
            boolean l = thinInk(gray, width, x, bottom, paper, radius, flank, gap);
            if (!u && x - left >= half && bottom - top <= gap * .55f)
                u = joinedApexInk(gray, width, x, top, bottom, paper, radius, flank, gap);
            if (u) upperHits++;
            if (l) lowerHits++;
            upperGap = u ? 0 : upperGap + 1;
            if (upperGap > gap * 1.55f) return false;
            if (x - left < cap && u && l && bottom - top > gap * .53f) jaws++;
            if (right - x < cap && u && bottom - top <= gap * .28f) tip++;
            if (x - left < half) {
                if (l) lowerOpening++;
                if ((gray[((top + bottom) / 2) * width + x] & 255) >= paper - 13) clear++;
            }
        }
        return jaws >= cap * .68f && tip >= cap * .75f && upperHits >= span * .72f
                && lowerHits >= span * .51f && lowerOpening >= half * .85f && clear >= half * .81f;
    }


    private static boolean rawPair(
            Rail upper, Rail lower, int left, int right, byte[] gray, int width, int height) {
        double g = upper.staff().gap();
        int flank = Math.max(4, (int) Math.round(g * .5)),
                radius = Math.max(2, (int) Math.round(g * .15));
        int up = 0,
                down = 0,
                open = 0,
                eligible = 0,
                shade = 0,
                cap = 0,
                upExtended = 0,
                downExtended = 0,
                upExtendedInk = 0,
                downExtendedInk = 0;
        int length = right - left + 1;
        int capWidth = Math.max(3, (int) Math.round(g * .3));
        boolean opens = row(lower, right) - row(upper, right) > row(lower, left) - row(upper, left);
        for (int x = left; x <= right; x++) {
            double ay = row(upper, x), by = row(lower, x);
            int a = (int) Math.round(ay), b = (int) Math.round(by);
            if (a - flank < 0 || b + flank >= height || a > b + 1) return false;
            int paper =
                    Math.max(
                            gray[(a - flank) * width + x] & 255,
                            gray[(b + flank) * width + x] & 255);
            if (paper >= 96 && paper < 185) shade++;
            boolean extendUp = x < upper.left() || x > upper.right(),
                    extendDown = x < lower.left() || x > lower.right();
            // Outside a measured core, both endpoint fit errors can contribute.
            int upRadius = extendUp ? Math.max(radius, (int) Math.ceil(g * .24)) : radius;
            int downRadius = extendDown ? Math.max(radius, (int) Math.ceil(g * .24)) : radius;
            boolean upInk = thinInk(gray, width, x, a, paper, upRadius, flank, g),
                    downInk = thinInk(gray, width, x, b, paper, downRadius, flank, g);
            if ((!upInk || !downInk)
                    && by - ay < g * .55
                    && joinedApexInk(gray, width, x, a, b, paper, radius, flank, g)) {
                upInk = true;
                downInk = true;
            }
            if (extendUp) {
                upExtended++;
                if (upInk) upExtendedInk++;
            }
            if (extendDown) {
                downExtended++;
                if (downInk) downExtendedInk++;
            }
            if (upInk) up++;
            if (downInk) down++;
            if ((opens ? x - left : right - x) < capWidth
                    && upInk
                    && downInk
                    && Math.abs(by - ay) <= g * .25) cap++;
            if (by - ay >= g * .55) {
                eligible++;
                if ((gray[((a + b) / 2) * width + x] & 255) >= paper - 12) open++;
            }
        }
        return shade >= length * .8
                && up >= length * .9
                && down >= length * .9
                && eligible >= length * .25
                && open >= eligible * .8
                && cap >= capWidth * .8
                && upExtendedInk >= upExtended * .95
                && downExtendedInk >= downExtended * .95;
    }

    private static boolean thinInk(
            byte[] gray, int width, int x, int y, int paper, int radius, int flank, double gap) {
        int threshold = paper - 18;
        for (int yy = y - radius; yy <= y + radius; yy++) {
            if ((gray[yy * width + x] & 255) >= threshold) continue;
            int top = yy, bottom = yy;
            while (top > y - flank && (gray[(top - 1) * width + x] & 255) < threshold) top--;
            while (bottom < y + flank && (gray[(bottom + 1) * width + x] & 255) < threshold)
                bottom++;
            if (top > y - flank
                    && bottom < y + flank
                    && bottom - top + 1 <= gap * .5 + 1
                    && Math.abs((top + bottom) * .5 - y) <= radius) return true;
        }
        return false;
    }

    private static boolean rawGap(Rail a, Rail b, byte[] gray, int width, int height) {
        double g = a.staff().gap();
        int hits = 0,
                total = 0,
                flank = Math.max(4, (int) Math.round(g * .5)),
                radius = Math.max(2, (int) Math.round(g * .15));
        for (int x = a.right() + 1; x < b.left(); x++) {
            int y = (int) Math.round((row(a, x) + row(b, x)) * .5);
            if (x < 0 || x >= width || y - flank < 0 || y + flank >= height) return false;
            int paper =
                    Math.max(
                            gray[(y - flank) * width + x] & 255,
                            gray[(y + flank) * width + x] & 255);
            total++;
            if (thinInk(gray, width, x, y, paper, radius, flank, g)) hits++;
        }
        return total > 0 && hits >= total * .8;
    }

    private static boolean joinedApexInk(
            byte[] gray,
            int width,
            int x,
            int upper,
            int lower,
            int paper,
            int radius,
            int flank,
            double gap) {
        int center = (upper + lower) / 2, threshold = paper - 18;
        if ((gray[center * width + x] & 255) >= threshold) return false;
        int top = center, bottom = center;
        while (top > upper - flank && (gray[(top - 1) * width + x] & 255) < threshold) top--;
        while (bottom < lower + flank && (gray[(bottom + 1) * width + x] & 255) < threshold)
            bottom++;
        return top > upper - flank
                && bottom < lower + flank
                && top <= upper + radius
                && bottom >= lower - radius
                && bottom - top + 1 <= Math.max(0, lower - upper) + gap * .5 + 1;
    }

    private static double row(Rail rail, int x) {
        return rail.intercept() + rail.slope() * x;
    }
}
