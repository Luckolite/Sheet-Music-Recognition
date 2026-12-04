// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.ScoreNoteTiming.RhythmGroup;
import static io.github.luckolite.interpreter.ScoreNoteTiming.SAME_ONSET_POSITION;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Validates and times the moving line of a proved cross-staff beam. */
final class ScoreCrossStaffClock {
    private ScoreCrossStaffClock() {}

    /** Only a proved beam bridge and a complete single phrase can share a cross-staff clock.
     * Parallel voices, chords, sustained melody and rests keep their independent timing. */
    static List<ScoreNoteEvent> crossStaffPhrase(
            ScoreNoteEvent target, List<ScoreNoteEvent> notes, double beats) {
        if (target.staffCount() != 2 || !Double.isFinite(beats)) return List.of();
        List<ScoreNoteEvent> phrase = new ArrayList<>();
        int bridges = 0;
        for (ScoreNoteEvent note : ScoreNoteTiming.measureNotes(target, notes)) {
            // A held melody/bass is a separate voice; it does not break a proved moving beam.
            if (ScoreNoteTiming.hasIndependentSustain(note)) continue;
            if (note.followingRestBeats() > 0 || note.leadingRestBeats() > 0) return List.of();
            phrase.add(note);
            if (note.crossStaffBeam()) bridges++;
        }
        if (bridges < 2 || phrase.size() < 3) return List.of();
        phrase.sort(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure));
        if (phrase.get(0).positionInMeasure() > .22f) return List.of();
        double sum = crossStaffClockBeats(phrase);
        if (Double.isFinite(sum) && Math.abs(sum - beats) < .03125) return phrase;
        if (implicitCrossStaffTriplets(phrase, beats)) return phrase;
        // An overlapping dotted held head can contaminate the first moving head's dot/beam.
        // Accept exactly one repair only when the beam, adjacent slots, and total bar agree.
        ScoreNoteEvent first = phrase.get(0), next = phrase.get(1);
        double gap = next.positionInMeasure() - first.positionInMeasure();
        double following = phrase.get(2).positionInMeasure() - next.positionInMeasure();
        if (next.beamCount() > 0
                && first.beamCount() <= next.beamCount()
                && first.tupletDivisor() == next.tupletDivisor()
                && first.tupletNormalNotes() == next.tupletNormalNotes()
                && gap >= following * .75
                && gap <= following * 1.32) {
            double repaired = ScoreRhythmGeometry.durationForBeam(ScoreRhythmGeometry.rhythmicBeamCount(next), 0) * first.durationScale();
            if (Double.isFinite(sum)
                    && Math.abs(sum - ScoreNoteTiming.advanceDurationBeats(first) + repaired - beats) < .03125)
                return phrase;
        }
        return List.of();
    }

    /** Coincident voices share an attack; the shorter value advances the moving line. */
    private static double crossStaffClockBeats(List<ScoreNoteEvent> phrase) {
        double total = 0;
        for (int i = 0; i < phrase.size(); ) {
            float position = phrase.get(i).positionInMeasure();
            double advance = Double.POSITIVE_INFINITY;
            do {
                advance = Math.min(advance, ScoreNoteTiming.advanceDurationBeats(phrase.get(i++)));
            } while (i < phrase.size()
                    && Math.abs(phrase.get(i).positionInMeasure() - position)
                            <= SAME_ONSET_POSITION);
            total += advance;
        }
        return total;
    }

    static double crossStaffDuration(
            ScoreNoteEvent note, List<ScoreNoteEvent> phrase, double beats) {
        if (implicitCrossStaffTriplets(phrase, beats)) return ScoreNoteTiming.advanceDurationBeats(note) * 2 / 3;
        double sum = crossStaffClockBeats(phrase);
        if (note.equals(phrase.get(0)) && Math.abs(sum - beats) >= .03125)
            return ScoreNoteTiming.advanceDurationBeats(note) + beats - sum;
        return ScoreNoteTiming.advanceDurationBeats(note);
    }

    private static boolean implicitCrossStaffTriplets(List<ScoreNoteEvent> phrase, double beats) {
        List<RhythmGroup> groups = ScoreNoteTiming.rhythmGroups(phrase);
        double[] values = new double[groups.size()];
        for (int i = 0; i < values.length; i++) values[i] = groups.get(i).writtenDuration();
        return ScoreRhythmGeometry.implicitTriplets(groups, values, beats, true);
    }
}
