// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** A long phrase can cross the rail of an independently printed triplet bracket. */
final class BracketCrossingPhrase {
    private static final int DARK = 155;

    private BracketCrossingPhrase() {}

    static ScorePageInterpretation append(ScorePageInterpretation score, int page, byte[] original,
            byte[] prepared, byte[] labels, int width, int height) {
        if (page < 0 || original == null || prepared == null || labels == null || original == prepared
                || original.length != (long) width * height || original.length != prepared.length
                || labels.length != original.length) return score;
        var source = score.slurSource();
        var notes = score.notes();
        if (notes.size() < 7 || source.noteOrigins().size() != notes.size()) return score;
        var bars = score.measures();
        var heads = PrintedSlurContext.geometryHeads(notes, bars, width, height);
        var groups = new ArrayList<List<PrintedSlurOwners.GeometryHead>>(bars.size());
        for (int m = 0; m < bars.size(); m++) groups.add(new ArrayList<>());
        for (var head : heads) groups.get(notes.get(head.owner()).measureIndex()).add(head);
        var spans = new ArrayList<>(source.spans());
        var candidates = new ArrayList<>(source.candidates());
        int remaining = 16;
        for (int m = 0; m < groups.size(); m++) {
            var row = groups.get(m);
            if (row.size() != 7) continue;
            row.sort(Comparator.comparingDouble(PrintedSlurOwners.GeometryHead::x));
            if (!writtenPattern(row, notes)) continue;
            final int measure = m;
            if (score.rests().stream().anyMatch(rest -> rest.measureIndex() == measure)) continue;
            var a = row.get(0);
            var b = row.get(6);
            var start = source.noteOrigins().get(a.owner()).orElse(null);
            var end = source.noteOrigins().get(b.owner()).orElse(null);
            if (start == null || end == null || start.pageIndex() != page || end.pageIndex() != page
                    || start.noteIndex() >= end.noteIndex()
                    || spans.stream().anyMatch(s -> s.start().equals(start) && s.end().equals(end)))
                continue;
            float gap = (bars.get(m).bottom() - bars.get(m).top()) * height / 9.2f;
            float span = b.x() - a.x();
            if (gap < 12 || gap > 23 || span < gap * 21 || span > gap * 32) continue;
            if (--remaining < 0) return score;
            var track = refit(row, notes, original, prepared, width, height, gap);
            if (track == null) continue;
            gap = track.at(row.get(3).x())[1];
            if (!bracket(row, 1, prepared, original, width, height, gap)
                    || !bracket(row, 4, prepared, original, width, height, gap)) continue;
            var raw = prove(original, labels, width, height, row, track, gap);
            var gray = prove(prepared, labels, width, height, row, track, gap);
            if (!samePhrase(raw, gray)) continue;
            var pending = candidates.stream().filter(s -> s.start().equals(start) && s.end().equals(end)).toList();
            if (pending.size() > 1 || !pending.isEmpty()
                    && (pending.get(0).placement() != ScoreSlurSpan.Placement.ABOVE
                        || pending.get(0).lineType() != ScoreSlurSpan.LineType.SOLID)) continue;
            String id = pending.isEmpty() ? "printed-bracket-phrase:" + page + ":" + start.noteIndex()
                    : pending.get(0).id();
            var arc = new ScoreSlurSpan.ArcEvidence(page, raw.start().x() / (float) width,
                    raw.start().y() / height, raw.end().x() / (float) width, raw.end().y() / height);
            spans.add(new ScoreSlurPages.Span(id, start, end, ScoreSlurSpan.Placement.ABOVE,
                    ScoreSlurSpan.LineType.SOLID, List.of(arc)));
            candidates.removeAll(pending);
        }
        return spans.size() == source.spans().size() ? score
                : score.withSlurSource(new ScoreSlurSource(spans, source.noteOrigins(), candidates));
    }

