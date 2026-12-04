// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Recognition and geometry-cache behavior selected for this build. */
final class MultiRestSourcePolicy {
    private MultiRestSourcePolicy() {}

    static final boolean REUSE_PAGE_GEOMETRY = false;
    static final boolean ALLOW_COMPOUND_NINE = false;
    static final boolean REQUIRE_COUNT_INK = true;
    static final boolean EXCLUDE_TERMINAL_HARMONIC = true;

    static boolean terminalHarmonicQuarter(byte[] gray, int width, int height,
            MeasureRegion prior, MeasureRegion region, float center) {
        return TerminalCompoundHarmonicQuarter.prove(gray, width, height, prior, region, center) != null;
    }
}
