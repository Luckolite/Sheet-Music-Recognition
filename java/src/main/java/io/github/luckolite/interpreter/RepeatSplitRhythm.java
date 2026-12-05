// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntToDoubleFunction;

/** Complementary written fragments on either side of a proved double-sided repeat. */
final class RepeatSplitRhythm {
    private static final String OPENING_WITNESS = "printed-repeat-start:v1:";

    private RepeatSplitRhythm() {}

    static Map<Integer, Double> spans(ScorePageInterpretation score, IntToDoubleFunction nominal) {
        var starts = new HashMap<Integer, List<ScoreExpressiveEvent.Evidence>>();
        for (var direction : score.playbackDirections()) {
            if (direction.kind() == ScorePlaybackDirection.Kind.REPEAT_START
                    && direction.details().quarterBeatOffset() == 0)
                starts.computeIfAbsent(direction.measureBoundary(), ignored -> new ArrayList<>())
                        .addAll(direction.details().evidence());
        }
        // An opening half can be optically proven before its later repeat end is available.
        for (var event : score.expressiveEvents()) {
            if (event.kind() != ScoreExpressiveEvent.Kind.UNRESOLVED_DIRECTION || event.start().isEmpty())
                continue;
            var start = event.start().get();
            if (start.quarterBeatOffset() != 0) continue;
            for (var evidence : event.evidence())
                if (evidence.sourceId().startsWith(OPENING_WITNESS))
                    starts.computeIfAbsent(start.measureIndex(), ignored -> new ArrayList<>()).add(evidence);
        }
        var spans = new HashMap<Integer, Double>();
        for (var end : score.playbackDirections()) {
            int boundary = end.measureBoundary();
            if (end.kind() != ScorePlaybackDirection.Kind.REPEAT_END || end.details().quarterBeatOffset() != 0
                    || !starts.containsKey(boundary) || boundary < 1 || boundary >= score.measures().size()
                    || nominal.applyAsDouble(boundary - 1) != 3 || nominal.applyAsDouble(boundary) != 3)
                continue;
            var left = score.measures().get(boundary - 1);
            var right = score.measures().get(boundary);
            float leftWidth = left.right() - left.left(), rightWidth = right.right() - right.left();
            if (!WrittenThreeBeatSpans.sameRow(left, right) || !(rightWidth > 0 && rightWidth <= leftWidth * .68f)
                    || left.cadenceQuarterBeats() != 0 || right.cadenceQuarterBeats() != 0) continue;
            boolean shared = end.details().evidence().stream().anyMatch(backward -> backward.staffCount() == 1
                    && Math.abs(backward.visualX() - left.right()) <= rightWidth * .28f
                    && Math.abs(backward.visualX() - right.left()) <= rightWidth * .28f
                    && starts.get(boundary).stream().anyMatch(forward -> forward.staffCount() == 1
                            && forward.pageIndex() == backward.pageIndex()
                            && forward.visualX() == backward.visualX()));
            if (!shared || !provedContents(score, boundary)) continue;
            spans.put(boundary - 1, 2.5);
            spans.put(boundary, .5);
        }
        return Map.copyOf(spans);
    }

    private static boolean provedContents(ScorePageInterpretation score, int following) {
        ScoreNoteEvent first = null, second = null;
        for (var note : score.notes()) {
            if (note.measureIndex() != following - 1 && note.measureIndex() != following) continue;
            if (note.kind() != ScoreNoteEvent.Kind.PITCHED || note.staffCount() != 1
                    || note.leadingRestBeats() != 0 || note.augmentationDots() != 0
                    || note.tupletDivisor() != 1 || note.tupletNormalNotes() != 1
                    || note.tiedFromPrevious() || note.boundaryTies() != 0) return false;
            if (note.measureIndex() == following) {
                if (second != null) return false;
                second = note;
            } else {
                if (first != null) return false;
                first = note;
            }
        }
        if (first == null || second == null || first.beamCount() != 0 || first.unbeamedDurationBeats() != 1
                || first.followingRestBeats() != 1.5 || first.positionInMeasure() > .28f
                || second.beamCount() != 1 || second.unbeamedDurationBeats() != 0
                || second.followingRestBeats() != 0 || second.positionInMeasure() > .85f) return false;
        var rests = new ArrayList<ScoreRestEvent>(2);
        for (var rest : score.rests()) {
            if (rest.measureIndex() == following) return false;
            if (rest.measureIndex() == following - 1) rests.add(rest);
        }
        rests.sort(java.util.Comparator.comparingDouble(ScoreRestEvent::positionInMeasure));
        return rests.size() == 2
                && rests.get(0).kind() == ScoreRestEvent.Kind.LITERAL
                && rests.get(1).kind() == ScoreRestEvent.Kind.LITERAL
                && rests.get(0).staffCount() == 1 && rests.get(1).staffCount() == 1
                && rests.get(0).durationBeats() == .5 && rests.get(1).durationBeats() == 1
                && first.positionInMeasure() < rests.get(0).positionInMeasure()
                && rests.get(0).positionInMeasure() < rests.get(1).positionInMeasure();
    }
}