    private static boolean writtenPattern(List<PrintedSlurOwners.GeometryHead> row, List<ScoreNoteEvent> notes) {
        var first = notes.get(row.get(0).owner());
        var tied = notes.get(row.get(1).owner());
        if (first.staffStep() != tied.staffStep() || first.clefBottomDiatonic() != tied.clefBottomDiatonic()
                || !tied.tiedFromPrevious() || first.unbeamedDurationBeats() != 2
                || notes.get(row.get(6).owner()).tiedFromPrevious()) return false;
        for (int i = 0; i < row.size(); i++) {
            var head = row.get(i);
            var note = notes.get(head.owner());
            if (head.grace() || head.staffCount() != 1 || note.stemDirection() != -1
                    || note.kind() != ScoreNoteEvent.Kind.PITCHED || note.crossStaffBeam()
                    || note.beamCount() != 0 || note.augmentationDots() != 0
                    || i > 0 && note.unbeamedDurationBeats() != 1) return false;
        }
        return true;
    }

    private static boolean bracket(List<PrintedSlurOwners.GeometryHead> row, int start, byte[] prepared,
            byte[] original, int width, int height, float gap) {
        var a = row.get(start);
        var b = row.get(start + 1);
        var c = row.get(start + 2);
        float y = Math.min(a.y(), Math.min(b.y(), c.y()));
        return b.x() - a.x() >= gap * 2.5f && c.x() - b.x() >= gap * 2.5f
                && Math.abs(b.x() - (a.x() + c.x()) * .5f) <= gap * .7f
                && PrintedQuarterTriplets.curvedBracket(prepared, original, width, height, gap,
                        a.x(), b.x(), c.x(), y);
    }

    private static StaffPitchTrack refit(List<PrintedSlurOwners.GeometryHead> row, List<ScoreNoteEvent> notes,
            byte[] raw, byte[] gray, int width, int height, float gap) {
        var samples = new ArrayList<float[]>();
        for (var head : row) {
            float hint = head.y() + gap * notes.get(head.owner()).staffStep() * .5f;
            var a = PrintedDirectionStaff.printedRules(raw, width, height, head.x(), hint, gap);
            var b = PrintedDirectionStaff.printedRules(gray, width, height, head.x(), hint, gap);
            if (a != null && b != null && Math.abs(a[0] - b[0]) <= gap * .15f && Math.abs(a[1] - b[1]) <= gap * .1f)
                samples.add(new float[] {head.x(), (a[0] + b[0]) * .5f, (a[1] + b[1]) * .5f});
        }
        return samples.size() >= 5 && samples.get(0)[0] == row.get(0).x()
                && samples.get(samples.size() - 1)[0] == row.get(6).x()
                ? StaffPitchTrack.fromVerifiedSamples(samples) : null;
    }

    private record Entry(int x, float y) {}
    private record Arm(List<PrintedSlurContours.ForeignRun> bands, int contacts) {}

    private static PrintedSlurContours.Bow prove(byte[] ink, byte[] labels, int width, int height,
            List<PrintedSlurOwners.GeometryHead> row, StaffPitchTrack track, float gap) {
        var a = row.get(0);
        var b = row.get(6);
        var start = cap(ink, labels, width, height, a, gap, 1);
        var end = cap(ink, labels, width, height, b, gap, -1);
        if (start == null || end == null) return null;
        int middle = Math.round((a.x() + b.x()) * .5f);
        float bracketLeft = row.get(4).x() - gap * .20f;
        float bracketRight = row.get(5).x() + gap * .45f;
        var left = follow(ink, labels, width, height, start, middle, 1, gap, bracketLeft, bracketRight);
        var right = follow(ink, labels, width, height, end, middle + 1, -1, gap, bracketLeft, bracketRight);
        if (left == null || right == null || left.contacts() != 0 || right.contacts() == 0
                || right.contacts() > gap * 2.5f) return null;
        var columns = new ArrayList<>(left.bands());
        for (int i = right.bands().size() - 1; i >= 0; i--) columns.add(right.bands().get(i));
        var bow = PrintedSlurContours.fitPixelCells(columns, track);
        if (bow == null || !bow.above() || bow.asymmetric() || bow.bendInGaps() < 2.4f
                || bow.bendInGaps() > 4.7f || bow.rmsInGaps() > .075f) return null;
        var bound = PrintedSlurOwners.bind("bracket-role", 0, bow, row, ink, width, height, track).span().orElse(null);
        return bound != null && bound.start().noteIndex() == a.owner() && bound.end().noteIndex() == b.owner()
                ? bow : null;
    }

