// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Two bass quartets with a shared opening shaft below a complete eighth/quarter/eighth. */
final class OpeningDyadQuartets {
    private OpeningDyadQuartets() {}

    private record Figure(List<ScoreNoteEvent> bass, List<ScoreNoteEvent> upper) {}

    static boolean proves(List<MeasureRegion> regions, List<ScoreNoteEvent> notes,
            int measure, int rowStart, int rowEnd, byte[] prepared, byte[] original,
            int width, int height) {
        var f = figure(notes);
        if (f == null) return false;
        var bar = regions.get(measure);
        if (bar.cadenceQuarterBeats() != 0) return false;
        float left = measure == rowStart ? bar.left() : (regions.get(measure - 1).right() + bar.left()) * .5f;
        float right = measure + 1 == rowEnd ? bar.right() : (bar.right() + regions.get(measure + 1).left()) * .5f;
        if (!WrittenThreeBeatSpans.separator(bar, left, prepared, original, width, height)
                || !WrittenThreeBeatSpans.separator(bar, right, prepared, original, width, height)) return false;
        // The upper head of the opening dyad is closest to its common beam shaft.
        var first = f.bass().get(0);
        var second = f.bass().get(1);
        var high = first.pageY() < second.pageY() ? first : second;
        var low = high == first ? second : first;
        var attacks = new ArrayList<>(f.bass());
        attacks.remove(low);
        float gap = ShortSixteenthMeasure.sourceSteepUpwardQuartets(attacks, bar, original, width, height);
        if (gap == 0 || ShortSixteenthMeasure.sourceSteepUpwardQuartets(attacks, bar, prepared, width, height) == 0
                || !WrittenTwoBeatSpans.contrastedDivider(bar, right, original, width, height, gap))
            return false;
        return witnessed(f, high, low, bar, original, width, height, gap)
                && witnessed(f, high, low, bar, prepared, width, height, gap);
    }

    private static boolean witnessed(Figure f, ScoreNoteEvent high, ScoreNoteEvent low,
            MeasureRegion bar, byte[] ink, int width, int height, float gap) {
        var a = stem(high, bar, ink, width, height, gap);
        var b = stem(low, bar, ink, width, height, gap);
        if (a == null || b == null || Math.abs(a.x() - b.x()) > .15f * gap
                || Math.abs(a.endY() - b.endY()) > .22f * gap) return false;
        var left = f.upper().get(0);
        var quarter = f.upper().get(1);
        var right = f.upper().get(2);
        return downFlag(left, bar, ink, width, height, gap)
                && downFlag(right, bar, ink, width, height, gap)
                && stem(quarter, bar, ink, width, height, gap) != null
                && !downFlag(quarter, bar, ink, width, height, gap);
    }

    private static PairedTremoloInk.Stem stem(ScoreNoteEvent note, MeasureRegion bar, byte[] ink,
            int width, int height, float gap) {
        return PairedTremoloInk.stem(ink, width, height, x(note, bar, width), note.pageY() * height,
                gap, note.stemDirection(), 165);
    }

    private static boolean downFlag(ScoreNoteEvent note, MeasureRegion bar, byte[] ink,
            int width, int height, float gap) {
        return DownFlagBranchOwnership.provesDownFlag(ink, width, height,
                new NoteSlideDetector.Head(x(note, bar, width), note.pageY() * height, gap,
                        note.staffIndex(), note.measureIndex()));
    }

    private static float x(ScoreNoteEvent note, MeasureRegion bar, int width) {
        return (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * width;
    }

    /** Apply only after the effective written meter establishes a two-beat bar. */
    static Map<ScoreNoteEvent, Double> onsets(ScorePageInterpretation score) {
        var byBar = new HashMap<Integer, List<ScoreNoteEvent>>();
        for (var note : score.notes())
            byBar.computeIfAbsent(note.measureIndex(), ignored -> new ArrayList<>()).add(note);
        for (var rest : score.rests()) byBar.remove(rest.measureIndex());
        if (score.openingPickup()) byBar.remove(0);
        var onsets = new IdentityHashMap<ScoreNoteEvent, Double>();
        for (var bar : byBar.values()) {
            var f = figure(bar);
            if (f == null) continue;
            var bass = f.bass();
            for (int i = 0; i < bass.size(); i++)
                onsets.put(bass.get(i), Math.max(0, i - 1) * .25);
        }
        return onsets;
    }

    private static Figure figure(List<ScoreNoteEvent> notes) {
        if (notes.size() != 13) return null;
        var bass = new ArrayList<ScoreNoteEvent>();
        var upper = new ArrayList<ScoreNoteEvent>();
        ScoreNoteEvent grace = null;
        for (var n : notes) {
            if (n.kind() != ScoreNoteEvent.Kind.PITCHED || n.staffCount() != 2 || n.crossStaffBeam()
                    || n.stemDirection() == 0 && n.staffIndex() == 0 || n.tiedFromPrevious()
                    || n.boundaryTies() != 0 || n.augmentationDots() != 0 || n.tupletDivisor() != 1
                    || n.tupletNormalNotes() != 1 || n.leadingRestBeats() != 0 || n.followingRestBeats() != 0
                    || NoteOrnament.tremoloBeams(n.articulations()) != 0) return null;
            if ((n.articulations() & NoteOrnament.GRACE) != 0) {
                if (n.staffIndex() != 0 || grace != null) return null;
                grace = n;
            } else if (n.visualSize() != ScoreNoteEvent.VisualSize.FULL) return null;
            else if (n.staffIndex() == 0) upper.add(n);
            else if (n.staffIndex() == 1) bass.add(n);
            else return null;
        }
        if (grace == null || bass.size() != 9 || upper.size() != 3
                || bass.stream().anyMatch(n -> n.beamCount() != 2 || n.stemDirection() < 0
                        || n.clefBottomDiatonic() != bass.get(0).clefBottomDiatonic())) return null;
        var order = Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure);
        bass.sort(order);
        upper.sort(order);
        var a = bass.get(0);
        var b = bass.get(1);
        double start = a.positionInMeasure(), last = bass.get(8).positionInMeasure();
        double step = (last - start) / 7;
        if (start > .20 || last < .87 || step < .09 || step > .14
                || b.positionInMeasure() - start > .018 || Math.abs(a.staffStep() - b.staffStep()) != 2
                || a.stemDirection() != 1 || b.stemDirection() != 1
                || grace.positionInMeasure() >= start || start - grace.positionInMeasure() > step * 1.2)
            return null;
        for (int i = 2; i < bass.size(); i++) {
            double dx = bass.get(i).positionInMeasure() - bass.get(i - 1).positionInMeasure();
            if (dx < .65 * step || dx > 1.5 * step) return null;
        }
        for (int i = 0; i < upper.size(); i++) {
            var n = upper.get(i);
            double nominal = ScoreNoteTiming.writtenDurationBeats(n);
            if (n.stemDirection() != -1 || nominal != (i == 1 ? 1 : .5)
                    || n.beamCount() != (i == 1 ? 0 : 1)
                    || Math.abs(n.positionInMeasure() - bass.get(i == 0 ? 0 : i == 1 ? 3 : 7).positionInMeasure())
                            > .065) return null;
        }
        return new Figure(bass, upper);
    }
}
