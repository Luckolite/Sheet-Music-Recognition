// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Compile-time choices preserving each runtime's existing crop, validation, and vote paths. */
final class PrintedSystemNumberPolicy {
    static final boolean INDEX_CROPS = true;
    static final boolean DISTINCT_VOTES = true;

    static final boolean USE_SINGLE_ELEMENT_VALIDATOR = true;

    private PrintedSystemNumberPolicy() {}
}
