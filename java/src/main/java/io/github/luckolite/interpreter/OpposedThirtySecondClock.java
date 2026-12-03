// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Keeps repeated 32nd attacks on their own clock under a tied upper voice. */
final class OpposedThirtySecondClock {
    private OpposedThirtySecondClock() {}

    static Map<ScoreNoteEvent, Double> onsets(ScorePageInterpretation score) {
        var lanes = new HashMap<Integer, List<ScoreNoteEvent>>();
        for (var note : score.notes()) {
            if (note.staffCount() == 2 && note.staffIndex() == 1)
                lanes.computeIfAbsent(note.measureIndex(), ignored -> new ArrayList<>()).add(note);
        }
        var rests = new HashSet<Integer>();
        for (var rest : score.rests()) {
            if (rest.staffCount() != 2 || rest.staffIndex() == 1) rests.add(rest.measureIndex());
        }
        var onsets = new IdentityHashMap<ScoreNoteEvent, Double>();
        for (var entry : lanes.entrySet()) {
            if (rests.contains(entry.getKey()) || entry.getKey() == 0 && score.openingPickup()) continue;
            addLane(entry.getValue(), onsets);
        }
        return onsets;
    }

    private static void addLane(List<ScoreNoteEvent> lane, Map<ScoreNoteEvent, Double> onsets) {
        var moving = lane.stream().filter(note -> note.stemDirection() < 0 && note.beamCount() == 3
                        && note.augmentationDots() == 0 && literal(note) && !note.tiedFromPrevious()
                        && note.boundaryTies() == 0)
                .sorted(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure)).toList();
        if (moving.size() < 12) return;
        double first = moving.get(0).positionInMeasure();
        double distance = (moving.get(6).positionInMeasure() - first) / 6;
        if (!(distance > 0) || first < 0 || first > 1.25 * distance) return;

        int end = 1;
        for (; end < moving.size(); end++) {
            double gap = moving.get(end).positionInMeasure() - moving.get(end - 1).positionInMeasure();
            if (gap < .72 * distance || gap > 1.28 * distance) break;
        }
        if (end < 12) return;

        // An independently stemmed dotted eighth and its tied continuation
        // corroborate six separate 32nd-note attacks beneath it.
        double tolerance = .25 * distance;
        double heldEnd = moving.get(6).positionInMeasure();
        var starts = lane.stream().filter(note -> note.stemDirection() > 0 && literal(note)
                        && !note.tiedFromPrevious() && note.augmentationDots() == 1
                        && (note.beamCount() == 1
                            || note.beamCount() == 0 && note.unbeamedDurationBeats() == 1)
                        && Math.abs(note.positionInMeasure() - first) <= tolerance).toList();
        if (starts.size() != 1) return;
        var held = starts.get(0);
        if (held.staffStep() <= moving.subList(0, 7).stream()
                .mapToInt(ScoreNoteEvent::staffStep).max().orElseThrow()) return;

        boolean continuation = lane.stream().anyMatch(note -> note.stemDirection() > 0
                && literal(note) && note.tiedFromPrevious() && note.augmentationDots() == 0
                && note.beamCount() == 1 && note.staffStep() == held.staffStep()
                && Math.abs(note.positionInMeasure() - heldEnd) <= tolerance);
        if (!continuation) return;

        var owners = new IdentityHashMap<ScoreNoteEvent, Boolean>();
        for (int i = 0; i < end; i++) owners.put(moving.get(i), true);
        double last = moving.get(end - 1).positionInMeasure();
        for (var note : lane) {
            if (note.stemDirection() <= 0 && !owners.containsKey(note)
                    && note.positionInMeasure() >= first - tolerance
                    && note.positionInMeasure() <= last + tolerance) return;
        }
        for (int i = 0; i < end; i++) onsets.put(moving.get(i), i * .125);
    }

    private static boolean literal(ScoreNoteEvent note) {
        return note.kind() == ScoreNoteEvent.Kind.PITCHED && note.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && !note.crossStaffBeam() && note.tupletDivisor() == 1 && note.tupletNormalNotes() == 1
                && note.leadingRestBeats() == 0 && note.followingRestBeats() == 0
                && (note.articulations() & NoteOrnament.GRACE) == 0
                && NoteOrnament.tremoloBeams(note.articulations()) == 0;
    }
}
