// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** Blanks a dark surround only when all four edges of a nearly front-on bright sheet are visible. */
final class CameraPaperBoundary {
    private static final int GRID = 128;
    private static final int LAST = GRID - 1;
    private static final int FIRST_SAMPLE = 35;
    private static final int SAMPLE_COUNT = 29;
    private static final int PEAKS = 3;
    private static final int MAX_DEPTH = 35;
    private static final double MAX_SLOPE = .115;
    private static final double MARGIN = 2.25;
    private static final double POSITION_TOLERANCE = .003;
    private static final double STAFF_BAND_HEIGHT = .025;

    private final Edge[] edges;

    private CameraPaperBoundary(Edge[] edges) {
        this.edges = edges;
    }

    static CameraPaperBoundary detect(byte[] gray, int width, int height) {
        if (width < 512 || height < 512 || gray.length != (long) width * height) return null;
        int[][] grid = sample(gray, width, height);
        Edge[] edges = new Edge[4];
        for (int side = 0; side < 4; side++) {
            edges[side] = findEdge(grid, side);
            if (edges[side] == null || Math.abs(edges[side].slope()) > MAX_SLOPE
                    || edges[side].at(0) < -1 || edges[side].at(LAST) < -1
                    || edges[side].at(0) > MAX_DEPTH || edges[side].at(LAST) > MAX_DEPTH)
                return null;
        }
        if (edges[0].at(64) + edges[1].at(64) > 48 || edges[2].at(64) + edges[3].at(64) > 48)
            return null;
        return new CameraPaperBoundary(edges);
    }

    boolean hasExteriorNotes(ScorePageInterpretation page) {
        int exterior = outsideCount(page);
        return exterior >= 8 && exterior * 10 >= page.notes().size();
    }

    interface Recovery {
        ScorePageInterpretation score();
    }

    @FunctionalInterface
    interface RecoveryDecoder<T, E extends Exception> {
        T decode(MaskedRasters rasters) throws E;
    }

    record MaskedRasters(byte[] labels, byte[] gray, byte[] companion) {}

    /** Runs the retry for a caller that has already confirmed exterior notes. */
    <T extends Recovery, E extends Exception> T retry(
            ScorePageInterpretation original,
            byte[] labels, byte[] gray, byte[] companion, int width, int height,
            RecoveryDecoder<T, E> decoder) throws E {
        byte[] cleanLabels = labels.clone();
        byte[] cleanGray = gray.clone();
        byte[] cleanCompanion = companion == gray ? cleanGray :
                companion == null ? null : companion.clone();
        maskOutside(cleanLabels, cleanGray, cleanCompanion == cleanGray ? null : cleanCompanion,
                width, height);
        try {
            T recovered = decoder.decode(new MaskedRasters(cleanLabels, cleanGray, cleanCompanion));
            return recovered != null && preservesInterior(original, recovered.score()) ? recovered : null;
        } catch (IllegalArgumentException unusableGeometry) {
            return null;
        }
    }

    boolean preservesInterior(ScorePageInterpretation baseline, ScorePageInterpretation candidate) {
        // Reject no-op retries and retries that merely traded exterior notes for interior losses.
        if (outsideCount(candidate) * 4 > outsideCount(baseline)) return false;
        List<Center> before = interiorCenters(baseline);
        List<Center> after = interiorCenters(candidate);
        before.sort(Comparator.comparingDouble(Center::y));
        boolean[] used = new boolean[before.size()];
        int retained = 0;
        for (Center next : after) {
            int closest = -1;
            double bestDistance = POSITION_TOLERANCE * POSITION_TOLERANCE;
            for (int i = firstNearbyCenter(before, next.y()); i < before.size(); i++) {
                Center source = before.get(i);
                double y = source.y() - next.y();
                if (y > POSITION_TOLERANCE) break;
                if (used[i]) continue;
                double x = source.x() - next.x();
                double distance = x * x + y * y;
                if (distance < bestDistance) {
                    closest = i;
                    bestDistance = distance;
                }
            }
            if (closest >= 0) {
                used[closest] = true;
                retained++;
            }
        }
        return !before.isEmpty() && retained * 10 >= before.size() * 7
                && retained * 20 >= after.size() * 19 && retainsPopulatedBands(before, used);
    }

