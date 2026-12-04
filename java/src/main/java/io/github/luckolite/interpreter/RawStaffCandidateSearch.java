// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.RawStaffLineDetector.Candidate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Unbudgeted search for evenly spaced five-line groups. */
final class RawStaffCandidateSearch {
    private RawStaffCandidateSearch() {}

    /** Searches sorted projection peaks and retains the original endpoint and tie order. */
    static List<Candidate> unbudgetedStaffCandidates(
            List<Integer> peaks, int[] strength, int minimumStrength, int height) {
        var result = new ArrayList<Candidate>();
        int peakCount = peaks.size();
        if (peakCount < 5) return result;
        int[] peakRows = new int[peakCount];
        for (int i = 0; i < peakCount; i++) peakRows[i] = peaks.get(i);
        int[] rows = new int[5], rangeStarts = new int[3];
        float maximumGap = Math.max(40f, height * .035f);
        float minimumScore = minimumStrength * 4.5f;
        for (int first = 0; first + 4 < peakCount; first++) {
            int top = peakRows[first], topStrength = strength[top];
            rows[0] = top;
            Arrays.fill(rangeStarts, first + 1);
            for (int last = first + 4; last < peakCount; last++) {
                int bottom = peakRows[last];
                float gap = (bottom - top) / 4f;
                if (gap < 2.5f) continue;
                if (gap > maximumGap) break;
                float tolerance = Math.max(2f, gap * .24f);
                float error = 0f;
                int totalStrength = topStrength + strength[bottom];
                int previousIndex = first;
                for (int line = 1; line < 4; line++) {
                    float expected = top + line * gap;
                    int cursor = rangeStarts[line - 1];
                    // Reuse the lower bound, correcting for float rounding.
                    while (cursor > first + 1 && expected - peakRows[cursor - 1] <= tolerance)
                        cursor--;
                    while (cursor < last && expected - peakRows[cursor] > tolerance)
                        cursor++;
                    rangeStarts[line - 1] = cursor;
                    int bestIndex = -1, bestRow = -1;
                    float bestDistance = Float.MAX_VALUE;
                    for (int index = Math.max(previousIndex + 1, cursor); index < last; index++) {
                        int row = peakRows[index];
                        float distance = Math.abs(row - expected);
                        if (row > expected && (distance > tolerance || distance > bestDistance)) break;
                        if (distance > tolerance) continue;
                        if (distance < bestDistance
                                || (distance == bestDistance && bestIndex >= 0
                                        && strength[row] > strength[bestRow])) {
                            bestIndex = index;
                            bestRow = row;
                            bestDistance = distance;
                            // Distinct rows below the float precision boundary cannot tie at zero.
                            if (distance == 0f && row < (1 << 24) - 1) break;
                        }
                    }
                    if (bestIndex < 0 || last - bestIndex < 4 - line) break;
                    rows[line] = bestRow;
                    totalStrength += strength[bestRow];
                    previousIndex = bestIndex;
                    error += Math.max(0f, bestDistance - .5f);
                    if (line == 3) {
                        float score = totalStrength - error * minimumStrength * .75f;
                        if (score >= minimumScore) {
                            rows[4] = bottom;
                            result.add(new Candidate(rows.clone(), gap, score));
                        }
                    }
                }
            }
        }
        return result;
    }

    static List<Integer> localPeaks(int[] strength, int minimumStrength) {
        return localPeaks(strength, minimumStrength, null);
    }

