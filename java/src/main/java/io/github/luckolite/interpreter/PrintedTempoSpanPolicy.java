// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;

final class PrintedTempoSpanPolicy {
    static final boolean CACHES_QUERIES = true;
    static final boolean PACKS_LAST_COLUMNS = true;
    static final boolean RESTORES_DOTTED_SPANS = false;
    static final boolean RESTORES_SILENT_OPENINGS = false;
    static final boolean PROMOTES_FASTER_CAPTIONS = false;

    static final boolean RESTORES_ELEVATED_OPENINGS = false;
    static final boolean PASSES_NOTE_CONTEXT = false;
    static final boolean PROVES_SPLIT_DECIMALS = false;
    static final boolean CHECKS_LOW_RATE_TWICE = false;
    static final boolean ACCEPTS_ROOT_EQUALS = false;
    static final boolean SKIPS_EMPTY_TEMPO_SEARCH = true;

    private PrintedTempoSpanPolicy() {}

    static List<PrintedDashChains.Run> detectTempoDots(
            byte[] gray, int width, int height, float gap) {
        throw new AssertionError("Dotted tempo spans are disabled");
    }
}
