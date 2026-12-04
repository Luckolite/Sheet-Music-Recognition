// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static io.github.luckolite.interpreter.RawStaffLineDetector.DARK;
import static io.github.luckolite.interpreter.RawStaffLineDetector.PRECOMPUTES_STAFF_BOUNDS;
import static io.github.luckolite.interpreter.RawStaffLineDetector.detect;
import static io.github.luckolite.interpreter.RawStaffLineDetector.printedRuleCount;
import static io.github.luckolite.interpreter.RawStaffLineDetector.rejectUnsupportedAliases;

import io.github.luckolite.interpreter.RawStaffLineDetector.Candidate;
import io.github.luckolite.interpreter.RawStaffLineDetector.StaffLines;

/** Raw staff scale and printed system ownership checks. */
abstract class RawStaffLinePolicies {
    static List<StaffLines> detectPrepared(byte[] gray, int width, int height) {
        var memo = RegionalStaffSeeds.boundGray(gray, width, height);
        if (memo != null && memo.rawStaffLines != null) return copyStaffLines(memo.rawStaffLines);
        return rememberStaffLines(memo, detect(gray, width, height));
    }

    private static List<StaffLines> rememberStaffLines(
            RegionalStaffSeeds.PageMemo memo, List<StaffLines> lines) {
        if (memo != null) memo.rawStaffLines = copyStaffLines(lines);
        return lines;
    }

    private static List<StaffLines> copyStaffLines(List<StaffLines> lines) {
        if (lines.isEmpty()) return lines;
        var copy = new ArrayList<StaffLines>(lines.size());
        for (var staff : lines) copy.add(new StaffLines(staff.rows().clone(), staff.gap()));
        return List.copyOf(copy);
    }

    /** Finds five-line groups in an already deskewed projection. Shared with the semantic
     * postprocessor so stray staff-labelled notation between lines cannot merge a whole system
     * into one continuous projection band. */
    static List<StaffLines> detectFromStrength(int[] rowStrength, int minimumStrength, int height) {
        return detectFromStrength(rowStrength, minimumStrength, height, null);
    }

    static List<StaffLines> detectFromStrength(
            int[] rowStrength,
            int minimumStrength,
            int height,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        return detectFromStrength(rowStrength, minimumStrength, height, true, quarterBudget);
    }

    /** A few staff-labelled slurs can invent a sixth-to-tenth-rule group in the
     * narrow whitespace between two independently printed staves. */
    static List<StaffLines> detectFromStrength(
            int[] strength, int minimum, int height, byte[] gray, int width) {
        return detectFromStrength(strength, minimum, height, gray, width, null);
    }

