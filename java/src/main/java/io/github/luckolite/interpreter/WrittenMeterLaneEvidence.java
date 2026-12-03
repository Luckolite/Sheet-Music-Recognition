// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;
import java.util.ArrayList;

/** Reliable written-lane durations for meter corroboration. */
final class WrittenMeterLaneEvidence {
    private WrittenMeterLaneEvidence() {}

    static List<Double> reliableLaneTotals(List<ScoreNoteEvent> notes, int bar) {
        java.util.Map<Integer, List<ScoreNoteEvent>> lanes = new java.util.HashMap<>();
        for (var note : notes)
            if (note.measureIndex() == bar)
                lanes.computeIfAbsent(
                                note.staffCount() * 16 + note.staffIndex(),
                                ignored -> new ArrayList<>())
                        .add(note);
        var totals = new ArrayList<Double>();
        for (var lane : lanes.values()) {
            lane.sort(java.util.Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure));
            double total = 0, duration = 0;
            float position = -1;
            boolean reliable = true;
            for (var note : lane) {
                if (note.crossStaffBeam()
                        || (note.beamCount() == 0 && note.unbeamedDurationBeats() == 0)) {
                    reliable = false;
                    break;
                }
                if (position < 0 || note.positionInMeasure() - position > .018f) {
                    total += duration;
                    duration = 0;
                    position = note.positionInMeasure();
                }
                duration =
                        Math.max(
                                duration,
                                ScoreNoteTiming.writtenDurationBeats(note)
                                        + note.followingRestBeats()
                                        + note.leadingRestBeats());
            }
            if (reliable && position >= 0) totals.add(total + duration);
        }
        return totals;
    }

    static boolean closeDuration(double left, double right) {
        return Math.abs(left - right) < .04;
    }
}
