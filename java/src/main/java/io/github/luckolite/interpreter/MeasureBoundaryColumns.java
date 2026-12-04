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
        int minimumGap = minimumMeasureGap(width, gap);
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

    /** A barline can be faint on only one stave of a grand staff. Once the staves are known to
     * align, retain the union of their independently detected boundaries instead of selecting
     * whichever stave happened to produce the larger list. */
    static List<Integer> mergeBoundaries(
            List<Integer> first, List<Integer> second, int width, float gap) {
        int tolerance = Math.max(Math.round(gap * 2.2f), width / 38);
        // Match only across staves, one-to-one. Pooling both lists first allowed two distinct
        // accepted bars from the same stave to merge merely because their spacing was narrow.
        int rows = first.size(), columns = second.size();
        if (rows > 32 || columns > 32)
            return first.size() >= second.size() ? List.copyOf(first) : List.copyOf(second);
        int[][] matches = new int[rows + 1][columns + 1];
        long[][] costs = new long[rows + 1][columns + 1];
        byte[][] steps = new byte[rows + 1][columns + 1];
        for (int i = rows; i >= 0; i--)
            for (int j = columns; j >= 0; j--) {
                if (i == rows && j == columns) continue;
                int best = -1;
                long cost = Long.MAX_VALUE;
                if (i < rows) {
                    best = matches[i + 1][j];
                    cost = costs[i + 1][j];
                    steps[i][j] = 1;
                }
                if (j < columns
                        && (matches[i][j + 1] > best
                                || matches[i][j + 1] == best && costs[i][j + 1] < cost)) {
                    best = matches[i][j + 1];
                    cost = costs[i][j + 1];
                    steps[i][j] = 2;
                }
                if (i < rows && j < columns) {
                    long distance = Math.abs((long) first.get(i) - second.get(j));
                    int paired = matches[i + 1][j + 1] + 1;
                    long pairedCost = costs[i + 1][j + 1] + distance;
                    if (distance <= tolerance
                            && (paired > best || paired == best && pairedCost <= cost)) {
                        best = paired;
                        cost = pairedCost;
                        steps[i][j] = 3;
                    }
                }
                matches[i][j] = best;
                costs[i][j] = cost;
            }
        List<Integer> merged = new ArrayList<>();
        for (int i = 0, j = 0; i < rows || j < columns; ) {
            if (steps[i][j] == 3) {
                merged.add((int) Math.round(((long) first.get(i++) + second.get(j++)) / 2d));
            } else if (steps[i][j] == 1) merged.add(first.get(i++));
            else merged.add(second.get(j++));
        }
        merged.sort(Integer::compare);
        // The per-stave detector already rejects implausibly busy systems. Keep that same safety
        // ceiling after merging rather than allowing two noisy masks to amplify each other.
        if (merged.size() > 32)
            return first.size() >= second.size() ? List.copyOf(first) : List.copyOf(second);
        return List.copyOf(merged);
    }

    static boolean aligned(
            List<Integer> first, List<Integer> second, int width, float gap) {
        int smaller = Math.min(first.size(), second.size());
        if (smaller < 2 || Math.abs(first.size() - second.size()) > 1) return false;
        int tolerance = Math.max(Math.round(gap * 2.2f), width / 38);
        int matches = 0;
        for (int value : first) {
            for (int other : second)
                if (Math.abs(value - other) <= tolerance) {
                    matches++;
                    break;
                }
        }
        return matches >= Math.ceil(smaller * 0.72f);
    }

    static int minimumMeasureGap(int width, float gap) {
        return Math.max(Math.round(gap * 2.5f), width / 55);
    }
}
