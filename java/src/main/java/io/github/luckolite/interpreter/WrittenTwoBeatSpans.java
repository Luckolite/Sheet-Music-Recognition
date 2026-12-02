// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;

/** A complete grand staff can prove local two-quarter spans without a meter glyph. */
final class WrittenTwoBeatSpans {
    private static final float CHORD = .02f;

    private WrittenTwoBeatSpans() {}

    static void apply(ScorePageInterpretation score, ScoreMeterChange initialMeter,
            byte[] gray, byte[] source, int width, int height, float[] spans) {
        if (initialMeter.numerator() != 4 || initialMeter.denominator() != 4
                || !score.meterChanges().isEmpty() || spans.length < 4
                || gray == null || source == null || gray.length != (long) width * height
                || source.length != gray.length) return;
        var regions = score.measures();
        var bars = new ArrayList<List<ScoreNoteEvent>>(spans.length);
        for (int i = 0; i < spans.length; i++) bars.add(new ArrayList<>());
        for (var note : score.notes())
            if (note.measureIndex() >= 0 && note.measureIndex() < bars.size())
                bars.get(note.measureIndex()).add(note);
        var restBars = new BitSet(spans.length);
        for (var rest : score.rests()) restBars.set(rest.measureIndex());

        for (int start = 0; start < spans.length; ) {
            int end = start + 1;
            while (end < spans.length && WrittenThreeBeatSpans.sameRow(regions.get(end - 1), regions.get(end)))
                end++;
            int musicEnd = end;
            // A narrow note-free box after a divider can contain a courtesy signature.
            if (end - start > 4 && bars.get(end - 1).isEmpty()
                    && widthOf(regions.get(end - 1)) < widthOf(regions.get(end - 2)) * .45f)
                musicEnd--;
            if (musicEnd - start >= 4 && qualifies(score, bars, restBars, spans, start, musicEnd, end,
                    gray, source, width, height))
                Arrays.fill(spans, start, musicEnd, 2);
            start = end;
        }
    }

    private static float widthOf(MeasureRegion bar) {
        return bar.right() - bar.left();
    }

    private static boolean qualifies(ScorePageInterpretation score, List<List<ScoreNoteEvent>> bars,
            BitSet restBars, float[] spans, int start, int musicEnd, int end,
            byte[] gray, byte[] source, int width, int height) {
        var regions = score.measures();
        int verifiedSustains = 0;
        for (int i = start; i < musicEnd; i++) {
            var notes = bars.get(i);
            if (spans[i] != 4 || restBars.get(i) || notes.stream().anyMatch(n -> !ordinary(n)))
                return false;
            var upper = lane(notes, 0);
            var lower = lane(notes, 1);
            if (upper.isEmpty() || lower.isEmpty()
                    || upper.get(0).positionInMeasure() > .22f
                    || Math.abs(upper.get(0).positionInMeasure() - lower.get(0).positionInMeasure()) > CHORD)
                return false;
            var bar = regions.get(i);
            if (i == start) {
                if (!dottedOpening(upper) || !dottedOpening(lower)) return false;
            } else {
                var attacks = upperAttacks(upper);
                if (attacks.isEmpty() || !supportsLowerLane(lower, attacks)) return false;
                if (visibleOpeningHalfDyad(lower, bar, gray, source, width, height))
                    verifiedSustains++;
            }
        }
        if (verifiedSustains < 2 || !hasRepeatedTwoRailGroups(score, start + 1, musicEnd))
            return false;
        for (int i = start; i < musicEnd - 1; i++) {
            var bar = regions.get(i);
            var next = regions.get(i + 1);
            if (!WrittenThreeBeatSpans.separator(bar, (bar.right() + next.left()) * .5f,
                    gray, source, width, height)) return false;
        }
        var last = regions.get(musicEnd - 1);
        float edge = musicEnd < end
                ? (last.right() + regions.get(musicEnd).left()) * .5f
                : last.right();
        return WrittenThreeBeatSpans.separator(last, edge, gray, source, width, height);
    }

    private static boolean ordinary(ScoreNoteEvent n) {
        return n.staffCount() == 2 && n.kind() == ScoreNoteEvent.Kind.PITCHED
                && n.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && !n.crossStaffBeam() && n.tupletDivisor() == 1
                && n.leadingRestBeats() == 0 && n.followingRestBeats() == 0
                && (n.articulations() & NoteOrnament.GRACE) == 0
                && NoteOrnament.tremoloBeams(n.articulations()) == 0;
    }