    static List<Integer> localPeaks(
            int[] strength, int minimumStrength, FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        List<Integer> raw =
                (quarterBudget == null || quarterBudget.allocate(1, 256)
                        ? new ArrayList<>()
                        : null);
        if (StaffRasterSourcePolicy.PREPAY_LOCAL_PEAKS) {
            {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                for (int row = 0; row < strength.length; row++) {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                    int rowStrength = strength[row];
                    if (rowStrength < minimumStrength) continue;
                    int first = Math.max(0, row - 2), last = Math.min(strength.length - 1, row + 2);
                    boolean peak;
                    if (quarterBudget == null || quarterBudget.tryPrepayLocal(2L + last - first)) {
                        peak = prominentPeak(strength, row, first, last, rowStrength);
                    } else {
                        boolean maximum = true, prominent = false;
                        FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        for (int check = first; check <= last; check++) {
                            FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                            int neighbor = strength[check];
                            if (neighbor > rowStrength) maximum = false;
                            if (neighbor < rowStrength) prominent = true;
                        }
                        peak = maximum && prominent;
                    }

                    if (peak) {
                        if (quarterBudget == null) mergePeak(raw, row, strength, null);
                        else FaintQuarterRestInk.add(
                                quarterBudget, raw, FaintQuarterRestInk.boxInt(quarterBudget, row));
                    }
                }
            }

            if (quarterBudget == null) return raw;
        } else {
            {if(quarterBudget!=null)FaintQuarterRestInk.charge(quarterBudget,1,0);
    for (int row = 0; row < strength.length; row++) {if(quarterBudget!=null)FaintQuarterRestInk.charge(quarterBudget,1,0);

                if (strength[row] < minimumStrength) continue;
                boolean maximum = true, prominent = false;
                {if(quarterBudget!=null)FaintQuarterRestInk.charge(quarterBudget,1,0);
    for (int check = Math.max(0, row - 2);
                        check <= Math.min(strength.length - 1, row + 2);
                        check++) {if(quarterBudget!=null)FaintQuarterRestInk.charge(quarterBudget,1,0);

                    if (strength[check] > strength[row]) maximum = false;
                    if (strength[check] < strength[row]) prominent = true;
                }}

                if (maximum && prominent) FaintQuarterRestInk.add(quarterBudget, raw, FaintQuarterRestInk.boxInt(quarterBudget,row));
            }}
        }
        // A thick or antialiased staff line may have two equally dark center rows. Keep only its
        // strongest center before looking for the five-line periodic pattern.
        List<Integer> merged =
                (quarterBudget == null || quarterBudget.allocate(1, 256)
                        ? new ArrayList<>()
                        : null);
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 64);
            for (int row : raw) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                if (StaffRasterSourcePolicy.PREPAY_LOCAL_PEAKS) {
                    mergePeak(merged, row, strength, quarterBudget);
                } else {
                    if (merged.isEmpty() || row - merged.get(merged.size() - 1) > 3) {
                        FaintQuarterRestInk.add(quarterBudget, merged, FaintQuarterRestInk.boxInt(quarterBudget,row));
                    } else {
                        int prior = merged.get(merged.size() - 1);
                        if (strength[row] > strength[prior]) FaintQuarterRestInk.set(quarterBudget, merged, merged.size() - 1, FaintQuarterRestInk.boxInt(quarterBudget,row));
                    }
                }
            }
        }

        return merged;
    }

    private static boolean prominentPeak(int[] strength, int row, int first, int last,
            int rowStrength) {
        if (row - first == 2 && last - row == 2) {
            int before = strength[first], previous = strength[row - 1];
            int next = strength[row + 1], after = strength[last];
            int maximum = Math.max(Math.max(before, previous), Math.max(next, after));
            return maximum <= rowStrength
                    && (before < rowStrength || previous < rowStrength
                            || next < rowStrength || after < rowStrength);
        }
        boolean prominent = false;
        for (int check = first; check <= last; check++) {
            int neighbor = strength[check];
            if (neighbor > rowStrength) return false;
            if (neighbor < rowStrength) prominent = true;
        }
        return prominent;
    }

    private static void mergePeak(
            List<Integer> peaks, int row, int[] strength, FaintQuarterRestInk.Budget budget) {
        int last = peaks.size() - 1;
        int previous = last < 0 ? -1 : peaks.get(last);
        if (last < 0 || row - previous > 3) {
            FaintQuarterRestInk.add(budget, peaks, FaintQuarterRestInk.boxInt(budget, row));
        } else if (strength[row] > strength[previous]) {
            FaintQuarterRestInk.set(budget, peaks, last, FaintQuarterRestInk.boxInt(budget, row));
        }
    }
}