    private static int firstNearbyCenter(List<Center> sorted, double y) {
        int lo = 0, hi = sorted.size();
        while (lo < hi) {
            int mid = lo + (hi - lo) / 2;
            if (sorted.get(mid).y() - y < -POSITION_TOLERANCE) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    private static boolean retainsPopulatedBands(List<Center> before, boolean[] used) {
        int end = 0, matched = 0;
        for (int start = 0; start < before.size(); start++) {
            double limit = before.get(start).y() + STAFF_BAND_HEIGHT;
            while (end < before.size() && before.get(end).y() <= limit) {
                if (used[end]) matched++;
                end++;
            }
            int notes = end - start;
            // Coarse vertical coverage catches a missing staff even when global counts look safe.
            if (notes >= 8 && matched * 3 < notes) return false;
            if (used[start]) matched--;
        }
        return true;
    }

    private int outsideCount(ScorePageInterpretation page) {
        int count = 0;
        for (ScoreNoteEvent note : page.notes()) {
            if (isOutside(center(page, note))) count++;
        }
        return count;
    }

    private List<Center> interiorCenters(ScorePageInterpretation page) {
        var inside = new ArrayList<Center>();
        for (ScoreNoteEvent note : page.notes()) {
            Center center = center(page, note);
            if (!isOutside(center)) inside.add(center);
        }
        return inside;
    }

    private record Center(double x, double y) {}

    private static Center center(ScorePageInterpretation page, ScoreNoteEvent note) {
        var measure = page.measures().get(note.measureIndex());
        return new Center(measure.left() + (measure.right() - measure.left()) * note.positionInMeasure(),
                note.pageY());
    }

    private boolean isOutside(Center center) {
        return outside(center.x() * GRID - .5, center.y() * GRID - .5);
    }

    void maskOutside(byte[] labels, byte[] gray, byte[] corrected, int width, int height) {
        for (int y = 0; y < height; y++) {
            double gridY = gridCoordinate(y, height);
            int left = 0;
            int right = width - 1;
            while (left <= right && outside(gridCoordinate(left, width), gridY)) left++;
            while (right >= left && outside(gridCoordinate(right, width), gridY)) right--;
            int offset = y * width;
            whiten(labels, gray, corrected, offset, offset + left);
            whiten(labels, gray, corrected, offset + right + 1, offset + width);
        }
    }

    private boolean outside(double x, double y) {
        return y + MARGIN < edges[0].at(x)
                || LAST - y + MARGIN < edges[1].at(x)
                || x + MARGIN < edges[2].at(y)
                || LAST - x + MARGIN < edges[3].at(y);
    }

    private static void whiten(byte[] labels, byte[] gray, byte[] corrected, int start, int end) {
        Arrays.fill(labels, start, end, (byte) 0);
        Arrays.fill(gray, start, end, (byte) 255);
        if (corrected != null) Arrays.fill(corrected, start, end, (byte) 255);
    }

    private static double gridCoordinate(int position, int length) {
        return (position + .5) * GRID / length - .5;
    }

    private static int[][] sample(byte[] gray, int width, int height) {
        int[][] grid = new int[GRID][GRID];
        int[] columns = new int[GRID * 4];
        int[] rows = new int[GRID * 4];
        for (int sample = 0; sample < columns.length; sample++) {
            columns[sample] = (int) ((2L * sample + 1) * width / (2 * columns.length));
            rows[sample] = (int) ((2L * sample + 1) * height / (2 * rows.length));
        }
        for (int y = 0; y < GRID; y++) {
            for (int x = 0; x < GRID; x++) {
                int sum = 0;
                for (int dy = 0; dy < 4; dy++) {
                    int row = rows[4 * y + dy] * width;
                    for (int dx = 0; dx < 4; dx++) sum += gray[row + columns[4 * x + dx]] & 255;
                }
                grid[y][x] = (sum + 8) / 16;
            }
        }
        return grid;
    }

    private record Edge(double slope, double intercept) {
        double at(double coordinate) {
            return slope * coordinate + intercept;
        }
    }

    // Trace the three strongest separated dark-to-light transitions at each cross-section.
    private static Edge findEdge(int[][] grid, int side) {
        int[][] depths = new int[SAMPLE_COUNT][PEAKS];
        int[][] strengths = new int[SAMPLE_COUNT][PEAKS];
        int[] contrast = new int[MAX_DEPTH + 1];
        int[] window = new int[5];
        for (int i = 0; i < SAMPLE_COUNT; i++) {
            int along = FIRST_SAMPLE + 2 * i;
            for (int depth = 2; depth <= MAX_DEPTH; depth++) {
                int dark = median(grid, side, along, Math.max(0, depth - 5), depth - 1, window);
                int light = median(grid, side, along, depth + 1, depth + 6, window);
                int edgeStep = gridPixel(grid, side, along, depth + 1)
                        - gridPixel(grid, side, along, depth - 1);
                // The wider windows prove a bright interior and dark surround. Local slope
                // locates the transition within that plateau instead of choosing the deepest cell.
                contrast[depth] = light >= 135 && light - dark >= 19 && edgeStep > 6
                        ? Math.min(64, light - dark) + edgeStep : 0;
            }
            for (int peak = 0; peak < PEAKS; peak++) {
                int best = 0;
                for (int depth = 2; depth <= MAX_DEPTH; depth++)
                    if (contrast[depth] >= contrast[best]) best = depth;
                if (contrast[best] == 0) break;
                depths[i][peak] = best;
                strengths[i][peak] = contrast[best];
                Arrays.fill(contrast, Math.max(2, best - 3), Math.min(MAX_DEPTH + 1, best + 4), 0);
            }
        }
        return fitEdge(depths, strengths);
    }

    private static int median(int[][] grid, int side, int along, int first, int last, int[] window) {
        for (int depth = first; depth < last; depth++) {
            window[depth - first] = gridPixel(grid, side, along, depth);
        }
        int count = last - first;
        Arrays.sort(window, 0, count);
        return (window[(count - 1) / 2] + window[count / 2]) / 2;
    }

    private static int gridPixel(int[][] grid, int side, int along, int depth) {
        return switch (side) {
            case 0 -> grid[depth][along];
            case 1 -> grid[LAST - depth][along];
            case 2 -> grid[along][depth];
            default -> grid[along][LAST - depth];
        };
    }

    private static Edge fitEdge(int[][] depths, int[][] strengths) {
        int bestSupport = 0;
        int bestStrength = 0;
        Edge result = null;
        for (int first = 0; first < SAMPLE_COUNT; first++) {
            for (int last = first + 11; last < SAMPLE_COUNT; last++) {
                for (int a : depths[first]) {
                    if (a == 0) continue;
                    for (int b : depths[last]) {
                        if (b == 0) continue;
                        // Fit without preferring frontal lines. A strongly angled winner is rejected.
                        double slope = (b - a) / (2.0 * (last - first));
                        if (Math.abs(slope) > .45) continue;
                        double intercept = a - slope * (FIRST_SAMPLE + 2 * first);
                        int support = 0, strength = 0, start = -1, end = -1;
                        double x = 0, y = 0, xx = 0, xy = 0;
                        for (int i = 0; i < SAMPLE_COUNT; i++) {
                            int along = FIRST_SAMPLE + 2 * i;
                            double predicted = slope * along + intercept;
                            int p = 0;
                            while (p < PEAKS && depths[i][p] > 0 && Math.abs(depths[i][p] - predicted) > 2)
                                p++;
                            if (p == PEAKS || depths[i][p] == 0) continue;
                            if (start < 0) start = along;
                            end = along;
                            int depth = depths[i][p];
                            support++;
                            strength += Math.min(strengths[i][p], 96);
                            x += along;
                            y += depth;
                            xx += along * along;
                            xy += along * depth;
                        }
                        if (support < 19 || end - start < 44 || support < bestSupport
                                || (support == bestSupport && strength <= bestStrength))
                            continue;
                        bestSupport = support;
                        bestStrength = strength;
                        double fittedSlope = (support * xy - x * y) / (support * xx - x * x);
                        result = new Edge(fittedSlope, (y - fittedSlope * x) / support);
                    }
                }
            }
        }
        return result;
    }
}
