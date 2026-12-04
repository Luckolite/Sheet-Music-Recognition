// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Keeps each decoder's established accidental ownership rules during source sharing. */
final class PrintedAccidentalSpinePolicy {
    static final boolean RECOVERS_DOTTED_REPEATS = true;
    static final boolean PROVES_DOTTED_SIXTH_SHARPS = true;
    static final boolean RETAINS_BEAMED_SIGN_OWNERS = true;

    private PrintedAccidentalSpinePolicy() {}
}
