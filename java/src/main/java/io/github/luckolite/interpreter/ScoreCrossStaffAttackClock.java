// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.ScoreNoteTiming.RhythmGroup;
import java.util.ArrayList;
import java.util.List;

import static io.github.luckolite.interpreter.ScoreNoteTiming.CROSS_STAFF_ONSET_POSITION;
import static io.github.luckolite.interpreter.ScoreNoteTiming.LEARNED_INSET_TOLERANCE;
import static io.github.luckolite.interpreter.ScoreNoteTiming.MAX_LEARNABLE_MEASURE_INSET;
import static io.github.luckolite.interpreter.ScoreNoteTiming.MAX_ORDINARY_MEASURE_INSET;
import static io.github.luckolite.interpreter.ScoreNoteTiming.SAME_ONSET_POSITION;

/** Aligns reciprocal note attacks across connected staves. */
final class ScoreCrossStaffAttackClock {
    private ScoreCrossStaffAttackClock() {}

    /**
     * Notes occupying the same horizontal slot on connected staves are one score onset. Optical
     * damage can nevertheless make each staff's independent duration repair choose a different
     * beat, which sounds like the parts take turns at a barline. Use the common engraving as a
     * tie-breaker, then return one of the already-valid staff clocks rather than inventing a new
     * in-between beat. A note must be the reciprocal nearest attack on the other staff, so a real
     * leading rest or intentionally staggered entrance remains independent.
     */
    static double alignedCrossStaffOnset(
            ScoreNoteEvent target,
            List<ScoreNoteEvent> allNotes,
            double beatsPerMeasure,
            double voiceOnset) {
        double proposed = ScoreNoteTiming.candidateCrossStaffOnset(target, allNotes, beatsPerMeasure, voiceOnset);
        if (Math.abs(proposed - voiceOnset) < .0001) return voiceOnset;
        if (target.staffCount() > 1) {
            // Validate this staff's full candidate map, so shifting a voice
            // cannot collapse two attacks. A conflict in an unrelated third
            // staff must not disable a consistent accompaniment alignment.
            var voice = ScoreNoteTiming.measureVoice(target, allNotes);
            double previous = -1;
            float position = -1;
            for (var n : voice) {
                double candidate =
                        ScoreNoteTiming.candidateCrossStaffOnset(
                                n,
                                allNotes,
                                beatsPerMeasure,
                                ScoreNoteTiming.voiceBeatInMeasure(n, allNotes, beatsPerMeasure));
                if (n.positionInMeasure() - position > SAME_ONSET_POSITION
                        && candidate <= previous + .0001) return voiceOnset;
                previous = candidate;
                position = n.positionInMeasure();
            }
        }
        return proposed;
    }

