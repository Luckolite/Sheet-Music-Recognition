// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;

/** Normalized page geometry and optional proved short-cadence length. */
public record MeasureRegion(float left, float right, float top, float bottom, int cadenceQuarterBeats) {
    static final int MAX_CADENCE_QUARTER_BEATS = 3;

    public MeasureRegion(float left, float right, float top, float bottom) {
        this(left, right, top, bottom, 0);
    }

    public MeasureRegion {
        if (cadenceQuarterBeats < 0 || cadenceQuarterBeats > MAX_CADENCE_QUARTER_BEATS)
            throw new IllegalArgumentException("Invalid printed cadence duration");
    }

    /** Joins disjoint original neighbor pairs and preserves the input list when none match. */
    static List<MeasureRegion> joinAdjacentPairs(
            List<MeasureRegion> measures, BiPredicate<MeasureRegion, MeasureRegion> matches) {
        List<MeasureRegion> result = null;
        for (int i = 0; i < measures.size(); i++) {
            var left = measures.get(i);
            if (i + 1 < measures.size()) {
                var right = measures.get(i + 1);
                if (matches.test(left, right)) {
                    if (result == null) result = new ArrayList<>(measures.subList(0, i));
                    result.add(new MeasureRegion(left.left(), right.right(),
                            Math.min(left.top(), right.top()), Math.max(left.bottom(), right.bottom())));
                    i++;
                    continue;
                }
            }
            if (result != null) result.add(left);
        }
        return result == null ? measures : List.copyOf(result);
    }
}
