// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.PrintedSlurContours.Bow;
import io.github.luckolite.interpreter.PrintedSlurContours.RawBand;
import io.github.luckolite.interpreter.PrintedSlurContours.RawColumn;
import io.github.luckolite.interpreter.PrintedSlurContours.Rejection;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Raster run geometry and curve fitting shared by both printed contour searches. */
final class PrintedContourGeometry {
    private PrintedContourGeometry() {}

    record Run(
            int x,
            float y,
            float rectified,
            float gap,
            float upper,
            float lower,
            List<RawBand> members) {}

    @FunctionalInterface
    interface StaffRuleWitness {
        boolean follows(int x, int y, int rule);
    }

    static List<RawColumn> rawColumns(byte[] gray, int width, List<Run> runs) {
        if (runs == null) throw new IllegalStateException("Missing selected contour identity");
        var columns = new ArrayList<RawColumn>();
        for (var run : runs) {
            int first = run.members().get(0).first(),
                    last = run.members().get(run.members().size() - 1).last();
            var profile = new ArrayList<Integer>();
            for (int y = first; y <= last; y++) profile.add(gray[y * width + run.x()] & 255);
            columns.add(new RawColumn(run.x(), first, profile, run.members()));
        }
        return List.copyOf(columns);
    }

    static List<RawBand> appendRaw(List<RawBand> old, int first, int last) {
        var result = new ArrayList<RawBand>(old);
        result.add(new RawBand(first, last));
        return List.copyOf(result);
    }

    static boolean thinAcross(
            byte[] gray, int width, int height, int x, int y, int maximum) {
        if (y < 0 || y >= height) return false;
        int left = x, right = x;
        while (left > Math.max(0, x - maximum) && (gray[y * width + left - 1] & 255) <= 205) left--;
        while (right < Math.min(width - 1, x + maximum)
                && (gray[y * width + right + 1] & 255) <= 205) right++;
        return right - left + 1 <= maximum;
    }

    static boolean link(
            int id,
            List<Integer> earlier,
            List<Run> runs,
            int[] parents,
            int dx,
            int height,
            float[] bottoms,
            float[] gaps,
            StaffRuleWitness ruleWitness) {
        Run current = runs.get(id);
        boolean connected = false;
        for (int other : earlier) {
            Run previous = runs.get(other);
            float separation =
                    Math.max(
                            0,
                            Math.max(
                                    current.upper() - previous.lower(),
                                    previous.upper() - current.lower()));
            float maximum = dx == 1 ? .38f : .45f;
            boolean connects = Math.abs(current.rectified() - previous.rectified()) <= maximum;
            // Projection centres can jump where one stroke is split by a real staff rail.
            // Away from such an occlusion, ribbon edges cannot merge a nearby numeral.
            if (!connects && separation <= maximum) {
                int x = (current.x() + previous.x()) / 2;
                for (int rule = 0; rule < 5 && !connects; rule++) {
                    if ((current.rectified() + rule) * (previous.rectified() + rule) >= 0) continue;
                    int y = Math.round(bottoms[x] - rule * gaps[x]);
                    connects = y >= 0 && y < height && ruleWitness.follows(x, y, rule);
                }
            }
            if (connects) {
                parents[root(id, parents)] = root(other, parents);
                connected = true;
            }
        }
        return connected;
    }

    static boolean bridgeRule(
            int id,
            List<Integer> earlier,
            List<Run> runs,
            int[] parents,
            byte[] gray,
            byte[] labels,
            int width,
            StaffPitchTrack track) {
        Run b = runs.get(id);
        for (int other : earlier) {
            Run a = runs.get(other);
            int distance = b.x() - a.x();
            if (distance < 3
                    || distance > 6
                    || Math.abs(b.rectified() - a.rectified()) > .25f * distance) continue;
            for (int rule = 0; rule < 5; rule++) {
                if ((a.rectified() + rule) * (b.rectified() + rule) >= 0) continue;
                boolean supported = true;
                for (int step = 1; step < distance && supported; step++) {
                    int x = a.x() + step;
                    float[] staff = track.at(x);
                    float relative =
                            a.rectified() + (b.rectified() - a.rectified()) * step / distance;
                    float y = staff[0] + relative * staff[1];
                    if (Math.abs(y - (staff[0] - rule * staff[1])) > Math.max(2, staff[1] * .3f)) {
                        supported = false;
                        break;
                    }
                    boolean ink = false;
                    for (int dy = -1; dy <= 1; dy++) {
                        int row = Math.round(y) + dy, at = row * width + x;
                        if (row < 0 || at >= gray.length) continue;
                        if (labels != null
                                && (labels[at] == OmrMeasurePostProcessor.NOTEHEAD
                                        || labels[at] == OmrMeasurePostProcessor.CLEF_OR_KEY))
                            continue;
                        if ((gray[at] & 255) <= 205) ink = true;
                    }
                    supported = ink;
                }
                if (supported) {
                    parents[root(id, parents)] = root(other, parents);
                    return true;
                }
            }
        }
        return false;
    }

    static int root(int id, int[] parents) {
        while (parents[id] != id) {
            parents[id] = parents[parents[id]];
            id = parents[id];
        }
        return id;
    }

    static Bow reject(List<Run> component, String reason, Consumer<Rejection> audit) {
        if (audit == null || component.isEmpty()) return null;
        int left = component.get(0).x(), right = component.get(component.size() - 1).x();
        if (right - left < component.get(0).gap() * 1.6f) return null;
        float top = Float.POSITIVE_INFINITY, bottom = Float.NEGATIVE_INFINITY;
        for (var run : component) {
            top = Math.min(top, run.y());
            bottom = Math.max(bottom, run.y());
        }
        audit.accept(new Rejection(left, top, right, bottom, reason));
        return null;
    }

    static double localSlope(List<Run> runs, double left, double span, boolean first) {
        double n = 0, x = 0, y = 0, xx = 0, xy = 0;
        for (var run : runs) {
            double t = 2.0 * (run.x() - left) / span - 1;
            if (first ? t > -.4 : t < .4) continue;
            n++;
            x += t;
            y += run.rectified();
            xx += t * t;
            xy += t * run.rectified();
        }
        double denominator = n * xx - x * x;
        return n < 3 || denominator <= 1e-8 ? Double.NaN : (n * xy - x * y) / denominator;
    }

    static void accumulate(double[][] matrix, double[] basis, double value) {
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) matrix[row][col] += basis[row] * basis[col];
            matrix[row][3] += basis[row] * value;
        }
    }

    static double[] solve(double[][] matrix) {
        for (int col = 0; col < 3; col++) {
            int pivot = col;
            for (int row = col + 1; row < 3; row++)
                if (Math.abs(matrix[row][col]) > Math.abs(matrix[pivot][col])) pivot = row;
            if (Math.abs(matrix[pivot][col]) < 1e-8) return null;
            double[] swap = matrix[col];
            matrix[col] = matrix[pivot];
            matrix[pivot] = swap;
            double divisor = matrix[col][col];
            for (int k = col; k < 4; k++) matrix[col][k] /= divisor;
            for (int row = 0; row < 3; row++)
                if (row != col) {
                    double factor = matrix[row][col];
                    for (int k = col; k < 4; k++) matrix[row][k] -= factor * matrix[col][k];
                }
        }
        return new double[] {matrix[0][3], matrix[1][3], matrix[2][3]};
    }
}
