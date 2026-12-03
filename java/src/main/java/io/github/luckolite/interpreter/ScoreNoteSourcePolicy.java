// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Compile-time score note support for this source build. */
final class ScoreNoteSourcePolicy {
    private ScoreNoteSourcePolicy() {}

    // The paired interpreter recognizes written 8:8 and the optical 35:4 form.
    static final boolean EXTENDED_PRINTED_TUPLETS = false;

    // Preserve each build's constructor route for stem copies.
    static final boolean DIRECT_STEM_COPY = false;
}
