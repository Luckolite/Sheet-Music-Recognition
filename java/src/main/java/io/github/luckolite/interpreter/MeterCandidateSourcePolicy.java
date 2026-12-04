// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.MeterChangeDetector.Crop;

import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.util.Set;

/** Raster meter evidence and retained candidate details selected by this build. */
final class MeterCandidateSourcePolicy {
    private MeterCandidateSourcePolicy() {}

    static final boolean RETAIN_LOCAL_BOUNDARY_SEEDS = true;

    static final boolean OPENING_CUT_RAIL_PHASE = false;
    static final boolean RESTART_INLINE_STAFF = true;
    static final boolean HOIST_NUMERIC_LAST_LINE = true;
    static final boolean MUTABLE_OCR_LISTS = false;

    static final boolean PREPARED_OPENING_SIX_EIGHT_RETRY = false;
    static final boolean READS_PAIRED_COMPOUND_CROPS = false;

    record PageCandidates(List<ScoreMeterChange> readings, List<Crop> crops, Set<Crop> boundarySeeds) {}

    static PageCandidates pageCandidates(
            byte[] labels, byte[] gray, int width, int height,
            List<MeasureRegion> measures, List<ScoreNoteEvent> notes) {
        var retained = new ArrayList<Crop>();
        var boundarySeeds = new HashSet<Crop>();
        var readings = MeterChangeDetector.rasterCandidates(
                labels, gray, width, height, measures, notes, true, retained, boundarySeeds);
        if (readings.stream().noneMatch(m -> m.measureIndex() == 0)
                && MeterChangeDetector.pairedOpeningSixEight(retained, labels, gray, width, height, measures, notes)) {
            var paired = new ArrayList<>(readings);
            paired.add(0, new ScoreMeterChange(0, 6, 8));
            readings = List.copyOf(paired);
        }
        return new PageCandidates(readings, List.copyOf(retained), Set.copyOf(boundarySeeds));
    }
}