    private static List<ScoreNoteEvent> lane(List<ScoreNoteEvent> notes, int staff) {
        return notes.stream().filter(n -> n.staffIndex() == staff)
                .sorted(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure)).toList();
    }

    private static boolean dottedOpening(List<ScoreNoteEvent> notes) {
        float first = notes.get(0).positionInMeasure();
        int headCount = 0, dots = 0;
        while (headCount < notes.size() && notes.get(headCount).positionInMeasure() - first <= CHORD) {
            var n = notes.get(headCount++);
            if (n.beamCount() != 0 || n.unbeamedDurationBeats() != 1 || n.augmentationDots() > 1)
                return false;
            dots += n.augmentationDots();
        }
        if (headCount < 2 || dots * 4 < headCount * 3 || notes.size() - headCount < 2) return false;
        float closing = notes.get(headCount).positionInMeasure();
        return closing >= .50f && notes.subList(headCount, notes.size()).stream().allMatch(n ->
                n.positionInMeasure() - closing <= CHORD && n.beamCount() == 1 && n.augmentationDots() == 0);
    }

    /** Complete one-voice upper lane containing seven or eight distinct attacks. */
    private static List<Attack> upperAttacks(List<ScoreNoteEvent> notes) {
        var attacks = new ArrayList<Attack>();
        double elapsed = 0;
        for (var note : notes) {
            int beams = note.beamCount();
            if (note.augmentationDots() != 0 || beams < 1 || beams > 2 || note.stemDirection() == 0)
                return List.of();
            double duration = beams == 1 ? .5 : .25;
            if (!attacks.isEmpty()) {
                var last = attacks.get(attacks.size() - 1);
                if (note.positionInMeasure() - last.position() <= CHORD) {
                    if (attacks.size() != 1 || duration != last.duration()) return List.of();
                    continue;
                }
            }
            attacks.add(new Attack(note.positionInMeasure(), elapsed, duration));
            elapsed += duration;
        }
        return elapsed == 2 && attacks.size() >= 7
                && attacks.get(attacks.size() - 1).position() >= .70f ? attacks : List.of();
    }

    private record Attack(float position, double start, double duration) {}

    private static boolean half(ScoreNoteEvent note) {
        return note.beamCount() == 0 && note.unbeamedDurationBeats() == 2 && note.augmentationDots() == 0;
    }

    private static boolean supportsLowerLane(List<ScoreNoteEvent> notes, List<Attack> upper) {
        float first = upper.get(0).position();
        int halfHeads = 0;
        int pitch = Integer.MIN_VALUE;
        for (var note : notes) {
            if (half(note)) {
                if (Math.abs(note.positionInMeasure() - first) > CHORD || note.staffStep() == pitch)
                    return false;
                pitch = note.staffStep();
                halfHeads++;
            } else {
                double duration = ScoreNoteTiming.writtenDurationBeats(note);
                if (duration <= 0 || duration > 1 || upper.stream().noneMatch(a ->
                        Math.abs(a.position() - note.positionInMeasure()) <= CHORD
                                && a.start() + duration <= 2)) return false;
            }
        }
        return halfHeads == 2;
    }

    private static boolean visibleOpeningHalfDyad(List<ScoreNoteEvent> lower, MeasureRegion bar,
            byte[] gray, byte[] source, int width, int height) {
        float gap = (bar.bottom() - bar.top()) * height / 20;
        if (gap < 9 || gap > 27) return false;
        for (var note : lower) {
            if (!half(note)) continue;
            float x = (bar.left() + note.positionInMeasure() * widthOf(bar)) * width;
            float y = note.pageY() * height;
            if (!PrintedCadenceDurations.hollowPocket(gray, width, height, x, y, gap)
                    || !PrintedCadenceDurations.hollowPocket(source, width, height, x, y, gap))
                return false;
        }
        return true;
    }

    private static boolean hasRepeatedTwoRailGroups(ScorePageInterpretation score, int start, int end) {
        int[] groups = new int[end - start];
        var notes = score.notes();
        for (var group : score.beamSource().resolve().groups()) {
            if (!group.source().bridges().equals(List.of(3, 3, 3))
                    || group.columns().stream().anyMatch(c -> !c.usable() || c.owners().size() != 1))
                continue;
            int bar = notes.get(group.columns().get(0).owners().get(0)).measureIndex();
            if (bar < start || bar >= end || group.columns().stream().map(c -> notes.get(c.owners().get(0)))
                    .anyMatch(n -> n.staffIndex() != 0 || n.measureIndex() != bar)) continue;
            groups[bar - start]++;
        }
        return Arrays.stream(groups).filter(count -> count == 2).count() >= 2;
    }
}
