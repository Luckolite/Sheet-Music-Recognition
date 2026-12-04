// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;

final class ClosedArpeggioTripletEvidence {
    private ClosedArpeggioTripletEvidence() {}

    static final List<Integer> GROUP_STARTS = List.of(0, 3, 6, 10, 14);

    static boolean matchesNotes(List<ScoreNoteEvent> row) {
        var first = row.get(0);
        for (int i = 0; i < row.size(); i++) {
            var note = row.get(i);
            if (note.kind() != ScoreNoteEvent.Kind.PITCHED || note.staffCount() != 1 || note.staffIndex() != 0
                    || note.beamCount() != (i < 6 ? 1 : 2) || Math.abs(note.stemDirection()) != 1
                    || first.stemDirection() != note.stemDirection() || note.unbeamedDurationBeats() != 0
                    || note.tupletDivisor() != 1 || note.tupletNormalNotes() != 1 || note.augmentationDots() != 0
                    || (note.articulations() & NoteOrnament.GRACE) != 0 || note.tiedFromPrevious()
                    || note.boundaryTies() != 0 || note.leadingRestBeats() != 0 || note.followingRestBeats() != 0
                    || note.crossStaffBeam() || note.visualSize() != ScoreNoteEvent.VisualSize.FULL
                    || note.harmonicSemitones() != 0 || note.openStringTouch() != null
                    || note.octaveShift() != first.octaveShift()) return false;
        }
        return true;
    }

    static boolean matchesArpeggio(List<ScoreNoteEvent> row) {
        int[] steps = row.stream().mapToInt(ScoreNoteEvent::staffStep).toArray();
        return steps[0] == steps[6] && steps[1] == steps[5] && steps[2] == steps[4]
                && steps[3] == steps[10] && steps[8] == steps[12] && steps[9] == steps[11]
                && steps[0] < steps[1] && steps[1] < steps[2] && steps[2] < steps[3]
                && steps[6] < steps[7] && steps[7] < steps[8] && steps[8] < steps[9]
                && steps[9] < steps[10] && steps[13] < steps[12];
    }

    static boolean provesRails(byte[] ink, int w, int h, MeasureRegion bar, List<ScoreNoteEvent> row) {
        float gap = (bar.bottom() - bar.top()) * h / 8.2f;
        if (gap < 10 || gap > 25 || !ClosedDottedSixteenths.hasClosingRule(ink, w, h, bar)) return false;
        var budget = new PrintedBeamShafts.Budget(400_000);
        PrintedBeamShafts.Shaft previous = null;
        float previousX = 0;
        for (int i = 0; i < row.size(); i++) {
            var note = row.get(i);
            float x = (bar.left() + (bar.right() - bar.left()) * note.positionInMeasure()) * w;
            if (i > 0 && (x - previousX < 1.5f * gap || x - previousX > 4.5f * gap)) return false;
            var axes = PrintedBeamShafts.at(ink, w, h, x, note.pageY() * h, gap, budget);
            if (axes.size() != 1 || axes.get(0).direction() != -note.stemDirection()) return false;
            var shaft = axes.get(0);
            if (i > 0 && !(GROUP_STARTS.contains(i)
                    ? WrappedEighthTriplets.cutBetweenRecoveredGroups(ink, w, h, bar, previous, shaft, gap)
                    : WrappedEighthTriplets.matchesBeamRails(ink, w, h, previous, shaft, gap, i < 6 ? 1 : 2)))
                return false;
            previous = shaft;
            previousX = x;
        }
        return !budget.refused() && bar.right() * w - previousX >= .9f * gap;
    }
}