    static double uncachedCrossStaffCandidate(
            ScoreNoteEvent target,
            List<ScoreNoteEvent> allNotes,
            double beatsPerMeasure,
            double voiceOnset) {
        // A reciprocal visual match is inevitable among many tightly spaced attacks.
        // Their written clock belongs to the run and cannot snap the other staff's clock.
        if (ScoreCrossStaffClockPolicy.PRESERVE_DENSE_TUPLET_CLOCK) {
            if (target.isDensePrintedTuplet() || target.staffCount() <= 1
                    || !Float.isFinite(target.positionInMeasure())) return voiceOnset;
        } else if (target.staffCount() <= 1 || !Float.isFinite(target.positionInMeasure())) {
            return voiceOnset;
        }

        List<ScoreNoteEvent> measure = ScoreCrossStaffClockPolicy.COLLECT_MUTABLE_MEASURE_NOTES
                ? ScoreNoteTiming.measureNotes(target, allNotes).stream()
                        .filter(ScoreCrossStaffAttackClock::finitePosition)
                        .collect(java.util.stream.Collectors.toList())
                : ScoreNoteTiming.measureNotes(target, allNotes).stream()
                        .filter(ScoreCrossStaffAttackClock::finitePosition)
                        .toList();
        if (measure.isEmpty()) return voiceOnset;

        List<ScoreNoteEvent> aligned = new ArrayList<>();
        aligned.add(target);
        for (int staff = 0; staff < target.staffCount(); staff++) {
            if (staff == target.staffIndex()) continue;
            ScoreNoteEvent candidate = nearestNote(measure, staff, target.positionInMeasure());
            if (ScoreCrossStaffClockPolicy.PRESERVE_DENSE_TUPLET_CLOCK) {
                if (candidate == null || candidate.isDensePrintedTuplet()
                        || Math.abs(candidate.positionInMeasure() - target.positionInMeasure())
                                > CROSS_STAFF_ONSET_POSITION) continue;
            } else if (candidate == null
                    || Math.abs(candidate.positionInMeasure() - target.positionInMeasure())
                            > CROSS_STAFF_ONSET_POSITION) {
                continue;
            }
            ScoreNoteEvent reciprocal =
                    nearestNote(measure, target.staffIndex(), candidate.positionInMeasure());
            if (reciprocal == null
                    || Math.abs(reciprocal.positionInMeasure() - target.positionInMeasure())
                            > SAME_ONSET_POSITION) continue;
            aligned.add(candidate);
        }
        if (aligned.size() < 2) return voiceOnset;

        // A fully written note/rest rhythm supplies a stronger shared onset than
        // an incomplete neighbouring staff's geometric estimate. Conflicting
        // complete voices keep their own clocks rather than choosing arbitrarily.
        Double printedOnset = null;
        for (ScoreNoteEvent anchor : aligned) {
            List<RhythmGroup> groups = ScoreNoteTiming.rhythmGroups(ScoreNoteTiming.measureVoice(anchor, allNotes));
            if (!ScoreRhythmGeometry.completePrintedRestRhythm(groups, beatsPerMeasure)
                    && !ScoreRhythmGeometry.completeWrittenRhythm(groups, beatsPerMeasure)) continue;
            double onset = ScoreNoteTiming.voiceBeatInMeasure(anchor, allNotes, beatsPerMeasure);
            if (printedOnset != null && Math.abs(printedOnset - onset) > .0001) return voiceOnset;
            printedOnset = onset;
        }
        if (printedOnset != null) return printedOnset;

        // A complete written voice establishes beat zero even when grace notes
        // reserve a wide left inset on another staff. Spatial proximity must not
        // pull that accompaniment toward an incomplete melody's later guess.
        if (target.leadingRestBeats() == 0)
            for (ScoreNoteEvent anchor : aligned) {
                List<RhythmGroup> groups = ScoreNoteTiming.rhythmGroups(ScoreNoteTiming.measureVoice(anchor, allNotes));
                if (groups.isEmpty() || !groups.get(0).contains(anchor) || ScoreRhythmGeometry.leadingRest(groups) > 0)
                    continue;
                double total = 0;
                for (RhythmGroup group : groups)
                    total += group.writtenDuration() + ScoreRhythmGeometry.followingRest(group);
                if (Math.abs(total - beatsPerMeasure) < .001
                        && Math.abs(ScoreNoteTiming.voiceBeatInMeasure(anchor, allNotes, beatsPerMeasure)) < .001)
                    return 0;
            }

        // Use one representative position per staff so a chord cannot pull the shared slot toward
        // whichever staff happened to expose more noteheads.
        double positionTotal = 0;
        float headerShift = 0;
        List<Double> candidateOnsets = new ArrayList<>();
        for (ScoreNoteEvent note : aligned) {
            positionTotal += note.positionInMeasure();
            headerShift = Math.max(headerShift, ScoreNoteTiming.systemHeaderShift(note, allNotes));
            candidateOnsets.add(ScoreNoteTiming.voiceBeatInMeasure(note, allNotes, beatsPerMeasure));
        }
        float alignedPosition =
                ScoreSystemGeometry.correctedSystemPosition((float) (positionTotal / aligned.size()), headerShift);
        float firstPosition = 1;
        for (ScoreNoteEvent note : measure)
            firstPosition =
                    Math.min(
                            firstPosition,
                            ScoreSystemGeometry.correctedSystemPosition(note.positionInMeasure(), headerShift));

        float ordinaryLimit = MAX_ORDINARY_MEASURE_INSET;
        for (ScoreNoteEvent note : aligned) {
            float learnedInset = ScoreNoteTiming.learnedLeadingInset(note, allNotes);
            if (Float.isFinite(learnedInset) && learnedInset <= MAX_LEARNABLE_MEASURE_INSET)
                ordinaryLimit = Math.max(ordinaryLimit, learnedInset + LEARNED_INSET_TOLERANCE);
        }
        boolean startsAtBarline = firstPosition <= ordinaryLimit;
        double sharedGrid = ScoreWrittenVoiceClocks.rhythmicGrid(measure);
        double spatialOnset =
                ScoreRhythmGeometry.quantize(
                        (startsAtBarline
                                        ? Math.max(0, alignedPosition - firstPosition)
                                        : alignedPosition)
                                * beatsPerMeasure,
                        sharedGrid);

        double best = voiceOnset;
        double bestDistance = Math.abs(voiceOnset - spatialOnset);
        for (double candidate : candidateOnsets) {
            double distance = Math.abs(candidate - spatialOnset);
            if (distance < bestDistance - .0001
                    || (Math.abs(distance - bestDistance) <= .0001 && candidate < best)) {
                best = candidate;
                bestDistance = distance;
            }
        }
        return best;
    }

    static ScoreNoteEvent nearestNote(
            List<ScoreNoteEvent> notes, int staffIndex, float position) {
        ScoreNoteEvent best = null;
        float bestDistance = Float.POSITIVE_INFINITY;
        for (ScoreNoteEvent note : notes) {
            if (note.staffIndex() != staffIndex) continue;
            float distance = Math.abs(note.positionInMeasure() - position);
            if (distance < bestDistance) {
                best = note;
                bestDistance = distance;
            }
        }
        return best;
    }

    private static boolean finitePosition(ScoreNoteEvent note) {
        return Float.isFinite(note.positionInMeasure());
    }
}
