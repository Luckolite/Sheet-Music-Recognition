// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Compile-time choices preserving each runtime's existing crop and vote storage. */
final class PrintedSystemNumberPolicy {
    static final boolean INDEX_CROPS = true;
    static final boolean DISTINCT_VOTES = true;

    private PrintedSystemNumberPolicy() {}
}
