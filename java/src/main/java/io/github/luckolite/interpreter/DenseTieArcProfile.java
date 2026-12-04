// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Flat tie profile sampled at original raster columns. */
final class DenseTieArcProfile {
    private DenseTieArcProfile() {}

    private static final class FlatProfilePrefix {
        static final int INTERVALS = 512;
        static final double[] KNOTS = knots();

        private static double[] knots() {
            double[] result = new double[INTERVALS - 1];
            for (int i = 0; i < result.length; i++) {
                result[i] = flatProfileX((i + 1) / (double) INTERVALS);
            }
            return result;
        }
    }

    private static double flatProfileX(double u) {
        double v = 1 - u;
        return 3 * .05 * v * v * u + 3 * .95 * v * u * u + u * u * u;
    }

    static float flatProfile(float t) {
        double low, high;
        if (DenseTieArcContinuity.SPARSE_FRONTIERS) {
            // The first nine bisections land on this dyadic grid. A tie
            // chooses the lower interval, as in the original bisection.
            if (Float.isNaN(t)) t = Float.NEGATIVE_INFINITY;
            int index = java.util.Arrays.binarySearch(FlatProfilePrefix.KNOTS, (double) t);
            int interval = index < 0 ? -index - 1 : index;
            low = interval / (double) FlatProfilePrefix.INTERVALS;
            high = low + 1d / FlatProfilePrefix.INTERVALS;
        } else {
            low = 0;
            high = 1;
        }
        for (int step = 0; step < (DenseTieArcContinuity.SPARSE_FRONTIERS ? 7 : 16); step++) {
            double u = (low + high) * .5;
            if (DenseTieArcContinuity.SPARSE_FRONTIERS) {
                if (flatProfileX(u) < t) low = u;
                else high = u;
            } else {
                double v = 1 - u;
                double x = 3 * .05 * v * v * u + 3 * .95 * v * u * u + u * u * u;
                if (x < t) low = u;
                else high = u;
            }
        }
        double u = (low + high) * .5;
        return (float) (4 * u * (1 - u));
    }
}
