// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Checks numbered closing bars against complete written compound rhythms. */
final class PrintedCompoundMeasureEvidence {
    private PrintedCompoundMeasureEvidence() {}

    static boolean completeTerminalNumberedGrandStaffBar(
            MeasureRegion region, byte[] labels, byte[] gray, int width, int height) {
        if (gray == null || labels == null || gray.length != (long) width * height
                || labels.length != gray.length || region.cadenceQuarterBeats() != 0) return false;
        float span = region.right() - region.left();
        if (span < .5f || !PrintedMeasureBoundaryEvidence.printedBarline(region, region.right(), gray, width, height)
                || PrintedMeasureBoundaryEvidence.printedBarline(region, region.left() + span / 3f, gray, width, height)
                || PrintedMeasureBoundaryEvidence.printedBarline(region, region.left() + span * 2f / 3f, gray, width, height))
            return false;
        var analyzed = OmrScoreInterpreter.analyze(labels, gray, width, height, List.of(region));
        if (MeasureRhythmSourcePolicy.CHECK_HAND_CROSSING_COMPOUND_RUN) {
            return synchronizedEighthLanes(analyzed.notes(), analyzed.rests())
                    || completeCrossStaffCompoundBar(analyzed.notes(), analyzed.rests());
        }
        return synchronizedEighthLanes(analyzed.notes(), analyzed.rests());
    }

    /** Eighteen literal sixteenths in three hand-crossing groups fill one compound bar. */
    static boolean completeCrossStaffCompoundBar(List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests) {
        if (!rests.isEmpty() || notes.stream().anyMatch(n -> n.staffCount() != 2
                || n.kind() != ScoreNoteEvent.Kind.PITCHED || n.visualSize() != ScoreNoteEvent.VisualSize.FULL
                || n.tupletDivisor() != 1 || n.tupletNormalNotes() != 1
                || (n.articulations() & NoteOrnament.GRACE) != 0)) return false;
        var run = notes.stream().filter(n -> n.beamCount() == 2)
                .sorted(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure)).toList();
        if (run.size() != 18 || run.get(17).positionInMeasure() < .9f) return false;
        for (int i = 1; i < run.size(); i++) {
            float step = run.get(i).positionInMeasure() - run.get(i - 1).positionInMeasure();
            if (step < .02f || step > .085f) return false;
        }
        for (int group = 0; group < 3; group++) {
            int start = group * 6, end = start + 6;
            var first = run.get(start);
            if (first.staffIndex() != 1 || first.augmentationDots() != 1
                    || Math.abs(first.positionInMeasure() - group / 3f) > .055f) return false;
            int upper = start + 1;
            while (upper < end && run.get(upper).staffIndex() == 1) upper++;
            if (upper < start + 2 || upper > end - 2
                    || !run.get(upper - 1).crossStaffBeam() || !run.get(upper).crossStaffBeam()) return false;
            for (int i = start + 1; i < end; i++) {
                var note = run.get(i);
                int staff = i < upper ? 1 : 0;
                if (note.augmentationDots() != 0 || note.staffIndex() != staff
                        || note.stemDirection() != (staff == 1 ? 1 : -1)) return false;
            }
        }
        // Allow sustained or short upper-voice heads only on the established attack columns.
        return notes.stream().filter(n -> n.beamCount() != 2)
                .allMatch(n -> n.staffIndex() == 0 && (n.beamCount() == 1
                        || n.beamCount() == 0 && n.unbeamedDurationBeats() >= 1)
                        && run.stream().anyMatch(b -> Math.abs(n.positionInMeasure() - b.positionInMeasure()) <= .01f));
    }

    /** Two source staves must carry the same eight literal attack or rest columns. */
    private static boolean synchronizedEighthLanes(List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests) {
        if (notes.stream().anyMatch(n -> n.staffCount() != 2 || n.staffIndex() < 0 || n.staffIndex() > 1
                || n.kind() != ScoreNoteEvent.Kind.PITCHED || n.visualSize() != ScoreNoteEvent.VisualSize.FULL
                || n.beamCount() != 1 || n.tupletDivisor() != 1 || n.tupletNormalNotes() != 1
                || n.stemDirection() == 0 || n.crossStaffBeam() || n.augmentationDots() != 0
                || (n.articulations() & NoteOrnament.GRACE) != 0)
                || rests.stream().anyMatch(r -> r.staffCount() != 2 || r.staffIndex() < 0
                        || r.staffIndex() > 1 || r.isFullMeasure() || r.durationBeats() != .5))
            return false;
        var upper = eighthColumns(0, notes, rests);
        var lower = eighthColumns(1, notes, rests);
        if (upper.size() != 8 || lower.size() != 8) return false;
        for (int i = 0; i < 8; i++)
            if (Math.abs(upper.get(i) - lower.get(i)) > .012f) return false;
        return true;
    }

    private static List<Float> eighthColumns(int staff, List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests) {
        var voice = notes.stream().filter(n -> n.staffIndex() == staff)
                .sorted(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure)).toList();
        if (voice.isEmpty()) return List.of();
        int stem = voice.get(0).stemDirection();
        var columns = new ArrayList<Float>();
        for (var note : voice) {
            if (note.stemDirection() != stem) return List.of();
            float x = note.positionInMeasure();
            if (columns.isEmpty() || x - columns.get(columns.size() - 1) > .012f) columns.add(x);
        }
        if (columns.size() < 6) return List.of();
        for (var rest : rests) {
            if (rest.staffIndex() != staff) continue;
            float x = rest.positionInMeasure();
            if (columns.stream().anyMatch(column -> Math.abs(column - x) <= .012f)) return List.of();
            columns.add(x);
        }
        columns.sort(Float::compare);
        return columns;
    }
}
