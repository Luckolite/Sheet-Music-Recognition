// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** A lower voice with alternating detached dyads and eighth rests proves a short local clock. */
final class WrittenAlternatingRestSpans {
    private WrittenAlternatingRestSpans() {}

    private record Dyads(float first, float second, double duration, List<ScoreNoteEvent> heads) {}

    static int prove(ScorePageInterpretation score, List<List<ScoreNoteEvent>> bars,
            float[] spans, int start, int end, int rowEnd, byte[] gray, byte[] source, int width, int height) {
        if (end - start < 4) return 0;
        int count = bars.get(start).stream().mapToInt(ScoreNoteEvent::staffCount).max().orElse(0);
        if (count < 2 || count > 3) return 0;
        var figures = new ArrayList<Dyads>();
        int supportingUpper = 0;
        for (int bar = start; bar < end; bar++) {
            if (spans[bar] != 4) return 0;
            var lower = new ArrayList<ScoreNoteEvent>();
            for (var note : bars.get(bar))
                if (note.staffCount() == count && note.staffIndex() == count - 1) lower.add(note);
            var figure = dyads(lower);
            if (figure == null || !figures.isEmpty() && figures.get(0).duration() != figure.duration()) return 0;
            figures.add(figure);
            if (upperRests(score.rests(), bar, count, figure)) supportingUpper++;
        }
        if (supportingUpper < 2 || supportingUpper * 2 < end - start) return 0;
        var regions = score.measures();
        for (int bar = start; bar < end; bar++) {
            var region = regions.get(bar);
            float cut = bar + 1 == rowEnd ? region.right() : (region.right() + regions.get(bar + 1).left()) * .5f;
            if (!WrittenThreeBeatSpans.separator(region, cut, gray, source, width, height)) return 0;
        }
        var original = printedRests(score, figures, count, start, end, source, width, height);
        if (original.isEmpty()) return 0;
        var corrected = gray == source ? original : printedRests(score, figures, count, start, end, gray, width, height);
        if (corrected.size() != original.size()) return 0;
        for (int i = 0; i < original.size(); i++) {
            var a = original.get(i);
            var b = corrected.get(i);
            if (a.measureIndex() != b.measureIndex() || Math.abs(a.positionInMeasure() - b.positionInMeasure()) > .016f
                    || Math.abs(a.pageY() - b.pageY()) * height > .22f * a.pageHeight() * height) return 0;
        }
        return (int) (2 * figures.get(0).duration() + 1);
    }

    private static Dyads dyads(List<ScoreNoteEvent> lane) {
        if (lane.size() != 4 || lane.stream().anyMatch(n -> n.kind() != ScoreNoteEvent.Kind.PITCHED
                || n.visualSize() != ScoreNoteEvent.VisualSize.FULL || n.crossStaffBeam()
                || n.tupletDivisor() != 1 || n.augmentationDots() != 0 || n.tiedFromPrevious()
                || n.boundaryTies() != 0 || n.stemDirection() < 0
                || (n.articulations() & NoteOrnament.GRACE) != 0)) return null;
        lane.sort(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure));
        var a = lane.get(0);
        var b = lane.get(2);
        float x = a.positionInMeasure(), y = b.positionInMeasure();
        if (x > .19f || y < .46f || y > .65f || y - x < .40f || y - x > .57f) return null;
        for (int i = 0; i < 4; i += 2) {
            var left = lane.get(i);
            var right = lane.get(i + 1);
            if (right.positionInMeasure() - left.positionInMeasure() > .018f
                    || Math.abs(left.staffStep() - right.staffStep()) < 4
                    || left.stemDirection() == 0 && right.stemDirection() == 0) return null;
        }
        double duration = literal(a);
        return Double.isFinite(duration) && lane.stream().allMatch(n -> literal(n) == duration)
                ? new Dyads(x, y, duration, lane) : null;
    }

    private static double literal(ScoreNoteEvent note) {
        if (note.beamCount() == 1) return .5;
        return note.beamCount() == 0 && note.unbeamedDurationBeats() == 1 ? 1 : Double.NaN;
    }

    private static boolean upperRests(List<ScoreRestEvent> rests, int bar, int count, Dyads figure) {
        boolean first = false, second = false;
        for (var rest : rests) {
            if (rest.measureIndex() != bar || rest.staffCount() != count || rest.staffIndex() != count - 2
                    || rest.kind() != ScoreRestEvent.Kind.LITERAL || rest.durationBeats() != .25) continue;
            first |= Math.abs(rest.positionInMeasure() - figure.first()) <= .045f;
            second |= Math.abs(rest.positionInMeasure() - figure.second()) <= .065f;
        }
        return first && second;
    }

    private static List<ScoreRestEvent> printedRests(ScorePageInterpretation score, List<Dyads> figures,
            int count, int start, int end, byte[] plane, int width, int height) {
        RawStaffLineDetector.StaffLines owner = null;
        for (var physical : RawStaffLineDetector.detect(plane, width, height)) {
            float gap = physical.gap();
            if (gap < 9 || gap > 28) continue;
            if (figures.stream().anyMatch(dyads -> dyads.heads().stream().anyMatch(
                    n -> Math.abs(n.pageY() * height + n.staffStep() * gap * .5f - physical.bottom())
                            > gap * .65f))) continue;
            if (owner != null) return List.of();
            owner = physical;
        }
        if (owner == null) return List.of();
        var frame = new SixteenthRestDetector.Staff(owner.top(), owner.bottom(), owner.gap(), count - 1, count);
        var rests = SixteenthRestDetector.detect(plane, width, height, score.measures(), List.of(frame), score.notes())
                .stream().filter(r -> r.measureIndex() >= start && r.measureIndex() < end)
                .sorted(Comparator.comparingInt(ScoreRestEvent::measureIndex)
                        .thenComparingDouble(ScoreRestEvent::positionInMeasure)).toList();
        if (rests.size() != 2 * figures.size()) return List.of();
        for (int i = 0; i < figures.size(); i++) {
            var figure = figures.get(i);
            var first = rests.get(2 * i);
            var second = rests.get(2 * i + 1);
            if (!eighth(first, start + i) || !eighth(second, start + i)
                    || first.positionInMeasure() <= figure.first() + .19f
                    || first.positionInMeasure() >= figure.second() - .10f
                    || second.positionInMeasure() <= figure.second() + .19f
                    || second.positionInMeasure() >= .96f
                    || Math.abs(second.positionInMeasure() - first.positionInMeasure()
                            - (figure.second() - figure.first())) > .14f) return List.of();
        }
        return rests;
    }

    private static boolean eighth(ScoreRestEvent rest, int measure) {
        return rest.measureIndex() == measure && rest.kind() == ScoreRestEvent.Kind.LITERAL
                && rest.durationBeats() == .5;
    }
}
