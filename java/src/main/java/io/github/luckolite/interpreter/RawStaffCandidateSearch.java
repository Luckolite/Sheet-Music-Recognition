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
}
