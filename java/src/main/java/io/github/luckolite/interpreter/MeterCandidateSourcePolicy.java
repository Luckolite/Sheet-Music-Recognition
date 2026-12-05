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

    /** A tall literal rest can occupy both OCR slots of a narrow stacked signature crop. */
    static boolean ownedByRest(Crop crop, int measure, List<MeasureRegion> measures,
            List<ScoreRestEvent> rests, byte[] source, int width, int height) {
        float gap = crop.gap();
        int center = Math.round(crop.firstLine() + 2 * gap);
        int verticalReach = Math.max(2, Math.round(gap * .23f));
        if (measure < 0 || measure >= measures.size() || rests.isEmpty()
                || source == null || source.length != (long) width * height || gap < 6
                || crop.right() - crop.left() > gap * 1.65f
                || center - verticalReach < crop.top() || center + verticalReach >= crop.bottom()
                || center - verticalReach < 0 || center + verticalReach >= height) return false;
        var bar = measures.get(measure);
        for (var rest : rests) {
            if (rest.measureIndex() != measure || rest.isFullMeasure()
                    || rest.pageHeight() * height < gap * 2.65f) continue;
            float x = (bar.left() + rest.positionInMeasure() * (bar.right() - bar.left())) * width;
            if (Math.abs(x - (crop.left() + crop.right()) * .5f) > gap * .36f
                    || Math.abs(rest.pageY() * height - center) > gap * .55f) continue;
            int left = Math.max(Math.max(0, crop.left()), Math.round(x - gap * .48f));
            int right = Math.min(Math.min(width - 1, crop.right() - 1), Math.round(x + gap * .48f));
            // Independent numerator and denominator glyphs stop on either side of the middle
            // ruling. A rest can bridge it with ink along the same narrow vertical path.
            int priorLeft = left, priorRight = right;
            for (int y = center - verticalReach; y <= center + verticalReach; y++) {
                int currentLeft = right + 1, currentRight = left - 1;
                for (int column = Math.max(left, priorLeft - 1);
                        column <= Math.min(right, priorRight + 1); column++) {
                    if ((source[y * width + column] & 255) > 112) continue;
                    currentLeft = Math.min(currentLeft, column);
                    currentRight = Math.max(currentRight, column);
                }
                if (currentRight < currentLeft) break;
                if (y == center + verticalReach) return true;
                priorLeft = currentLeft;
                priorRight = currentRight;
            }
        }
        return false;
    }
}
