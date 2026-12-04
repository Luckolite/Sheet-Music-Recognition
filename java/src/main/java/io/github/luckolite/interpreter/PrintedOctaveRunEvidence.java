// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Comparator;
import java.util.List;

/** Checks the printed sixteenth-note octave run and its quarter-note boundary. */
final class PrintedOctaveRunEvidence {
    private PrintedOctaveRunEvidence() {}

    static List<ScoreNoteEvent> completeSixteenthOctaves(
            List<ScoreNoteEvent> notes, int index, MeasureRegion region, int width, int height) {
        var local = notes.stream()
                .filter(n -> n.measureIndex() == index)
                .sorted(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure))
                .toList();
        if (MeasureRhythmSourcePolicy.USE_STRICT_OCTAVE_ADMISSION) {
            if (local.size() != 24 || local.stream().anyMatch(PrintedOctaveRunEvidence::invalidOctaveNote)) return List.of();
        } else {
            if ((local.size() != 24 && local.size() != 32) || local.stream().anyMatch(PrintedOctaveRunEvidence::invalidOctaveNote))
                return List.of();
        }
        float gap = (region.bottom() - region.top()) * height / 8.2f;
        float span = (region.right() - region.left()) * width;
        int unresolvedCount;
        boolean unresolved;
        if (MeasureRhythmSourcePolicy.USE_STRICT_OCTAVE_ADMISSION) unresolvedCount = 0;
        else unresolved = false;
        for (int i = 0; i < local.size(); i += 2) {
            var a = local.get(i);
            var b = local.get(i + 1);
            if (Math.abs(a.staffStep() - b.staffStep()) != 7
                    || (b.positionInMeasure() - a.positionInMeasure()) * span > gap * .33f)
                return List.of();
            if (MeasureRhythmSourcePolicy.USE_STRICT_OCTAVE_ADMISSION) {
                int firstDirection = a.stemDirection(), secondDirection = b.stemDirection();
                if (firstDirection == 0 || secondDirection == 0) {
                    if (firstDirection == secondDirection || ++unresolvedCount > 1) return List.of();
                } else if (firstDirection != secondDirection) return List.of();
            } else {
                int first = a.stemDirection(), second = b.stemDirection();
                if (local.size() == 24 && (first == 0 || second == 0)) {
                    if (first == second || unresolved) return List.of();
                    unresolved = true;
                } else if (first != second) return List.of();
            }
        }
        return local;
    }

    static boolean plainQuarterOwner(ScoreNoteEvent note) {
        return note.kind() == ScoreNoteEvent.Kind.PITCHED
                && note.staffIndex() == 0 && note.staffCount() == 1
                && note.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && note.unbeamedDurationBeats() == 1 && note.beamCount() == 0
                && note.augmentationDots() == 0 && note.tupletDivisor() == 1
                && note.stemDirection() != 0 && !note.crossStaffBeam()
                && !note.tiedFromPrevious() && note.boundaryTies() == 0
                && note.leadingRestBeats() == 0 && note.followingRestBeats() == 0
                && note.writtenAccidental() == ScoreNoteEvent.ACCIDENTAL_FROM_KEY
                && (note.articulations() & NoteOrnament.GRACE) == 0;
    }

    private static boolean invalidOctaveNote(ScoreNoteEvent n) {
        if (MeasureRhythmSourcePolicy.USE_STRICT_OCTAVE_ADMISSION) {
            return n.kind() != ScoreNoteEvent.Kind.PITCHED || n.visualSize() != ScoreNoteEvent.VisualSize.FULL
                || n.staffCount() != 1 || n.staffIndex() != 0 || n.crossStaffBeam()
                || n.beamCount() != 2 || n.augmentationDots() != 0 || n.tupletDivisor() != 1
                || n.tupletNormalNotes() != 1 || n.unbeamedDurationBeats() != 0
                || n.boundaryTies() != 0 || n.leadingRestBeats() != 0 || n.followingRestBeats() != 0
                || (n.articulations() & NoteOrnament.GRACE) != 0;
        }
        return n.staffCount() != 1 || n.staffIndex() != 0
                || n.beamCount() != 2 || n.augmentationDots() != 0
                || n.tupletDivisor() != 1 || n.unbeamedDurationBeats() != 0;
    }
}
