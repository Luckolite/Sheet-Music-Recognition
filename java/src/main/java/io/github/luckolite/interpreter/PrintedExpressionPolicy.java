// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Selects existing metric and tempo recognition paths at compile time. */
final class PrintedExpressionPolicy {
    static final boolean SINGLE_PASS_METRIC_PULSES = true;
    static final boolean REQUIRE_WRITTEN_TEMPO_ENTRY = true;

    private PrintedExpressionPolicy() {}
}
