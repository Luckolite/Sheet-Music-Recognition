// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;

record MeterEvidence(
        List<ScoreMeterChange> changes,
        List<MeterChangeDetector.Crop> headers,
        ScoreMeterProducerSource provenance) {
    MeterEvidence(List<ScoreMeterChange> changes, List<MeterChangeDetector.Crop> headers) {
        this(changes, headers, ScoreMeterProducerSource.unavailable());
    }

    MeterEvidence {
        changes = List.copyOf(changes);
        headers = List.copyOf(headers);
    }
}
