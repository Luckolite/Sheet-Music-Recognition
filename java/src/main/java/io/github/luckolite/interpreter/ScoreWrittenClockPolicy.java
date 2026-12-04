// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.ScoreNoteTiming.RhythmGroup;
import java.util.List;

/** Preserves each build’s existing written clock and stream paths. */
final class ScoreWrittenClockPolicy {
    private ScoreWrittenClockPolicy() {}

    static final boolean KEEP_ANDROID_CLOCK_REPAIRS = false;
    static final boolean COLLECT_MUTABLE_TIMING_LISTS = false;

    static double[] mixedRailTripletDurations(List<RhythmGroup> groups, double[] raw, double beats) {
        return null;
    }
}
