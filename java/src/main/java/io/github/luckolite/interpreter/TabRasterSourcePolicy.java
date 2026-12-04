// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Compile-time raster and recovery choices for printed tablature. */
final class TabRasterSourcePolicy {
    private TabRasterSourcePolicy() {}

    static final boolean DEFER_CONTINUATION_CLEANING = true;
    static final boolean STRIDED_FRET_COUNTER = true;
    static final boolean USE_SHAPE_FALLBACK = true;
}
