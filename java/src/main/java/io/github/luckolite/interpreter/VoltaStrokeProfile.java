// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;

/** Fits the roof of a connected volta stroke and locates its narrow downward hooks. */
final class VoltaStrokeProfile {
    int[] roof = new int[0];
    int[] floor = new int[0];
    int[] count = new int[0];
    private double slope;
    private double intercept;
    private int[] hooks;
    private int hookCount;

    void prepare(int width, int height) {
        if (roof.length < width) {
            roof = new int[width];
            floor = new int[width];
            count = new int[width];
        } else {
            Arrays.fill(floor, 0, width, 0);
            Arrays.fill(count, 0, width, 0);
        }
        Arrays.fill(roof, 0, width, height);
    }

    boolean fit(int width, int height, float gap, float thinLimit, float hookWidthLimit) {
        hookCount = 0;
        int margin = Math.round(gap), n = 0;
        int limit = width - margin;
        double sx = 0, sy = 0, sxx = 0, sxy = 0;
        for (int x = margin; x < limit; x++) {
            if (roof[x] >= height) continue;
            n++;
            sx += x;
            sy += roof[x];
            sxx += (double) x * x;
            sxy += (double) x * roof[x];
        }
        if (n < (width - 2 * margin) * .97 || n < 3) return false;
        double denominator = n * sxx - sx * sx;
        if (denominator <= 0) return false;
        slope = (n * sxy - sx * sy) / denominator;
        intercept = (sy - slope * sx) / n;
        if (Math.abs(slope) > .12) return false;
        int straight = 0, thin = 0;
        for (int x = margin; x < limit; x++) {
            if (roof[x] >= height) continue;
            if (Math.abs(roof[x] - (slope * x + intercept)) <= gap * .15) straight++;
            if (floor[x] - roof[x] + 1 <= thinLimit) thin++;
        }
        if (straight < n * .98 || thin < n * .95) return false;
        for (int x = 0; x < width; x++) {
            int depth = floor[x] - (int) Math.round(slope * x + intercept);
            if (depth < gap || count[x] < depth * .85) continue;
            int begin = x, deepest = depth;
            while (x + 1 < width) {
                int nextDepth = floor[x + 1] - (int) Math.round(slope * (x + 1) + intercept);
                if (nextDepth < gap || count[x + 1] < nextDepth * .85) break;
                deepest = Math.max(deepest, nextDepth);
                x++;
            }
            if (x - begin + 1 <= hookWidthLimit) {
                int index = hookCount * 2;
                if (hooks == null) hooks = new int[8];
                if (index == hooks.length) hooks = Arrays.copyOf(hooks, index * 2);
                hooks[index] = begin;
                hooks[index + 1] = deepest;
                hookCount++;
            }
        }
        return true;
    }

    double slope() {
        return slope;
    }

    double intercept() {
        return intercept;
    }

    int hookCount() {
        return hookCount;
    }

    int hookColumn(int index) {
        return hooks[index * 2];
    }

    int hookDepth(int index) {
        return hooks[index * 2 + 1];
    }
}