    private static Entry cap(byte[] ink, byte[] labels, int width, int height, PrintedSlurOwners.GeometryHead head,
            float gap, int direction) {
        int radius = Math.round(gap * .35f), center = Math.round(head.x());
        int top = Math.round(head.y() - gap * (direction > 0 ? 2.3f : 1.8f));
        int bottom = Math.round(head.y() - gap * (direction > 0 ? 1.4f : .9f));
        if (center - radius < 0 || center + radius >= width || top < 0 || bottom >= height) return null;
        for (int x = center - direction * radius; direction * (x - center) <= radius; x += direction) {
            var runs = bands(ink, labels, width, x, top, bottom);
            if (runs.isEmpty()) continue;
            if (runs.size() != 1 || runs.get(0).last() - runs.get(0).first() > gap * .24f) return null;
            var run = runs.get(0);
            return new Entry(x, (run.first() + run.last()) * .5f);
        }
        return null;
    }

    private static Arm follow(byte[] ink, byte[] labels, int width, int height, Entry entry,
            int stop, int direction, float gap, float bracketLeft, float bracketRight) {
        var columns = new ArrayList<PrintedSlurContours.ForeignRun>();
        int contacts = 0, radius = Math.round(gap * .45f);
        float previous = entry.y();
        if (direction * (stop - entry.x()) < gap * 9 || direction * (stop - entry.x()) > gap * 18)
            return null;
        for (int x = entry.x(); direction * (stop - x) >= 0; x += direction) {
            int top = Math.round(previous) - radius, bottom = Math.round(previous) + radius;
            if (x < 0 || x >= width || top < 0 || bottom >= height) return null;
            PrintedSlurContours.RawBand chosen = null;
            float bestDistance = Float.POSITIVE_INFINITY;
            for (var band : bands(ink, labels, width, x, top, bottom)) {
                float center = (band.first() + band.last()) * .5f;
                if (previous < band.first() - .6f || previous > band.last() + .6f)
                    if (Math.abs(center - previous) > 2.5f) continue;
                float distance = Math.abs(center - previous);
                if (distance == bestDistance) return null;
                if (distance < bestDistance) {
                    chosen = band;
                    bestDistance = distance;
                }
            }
            if (chosen == null) return null;
            int first = chosen.first(), last = chosen.last();
            if (last - first >= Math.round(gap * .40f)) {
                if (x < bracketLeft || x > bracketRight) return null;
                first = Math.max(first, Math.round(previous) - 3);
                last = Math.min(last, Math.round(previous) + 3);
                if (first > last) return null;
                contacts++;
            }
            previous = (first + last) * .5f;
            columns.add(new PrintedSlurContours.ForeignRun(x, List.of(new PrintedSlurContours.RawBand(first, last))));
        }
        return new Arm(columns, contacts);
    }

    private static List<PrintedSlurContours.RawBand> bands(byte[] ink, byte[] labels, int width, int x, int top, int bottom) {
        var bands = new ArrayList<PrintedSlurContours.RawBand>();
        int start = -1;
        for (int y = top; y <= bottom + 1; y++) {
            int index = y * width + x;
            if (y <= bottom && labels[index] == OmrMeasurePostProcessor.SYMBOL && (ink[index] & 255) < DARK) {
                if (start < 0) start = y;
            } else if (start >= 0) {
                bands.add(new PrintedSlurContours.RawBand(start, y - 1));
                start = -1;
            }
        }
        return bands;
    }

    private static boolean samePhrase(PrintedSlurContours.Bow a, PrintedSlurContours.Bow b) {
        return a != null && b != null && Math.abs(a.start().x() - b.start().x()) <= 2
                && Math.abs(a.end().x() - b.end().x()) <= 2 && Math.abs(a.start().y() - b.start().y()) <= 2
                && Math.abs(a.end().y() - b.end().y()) <= 2 && Math.abs(a.bendInGaps() - b.bendInGaps()) <= .17f;
    }
}
