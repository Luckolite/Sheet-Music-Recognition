// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Preserves the octave and compound-bar rules selected by this build. */
final class MeasureRhythmSourcePolicy {
    private MeasureRhythmSourcePolicy() {}

    static final boolean USE_STRICT_OCTAVE_ADMISSION = false;
    static final boolean CHECK_HAND_CROSSING_COMPOUND_RUN = false;
}
