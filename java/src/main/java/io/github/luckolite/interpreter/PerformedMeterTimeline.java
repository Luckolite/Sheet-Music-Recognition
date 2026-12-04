// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;

/** Builds performed measure spans from proved score boundaries. */
final class PerformedMeterTimeline {
    private PerformedMeterTimeline() {}

    static List<Double> boundarySpans(
            ScoreMeterMap meter, double openingSpan, double closingSpan, int measureCount) {
        if (measureCount < 1
                || measureCount > 1000000
                || !Double.isFinite(openingSpan)
                || !Double.isFinite(closingSpan)
                || openingSpan < 0
                || closingSpan < 0
                || openingSpan > meter.quarterBeatsInMeasure(0)
                || closingSpan > meter.quarterBeatsInMeasure(measureCount - 1)
                || (measureCount == 1
                        && openingSpan > 0
                        && closingSpan > 0
                        && Math.abs(openingSpan - closingSpan) > .001))
            throw new IllegalArgumentException("Invalid boundary span");
        List<Double> spans = new ArrayList<>(measureCount);
        for (int i = 0; i < measureCount; i++) {
            double span = meter.quarterBeatsInMeasure(i);
            if (i == 0 && openingSpan > 0) span = openingSpan;
            if (i == measureCount - 1 && closingSpan > 0) span = closingSpan;
            spans.add(span);
        }
        return spans;
    }
}
