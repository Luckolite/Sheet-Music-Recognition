// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.ScoreNoteTiming.RhythmGroup;
import java.util.List;

/** Repairs durations from the surrounding printed rhythmic evidence. */
final class ScoreWrittenDurationRepair {
    private ScoreWrittenDurationRepair() {}

    static double[] stabilizedDurations(List<RhythmGroup> groups) {
        return stabilizedDurations(groups, Double.NaN);
    }

    static double[] stabilizedDurations(List<RhythmGroup> groups, double beatsPerMeasure) {
        double[] raw = new double[groups.size()];
        double[] result = new double[groups.size()];
        for (int index = 0; index < groups.size(); index++)
            raw[index] = result[index] = groups.get(index).writtenDuration();
        if (groups.size() < 3) return result;
        double written = 0;
        for (double value : raw) written += value;
        // Chord heads share one attack/rest slot. Known silence occupies bar time just as
        // notes do; omitting it makes otherwise sound short flags look like missing beats.
        double silence = ScoreRhythmGeometry.leadingRest(groups);
        for (RhythmGroup group : groups) silence += ScoreRhythmGeometry.followingRest(group);
        double noteBudget =
                Double.isFinite(beatsPerMeasure)
                                && Double.isFinite(silence)
                                && silence >= 0
                                && silence < beatsPerMeasure
                        ? beatsPerMeasure - silence
                        : beatsPerMeasure;
        double[] optical = raw.clone();
        // Exact symbol accounting is stronger than a spacing-based repair vote. Otherwise
        // eighth-quarter-eighth figures that already fill the bar become six equal eighths.
        if (Double.isFinite(beatsPerMeasure)
                && Double.isFinite(written)
                && Math.abs(written - noteBudget) < .001) return result;
        if (ScoreWrittenClockPolicy.KEEP_ANDROID_CLOCK_REPAIRS) {
            double[] mixedTriplets = ScoreWrittenClockPolicy.mixedRailTripletDurations(groups, raw, beatsPerMeasure);
            if (mixedTriplets != null) return mixedTriplets;
        }
        double[] continued = ScoreRhythmGeometry.continuedPrintedTuplets(groups, raw, beatsPerMeasure);
        if (continued != null) return continued;
        // Repeated equal triplets are sometimes engraved without another numeral.
        // Accept only a complete, uniform beamed lane whose exact 3:2 ratio fills
        // the selected meter; arbitrary overfull or partly missing bars stay optical.
        if (ScoreRhythmGeometry.implicitTriplets(groups, raw, beatsPerMeasure)) {
            for (int i = 0; i < result.length; i++) result[i] *= 2.0 / 3.0;
            return result;
        }
        // A single locally contradicted beam that exactly repairs an overfull bar is stronger
        // evidence than a measure-wide spacing vote. Preserve the opening quarter and mixed
        // eighth/sixteenth groups instead of flattening the entire phrase.
        if (Double.isFinite(noteBudget) && written > noteBudget) {
            for (int index = 1; index + 1 < groups.size(); index++) {
                RhythmGroup current = groups.get(index);
                int left = groups.get(index - 1).beamCount(),
                        right = groups.get(index + 1).beamCount();
                if (left <= 0
                        || left != right
                        || current.hasReliableLongDuration()
                        || current.augmentationDots() > 0
                        || current.hasTuplet()
                        || groups.get(index - 1).hasTuplet()
                        || groups.get(index + 1).hasTuplet()
                        || !ScoreRhythmGeometry.denseMissingBeam(groups, index)) continue;
                double candidate = ScoreRhythmGeometry.durationForBeam(left, 0);
                if (Math.abs(written - raw[index] + candidate - noteBudget) < .001) {
                    result[index] = candidate;
                    return result;
                }
            }
        }

        // The model can miss one end of a sloped two-note beam. Treat a dense note surrounded by
        // the same subdivision as part of that run. If the supposed dot is followed by an
        // ordinary short slot, it is an articulation/ink fragment rather than duration evidence.
        for (int index = 1; index + 1 < groups.size(); index++) {
            RhythmGroup current = groups.get(index);
            if (current.beamCount() > 0
                    || current.hasReliableLongDuration()
                    || current.hasTuplet()
                    || ScoreRhythmGeometry.hasEngravedQuarterSlot(groups, index)) continue;
            if (groups.get(index - 1).hasTuplet() || groups.get(index + 1).hasTuplet()) continue;
            int leftBeams = groups.get(index - 1).beamCount();
            int rightBeams = groups.get(index + 1).beamCount();
            if (leftBeams <= 0 || leftBeams != rightBeams || !ScoreRhythmGeometry.denseMissingBeam(groups, index))
                continue;
            raw[index] =
                    result[index] = ScoreRhythmGeometry.durationForBeam(leftBeams, ScoreRhythmGeometry.recoveredBeamDots(groups, index));
        }
        // At the first/last note there are not two neighbours to vote. Recover only when the
        // adjacent beamed note and the local engraved slot agree with the measure's ordinary gap.
        ScoreRhythmGeometry.recoverEdgeBeam(groups, raw, result, 0, 1);
        ScoreRhythmGeometry.recoverEdgeBeam(groups, raw, result, groups.size() - 1, groups.size() - 2);
        ScoreRhythmGeometry.stabilizeEqualSpacingRuns(groups, raw, result);
        ScoreRhythmGeometry.raiseToGeometricSubdivisionFloor(groups, result, beatsPerMeasure);
        // Engraving is not proportional time. A compressed quarter followed by a long run
        // may look like another short slot. Reject a repair set that makes known symbol
        // accounting worse (or merely swaps underfill for equal overfill).
        if (Double.isFinite(beatsPerMeasure)
                && Double.isFinite(written)
                && groups.get(groups.size() - 1).position - groups.get(0).position > .65f) {
            double repaired = 0;
            for (double value : result) repaired += value;
            double rawError = Math.abs(written - noteBudget);
            double repairedError = Math.abs(repaired - noteBudget);
            if (Double.isFinite(repaired)
                    && repairedError > .001
                    && repairedError >= rawError - .001) return optical;
        }
        return result;
    }
}
