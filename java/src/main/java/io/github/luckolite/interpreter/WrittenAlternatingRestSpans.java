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

    record RestPair(int bar, float first, float second, boolean bothAttacks) {}

    /** Use a recognized eighth rest as a shape reference for the same repeated printed figure. */
    static boolean repeatedUpperRests(ScorePageInterpretation score, List<RestPair> run,
            byte[] gray, byte[] source, int width, int height) {
        var original = restReference(score, run, source, width, height);
        if (original == null) return false;
        var decoder = gray == source ? original : restReference(score, run, gray, width, height);
        if (decoder == null) return false;
        for (var seed : original.rests()) {
            var paired = decoder.rests().stream().filter(r -> r.measureIndex() == seed.measureIndex()
                    && Math.abs(r.positionInMeasure() - seed.positionInMeasure()) <= .025f).findFirst().orElse(null);
            if (paired == null) continue;
            var region = score.measures().get(seed.measureIndex());
            var rawShape = restShape(source, width, height, original.frame(), xAt(region, seed.positionInMeasure(), width));
            var decoderShape = gray == source ? rawShape : restShape(gray, width, height, decoder.frame(),
                    xAt(region, paired.positionInMeasure(), width));
            if (rawShape == null || decoderShape == null) continue;
            boolean complete = true;
            for (var bar : run) {
                var measure = score.measures().get(bar.bar());
                for (float rest : new float[] {bar.first(), bar.second()}) {
                    int x = xAt(measure, rest, width);
                    int[] a = matchingRest(source, width, height, x, original.frame(), rawShape);
                    int[] b = gray == source ? a : matchingRest(gray, width, height, x, decoder.frame(), decoderShape);
                    if (a == null || b == null || Math.abs(a[0] - b[0]) > original.frame().gap() * .24f
                            || Math.abs(a[1] - b[1]) > original.frame().gap() * .24f) {
                        complete = false;
                        break;
                    }
                }
                if (!complete) break;
            }
            if (complete) return true;
        }
        return false;
    }

    private record RestReference(SixteenthRestDetector.Staff frame, List<ScoreRestEvent> rests) {}

    private static RestReference restReference(ScorePageInterpretation score, List<RestPair> run,
            byte[] plane, int width, int height) {
        int firstBar = run.get(0).bar(), lastBar = run.get(run.size() - 1).bar();
        var heads = score.notes().stream().filter(n -> n.staffIndex() == 0
                && n.measureIndex() >= firstBar && n.measureIndex() <= lastBar).toList();
        SixteenthRestDetector.Staff staff = null;
        for (var physical : RawStaffLineDetector.detect(plane, width, height)) {
            float gap = physical.gap();
            if (gap < 9 || gap > 27 || heads.stream().anyMatch(n -> Math.abs(n.pageY() * height
                    + n.staffStep() * gap * .5f - physical.bottom()) > gap * .80f)) continue;
            if (staff != null) return null;
            staff = new SixteenthRestDetector.Staff(physical.top(), physical.bottom(), gap, 0, 2);
        }
        if (staff == null) return null;
        var found = SixteenthRestDetector.detect(plane, width, height, score.measures(), List.of(staff), score.notes())
                .stream().filter(r -> run.stream().anyMatch(bar -> eighth(r, bar.bar())
                        && (Math.abs(r.positionInMeasure() - bar.first()) < .035f
                        || Math.abs(r.positionInMeasure() - bar.second()) < .035f))).toList();
        return found.isEmpty() ? null : new RestReference(staff, found);
    }

    private record RestShape(long[] ink, boolean[] rules, int inset) {}

    private static RestShape restShape(byte[] plane, int width, int height, SixteenthRestDetector.Staff staff, int x) {
        float gap = staff.gap();
        int radius = Math.round(gap * 1.12f), first = Math.round(gap * .76f), last = Math.round(gap * 3.25f);
        int top = Math.round(staff.top());
        if (x - radius - gap < 0 || x + radius + gap >= width || top + first < 0 || top + last >= height) return null;
        long[] ink = new long[last - first + 1];
        boolean[] rules = new boolean[ink.length];
        int pixels = 0;
        for (int i = 0; i < ink.length; i++) {
            int y = top + first + i;
            rules[i] = staffRule(plane, width, x, y, staff, radius);
            ink[i] = darkRestRow(plane, width, x, y, radius);
            if (!rules[i]) pixels += Long.bitCount(ink[i]);
        }
        return pixels >= gap * gap * .54f ? new RestShape(ink, rules, first) : null;
    }

    private static int[] matchingRest(byte[] plane, int width, int height, int x,
            SixteenthRestDetector.Staff staff, RestShape shape) {
        float gap = staff.gap();
        int radius = Math.round(gap * 1.12f), top = Math.round(staff.top());
        int horizontal = Math.round(gap * .42f), vertical = Math.round(gap * .23f);
        if (x - radius - horizontal - gap < 0 || x + radius + horizontal + gap >= width
                || top + shape.inset() - vertical < 0
                || top + shape.inset() + shape.ink().length + vertical >= height) return null;
        double best = .84;
        int bestX = 0, bestY = 0;
        boolean found = false;
        for (int dx = -horizontal; dx <= horizontal; dx++) {
            for (int dy = -vertical; dy <= vertical; dy++) {
                int overlap = 0, ink = 0, observed = 0;
                for (int i = 0; i < shape.ink().length; i++) {
                    int y = top + shape.inset() + i + dy;
                    if (shape.rules()[i] || staffRule(plane, width, x + dx, y, staff, radius)) continue;
                    long row = darkRestRow(plane, width, x + dx, y, radius);
                    observed += Long.bitCount(shape.ink()[i]);
                    overlap += Long.bitCount(row & shape.ink()[i]);
                    ink += Long.bitCount(row) + Long.bitCount(shape.ink()[i]);
                }
                if (observed < gap * gap * .42f || 2 * overlap <= ink * best) continue;
                best = 2 * overlap / (double) ink;
                bestX = dx;
                bestY = dy;
                found = true;
            }
        }
        return found ? new int[] {bestX, bestY} : null;
    }

    private static boolean staffRule(byte[] plane, int width, int x, int y,
            SixteenthRestDetector.Staff staff, int radius) {
        float gap = staff.gap();
        float line = (y - Math.round(staff.top())) / gap;
        if (Math.abs(line - Math.round(line)) > .23f) return false;
        int reach = Math.round(gap * .54f), edge = Math.max(1, radius - 2);
        int dark = 0, row = y * width;
        for (int dx = edge + 1; dx <= edge + reach; dx++) {
            if ((plane[row + x - dx] & 255) < 165) dark++;
            if ((plane[row + x + dx] & 255) < 165) dark++;
        }
        return dark >= reach * .62f;
    }

    private static long darkRestRow(byte[] plane, int width, int x, int y, int radius) {
        int at = y * width + x - radius;
        long bits = 0;
        for (int offset = 0; offset <= radius * 2; offset++)
            if ((plane[at + offset] & 255) < 170) bits |= 1L << offset;
        return bits;
    }

    private static int xAt(MeasureRegion bar, float position, int width) {
        return Math.round((bar.left() + position * (bar.right() - bar.left())) * width);
    }


    private static boolean eighth(ScoreRestEvent rest, int measure) {
        return rest.measureIndex() == measure && rest.kind() == ScoreRestEvent.Kind.LITERAL
                && rest.durationBeats() == .5;
    }
}