    static List<StaffLines> detectFromStrength(
            int[] strength,
            int minimum,
            int height,
            byte[] gray,
            int width,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
        if (quarterBudget != null && gray != null) throw new FaintQuarterRestInk.Refusal();

        List<StaffLines> original = detectFromStrength(strength, minimum, height, quarterBudget);
        if (gray == null || width <= 0 || gray.length != width * height) return original;
        List<StaffLines> result =
                (quarterBudget == null
                                || quarterBudget.allocate(
                                        1L + 4L * original.size(), 256L + 32L * original.size())
                        ? new ArrayList<>(original)
                        : null);
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int i = 1; i + 1 < original.size(); i++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                StaffLines a = original.get(i - 1), b = original.get(i), c = original.get(i + 1);
                float gap = Math.max(b.gap(), Math.max(a.gap(), c.gap()));
                int above = b.top() - a.bottom(), below = c.top() - b.bottom();
                if (above <= 0 || below <= 0 || above > gap * 1.5f || below > gap * 1.5f) continue;
                if (printedRuleCount(
                                        (quarterBudget == null || quarterBudget.allocate(1, 256)
                                                ? new Candidate(b.rows(), b.gap(), 0)
                                                : null),
                                        gray,
                                        width,
                                        height,
                                        230)
                                <= 1
                        && printedRuleCount(
                                        (quarterBudget == null || quarterBudget.allocate(1, 256)
                                                ? new Candidate(a.rows(), a.gap(), 0)
                                                : null),
                                        gray,
                                        width,
                                        height)
                                >= 4
                        && printedRuleCount(
                                        (quarterBudget == null || quarterBudget.allocate(1, 256)
                                                ? new Candidate(c.rows(), c.gap(), 0)
                                                : null),
                                        gray,
                                        width,
                                        height)
                                >= 4) FaintQuarterRestInk.remove(quarterBudget, result, b);
            }
        }

        rejectUnsupportedAliases(result, gray, width, height);
        return (quarterBudget == null
                        || quarterBudget.allocate(
                                1L + 4L * (result).size(), 128L + 32L * (result).size())
                ? List.copyOf(result)
                : null);
    }

    private static List<StaffLines> detectFromStrength(
            int[] rowStrength, int minimumStrength, int height, boolean filterScale) {
        return detectFromStrength(rowStrength, minimumStrength, height, filterScale, null);
    }

    private static List<StaffLines> detectFromStrength(
            int[] rowStrength,
            int minimumStrength,
            int height,
            boolean filterScale,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        return detectFromStrength(
                rowStrength, minimumStrength, height, filterScale, null, 0, quarterBudget);
    }

    static List<StaffLines> detectFromStrength(
            int[] rowStrength,
            int minimumStrength,
            int height,
            boolean filterScale,
            byte[] gray,
            int width) {
        return detectFromStrength(
                rowStrength, minimumStrength, height, filterScale, gray, width, null);
    }

    private static List<StaffLines> detectFromStrength(
            int[] rowStrength,
            int minimumStrength,
            int height,
            boolean filterScale,
            byte[] gray,
            int width,
            FaintQuarterRestInk.Budget quarterBudget) {
        return RawStaffLineDetector.detectFromStrength(
                rowStrength, minimumStrength, height, filterScale, gray, width, quarterBudget, false);
    }

    /** Replace compressed semantic aliases corroborated by independent printed rules. */
    static List<StaffLines> detectValidatedFromStrength(
            int[] strength, int minimum, int height, byte[] gray, int width) {
        List<StaffLines> original = detectFromStrength(strength, minimum, height);
        List<StaffLines> printed =
                detectFromStrength(strength, minimum, height, false, gray, width);
        List<StaffLines> result = new ArrayList<>(original);
        for (StaffLines proof : printed) {
            List<StaffLines> aliases = new ArrayList<>();
            for (StaffLines existing : result)
                if (existing.gap() < proof.gap() * .68f
                        && existing.top() >= proof.top() - proof.gap() * 2.2f
                        && existing.bottom() <= proof.bottom() + proof.gap() * 2.2f)
                    aliases.add(existing);
            if (aliases.isEmpty()) continue;
            result.removeAll(aliases);
            boolean represented = false;
            for (StaffLines existing : result)
                if (Math.abs(existing.center() - proof.center()) <= proof.gap() * 2.2f
                        && Math.abs(existing.gap() - proof.gap()) <= proof.gap() * .18f)
                    represented = true;
            if (!represented) result.add(proof);
        }
        result.sort(Comparator.comparingInt(StaffLines::top));
        rejectUnsupportedAliases(result, gray, width, height);
        return List.copyOf(result);
    }

    /** Prefer the prevailing staff scale while retaining independently proved parts. */
    static void retainDominantStaffScale(
            List<StaffLines> staffs, byte[] gray, int width, int height) {
        retainDominantStaffScale(staffs, gray, width, height, null);
    }

    static void retainDominantStaffScale(
            List<StaffLines> staffs,
            byte[] gray,
            int width,
            int height,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
        if (quarterBudget != null && gray != null) throw new FaintQuarterRestInk.Refusal();

        if (staffs == null || staffs.size() < 4) return;
        List<Float> gaps =
                (quarterBudget == null || quarterBudget.allocate(1, 256)
                        ? new ArrayList<>()
                        : null);
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 64);
            for (StaffLines staff : staffs) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                FaintQuarterRestInk.add(
                        quarterBudget,
                        gaps,
                        FaintQuarterRestInk.boxFloat(quarterBudget, staff.gap()));
            }
        }

        FaintQuarterRestInk.sort(
                quarterBudget,
                gaps,
                (quarterBudget == null || quarterBudget.allocate(1, 256) ? Float::compare : null));
        float median = gaps.get(gaps.size() / 2);
        int consistent = 0;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 64);
            for (float gap : gaps) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                if (gap >= median * .68f && gap <= median * 1.47f) consistent++;
            }
        }

        if (consistent * 2 < staffs.size()) return;
        List<StaffLines> candidates =
                (quarterBudget == null
                                || quarterBudget.allocate(
                                        1L + 4L * (staffs).size(), 128L + 32L * (staffs).size())
                        ? List.copyOf(staffs)
                        : null);
        FaintQuarterRestInk.removeIf(
                quarterBudget,
                staffs,
                (quarterBudget == null || quarterBudget.allocate(1, 256)
                        ? staff ->
                                (staff.gap() < median * .68f || staff.gap() > median * 1.47f)
                                        && !(gray != null
                                                && ((staff.gap() >= median * .55f
                                                        && staff.gap() < median * .68f
                                                        && connectedToStaff(
                                                                staff, candidates, gray, width, height))
                                                    || (staff.gap() > median * 1.47f
                                                        && RawStaffRasterSupport.corroboratedLargerStaff(
                                                                staff, candidates, median, gray, width))))
                        : null));
    }

    /** Confirm a cue-sized part with a printed rule joining two complete staves. */
    static boolean connectedToStaff(
            StaffLines staff, List<StaffLines> candidates, byte[] gray, int width, int height) {
        if (gray == null) return false;
        int staffEdge = Integer.MIN_VALUE;
        for (StaffLines other : candidates) {
            if (other == staff) continue;
            StaffLines upper = staff.top() < other.top() ? staff : other,
                    lower = upper == staff ? other : staff;
            float gap = Math.max(upper.gap(), lower.gap());
            int separation = lower.top() - upper.bottom();
            if (separation <= 0 || separation > gap * 16) continue;
            int top = Math.max(0, Math.round(upper.bottom() + gap * .12f));
            int bottom = Math.min(height - 1, Math.round(lower.top() - gap * .12f));
            int radius = Math.max(2, Math.round(gap * 2));
            // The queried staff and raster stay unchanged throughout this connection search.
            // Read both edges in their original order before examining either connector.
            int upperEdge =
                    upper == staff && staffEdge != Integer.MIN_VALUE
                            ? staffEdge
                            : leftEdge(upper, gray, width, height);
            int lowerEdge =
                    lower == staff && staffEdge != Integer.MIN_VALUE
                            ? staffEdge
                            : leftEdge(lower, gray, width, height);
            staffEdge = upper == staff ? upperEdge : lowerEdge;
            if (PRECOMPUTES_STAFF_BOUNDS) {
                int firstStart = Math.max(0, upperEdge - radius);
                int firstEnd = Math.min(width - 1, upperEdge + radius);
                if (upperEdge >= 0
                        && hasConnector(gray, width, firstStart, firstEnd, top, bottom, gap)) return true;
                if (lowerEdge >= 0) {
                    int secondStart = Math.max(0, lowerEdge - radius);
                    int secondEnd = Math.min(width - 1, lowerEdge + radius);
                    if (upperEdge < 0) {
                        if (hasConnector(gray, width, secondStart, secondEnd, top, bottom, gap))
                            return true;
                    } else if (hasConnector(gray, width, secondStart, Math.min(secondEnd, firstStart - 1),
                                    top, bottom, gap)
                            || hasConnector(gray, width, Math.max(secondStart, firstEnd + 1), secondEnd,
                                    top, bottom, gap)) return true;
                }
            } else {
                for (int edge : new int[] {upperEdge, lowerEdge}) {
                    if (edge < 0) continue;
                    for (int x = Math.max(0, edge - radius);
                            x <= Math.min(width - 1, edge + radius);
                            x++)
                        if (OmrMeasurePostProcessor.verticalRuleAt(gray, width, x, top, bottom, gap))
                            return true;
                }
            }
        }
        return false;
    }

    private static boolean hasConnector(
            byte[] gray, int width, int start, int end, int top, int bottom, float gap) {
        for (int x = start; x <= end; x++)
            if (OmrMeasurePostProcessor.verticalRuleAt(gray, width, x, top, bottom, gap)) return true;
        return false;
    }

    private static int leftEdge(StaffLines staff, byte[] gray, int width, int height) {
        if (PRECOMPUTES_STAFF_BOUNDS) {
            int[] rows = staff.rows();
            int[] starts = new int[rows.length], ends = new int[rows.length];
            for (int i = 0; i < rows.length; i++) {
                starts[i] = Math.max(0, rows[i] - 1) * width;
                ends[i] = Math.min(height - 1, rows[i] + 1) * width;
            }
            for (int x = 0; x < width; x++) {
                int lines = 0;
                for (int i = 0; i < rows.length && lines + rows.length - i >= 4; i++) {
                    for (int row = starts[i]; row <= ends[i]; row += width) {
                        if ((gray[row + x] & 255) > DARK) continue;
                        if (++lines == 4) return x;
                        break;
                    }
                }
            }
            return -1;
        } else {
            for (int x = 0; x < width; x++) {
                int lines = 0;
                for (int row : staff.rows()) {
                    boolean ink = false;
                    for (int y = Math.max(0, row - 1); y <= Math.min(height - 1, row + 1); y++)
                        if ((gray[y * width + x] & 255) <= DARK) ink = true;
                    if (ink) lines++;
                }
                if (lines >= 4) return x;
            }
            return -1;
        }
    }

    /** Short or pale staves may retain five parallel rules without a long projection. */
    static boolean hasFiveParallelLocalRules(
            StaffLines staff, byte[] gray, int width, int height) {
        int phase = Math.max(1, Math.round(staff.gap() * .5f)),
                radius = Math.max(1, Math.round(staff.gap() * .15f));
        int flank = Math.max(2, Math.round(staff.gap() * .35f)),
                needed = Math.max(12, Math.round(staff.gap() * 4));
        int[] firstRows, lastRows;
        if (PRECOMPUTES_STAFF_BOUNDS) {
            firstRows = new int[5];
            lastRows = new int[5];
        }
        for (int shift = -phase; shift <= phase; shift++) {
            if (PRECOMPUTES_STAFF_BOUNDS) {
                for (int line = 0; line < 5; line++) {
                    int center = Math.round(staff.top() + shift + line * staff.gap());
                    firstRows[line] = Math.max(flank, center - radius);
                    lastRows[line] = Math.min(height - flank - 1, center + radius);
                }
            }
            int run = 0;
            for (int x = 0; x < width; x++) {
                boolean all = true;
                for (int line = 0; line < 5; line++) {
                    int center;
                    if (!PRECOMPUTES_STAFF_BOUNDS) center = Math.round(staff.top() + shift + line * staff.gap());
                    boolean hit = false;
                    for (int y = PRECOMPUTES_STAFF_BOUNDS ? firstRows[line] : Math.max(flank, center - radius);
                            y <= (PRECOMPUTES_STAFF_BOUNDS ? lastRows[line] : Math.min(height - flank - 1, center + radius));
                            y++) {
                        int value = gray[y * width + x] & 255;
                        if ((gray[(y - flank) * width + x] & 255) >= value + 4
                                && (gray[(y + flank) * width + x] & 255) >= value + 4) {
                            hit = true;
                            break;
                        }
                    }
                    if (!hit) {
                        all = false;
                        break;
                    }
                }
                run = all ? run + 1 : 0;
                if (run >= needed) return true;
            }
        }
        return false;
    }
}
