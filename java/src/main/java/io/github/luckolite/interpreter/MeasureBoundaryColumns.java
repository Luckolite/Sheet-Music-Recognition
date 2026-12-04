// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/** Builds measure cuts from validated and independently corroborated staff columns. */
final class MeasureBoundaryColumns {
    private MeasureBoundaryColumns() {}

    static List<Integer> measureBoundaries(
            BitSet columns, int width, int[] seedRows, float gap, int left, int right,
            float slope, StaffPitchTrack track, PrintedQuarterRestBoundary restBoundaries) {
        List<Integer> boundaries = new ArrayList<>();
        boundaries.add(left);
        int minimumGap = Math.max(Math.round(gap * 2.5f), width / 55);
        // Clip each run before taking its midpoint, including a run crossing a shortened right edge.
        int next = columns.nextSetBit(0);
        while (next >= 0 && next < right - left) {
            int end = Math.min(right - left - 1, columns.nextClearBit(next) - 1);
            int runStart = left + 1 + next, runEnd = left + 1 + end;
            int candidate = (runStart + runEnd) / 2;
            next = columns.nextSetBit(end + 1);
            if (candidate - boundaries.get(boundaries.size() - 1) < minimumGap) continue;
            if (right - candidate < minimumGap) continue;
            if (restBoundaries != null) {
                float[] local = track == null ? null : track.at(candidate);
                float shift = slope * (candidate - width / 2f);
                float localGap = local == null ? gap : local[1];
                float localBottom = local == null ? seedRows[4] + shift : local[0];
                float localTop = local == null ? seedRows[0] + shift : localBottom - localGap * 4;
                if (restBoundaries.owns(candidate, localTop, localBottom, localGap)) continue;
            }
            boundaries.add(candidate);
        }
        boundaries.add(right);
        // With no internal barline, the semantic staff extent is still one trustworthy measure;
        // unlike the retired detector, this never invents evenly spaced subdivisions.
        return boundaries.size() > 32 ? List.of() : List.copyOf(boundaries);
    }

    /** Merge only inner bars independently agreed by two printed five-rule frames. */
    static List<Integer> corroboratedInnerBars(
            List<Integer> original, List<Integer> raw, List<Integer> tracked, float gap) {
        if (original.size() < 3
                || raw.size() < 3
                || tracked.size() < 3
                || gap < 3
                || !Float.isFinite(gap)) return original;
        List<Integer> merged = new ArrayList<>(original);
        int left = original.get(0), right = original.get(original.size() - 1);
        for (int i = 1; i < tracked.size() - 1; i++) {
            int x = tracked.get(i);
            if (x - left < gap * 2.5f || right - x < gap * 2.5f) continue;
            boolean second = false, near = false;
            for (int j = 1; j < raw.size() - 1; j++)
                if (Math.abs(raw.get(j) - x) < gap * .5f) second = true;
            for (int old : merged) if (Math.abs(old - x) < gap * 2.5f) near = true;
            if (second && !near) merged.add(x);
        }
        merged.sort(Integer::compareTo);
        return merged.size() <= 32 ? List.copyOf(merged) : original;
    }
}
