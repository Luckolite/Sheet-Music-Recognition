// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Retains each build's raster proof and speed paths during source alignment. */
final class RestGlyphRasterPolicy {
    private RestGlyphRasterPolicy() {}

    // The stride proof also excludes the dark rim of a hollow notehead.
    static final boolean USE_STRIDE_BAR_PROOF = true;
    static final boolean USE_UNBUDGETED_QUARTER_FAST_PATHS = true;
}
