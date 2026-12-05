// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Reads a long rising phrase whose entrance closes beside an upstem and crosses two staff rules. */
final class StaffCrossingPhraseSlurs {
    private StaffCrossingPhraseSlurs() {}

    static ScoreSlurSource append(ScoreSlurSource source, ScorePageInterpretation score, int page,
            List<PrintedSlurOwners.Head> heads, byte[] raw, byte[] ready, byte[] labels,
            int width, int height, Set<PrintedSlurOwners.Tie> ties) {
        if (raw == null || ready == null || raw == ready || labels == null
                || raw.length != (long) width * height || ready.length != raw.length || labels.length != raw.length)
            return source;
        var notes = score.notes();
        var spans = new ArrayList<>(source.spans());
        int remaining = 8;
        for (int i = 0; i + 5 < heads.size(); i++) {
            var a = heads.get(i);
            var b = heads.get(i + 5);
            var first = notes.get(a.owner());
            var last = notes.get(b.owner());
            if (b.owner() != a.owner() + 5 || first.staffStep() < -3 || first.staffStep() > -1
                    || last.staffStep() < 6 || last.staffStep() > 9
                    || a.soundingPitch() < 0 || b.soundingPitch() <= a.soundingPitch()
                    || ties.contains(new PrintedSlurOwners.Tie(a.owner(), b.owner()))
                    || !phrase(heads.subList(i, i + 6), notes)
                    || spans.stream().anyMatch(s -> s.start().pageIndex() == page
                            && s.start().noteIndex() == a.owner()
                            && s.placement() == ScoreSlurSpan.Placement.ABOVE)) continue;
            var bar = score.measures().get(first.measureIndex());
            float gap = (bar.bottom() - bar.top()) * height / 8.5f, span = b.x() - a.x();
            if (gap < 12 || gap > 24 || span < gap * 15 || span > gap * 24) continue;
            if (remaining-- == 0) break;
            var track = field(raw, ready, width, height, a.x(), span, a.y() + first.staffStep() * gap * .5f,
                    b.y() + last.staffStep() * gap * .5f, gap);
            if (track == null) continue;
            var firstBow = trace(raw, labels, width, height, a, b, track, gap);
            if (firstBow == null) continue;
            var secondBow = trace(ready, labels, width, height, a, b, track, gap);
            if (!OuterRuleSlurInk.sameStroke(firstBow, secondBow)) continue;
            var lane = heads.subList(Math.max(0, i - 2), Math.min(heads.size(), i + 8));
            if (!owns(firstBow, a, b, lane, raw, width, height, track, gap)
                    || !owns(secondBow, a, b, lane, ready, width, height, track, gap)) continue;
            String id = "printed-page-" + page + "-staff-crossing-phrase-" + a.owner();
            spans.add(PrintedSlurOwners.geometryBinding(id, page, firstBow, a, b, width, height)
                    .span().orElseThrow());
        }
        return spans.size() == source.spans().size() ? source
                : ScoreSlurSource.capture(spans, source.candidates(), List.of(new ScoreSlurPages.Page(page, notes.size())));
    }

    private static boolean phrase(List<PrintedSlurOwners.Head> group, List<ScoreNoteEvent> notes) {
        var first = notes.get(group.get(0).owner());
        for (int i = 0; i < group.size(); i++) {
            var head = group.get(i);
            var note = notes.get(head.owner());
            boolean quarter = i % 2 == 0;
            if (head.grace() || head.staffCount() != 1 || head.voice() != group.get(0).voice()
                    || note.measureIndex() != first.measureIndex() || note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || note.visualSize() != ScoreNoteEvent.VisualSize.FULL || note.crossStaffBeam()
                    || note.tupletDivisor() != 1 || note.tiedFromPrevious()
                    || note.stemDirection() != (i < 4 ? 1 : -1)
                    || note.beamCount() != (quarter ? 0 : 1) || note.augmentationDots() != (quarter ? 1 : 0)
                    || quarter && note.unbeamedDurationBeats() != 1f) return false;
            if (i > 0 && (head.attack() <= group.get(i - 1).attack()
                    || note.staffStep() <= notes.get(group.get(i - 1).owner()).staffStep()))
                return false;
        }
        return true;
    }

    private static StaffPitchTrack field(byte[] raw, byte[] ready, int width, int height,
            float left, float span, float floorA, float floorB, float gap) {
        var samples = new ArrayList<float[]>();
        for (int i = -1; i <= 9; i++) {
            float t = i / 8f, x = left + t * span, hint = floorA + t * (floorB - floorA);
            var a = PrintedDirectionStaff.printedRules(raw, width, height, x, hint, gap);
            if (a == null) continue;
            var b = PrintedDirectionStaff.printedRules(ready, width, height, x, hint, gap);
            if (b != null && Math.abs(a[0] - b[0]) <= gap * .14f && Math.abs(a[1] - b[1]) <= gap * .08f)
                samples.add(new float[] {x, (a[0] + b[0]) * .5f, (a[1] + b[1]) * .5f});
        }
        return samples.size() >= 8 && samples.get(0)[0] <= left
                && samples.get(samples.size() - 1)[0] >= left + span
                ? StaffPitchTrack.fromVerifiedSamples(samples) : null;
    }

    private static PrintedSlurContours.Bow trace(byte[] ink, byte[] labels, int width, int height,
            PrintedSlurOwners.Head a, PrintedSlurOwners.Head b, StaffPitchTrack track, float gap) {
        var stem = PairedTremoloInk.stem(ink, width, height, a.x(), a.y(), gap, 1, 100);
        if (stem == null || a.y() - stem.endY() < gap * 2.6f || a.y() - stem.endY() > gap * 4.4f)
            return null;
        PrintedSlurContours.ForeignRun first = null, last = null;
        int startLeft = stem.x() + Math.round(gap * .30f), startRight = stem.x() + Math.round(gap * .70f);
        int endLeft = Math.round(b.x() - gap * .25f), endRight = Math.round(b.x() + gap * .25f);
        if (startLeft < 0 || endRight >= width) return null;
        for (int x = startLeft; first == null && x <= startRight; x++)
            first = symbol(ink, labels, width, height, x, stem.endY() + Math.round(gap * .08f),
                    stem.endY() + Math.round(gap * .48f), gap);
        int endTop = Math.round(b.y() - gap * 1.5f), endBottom = Math.round(b.y() - gap * .52f);
        for (int x = endRight; last == null && x >= endLeft; x--)
            last = symbol(ink, labels, width, height, x, endTop, endBottom, gap);
        if (first == null || last == null) return null;
        int span = last.x() - first.x();
        var knots = new ArrayList<PrintedSlurContours.ForeignRun>();
        knots.add(first);
        for (float fraction : new float[] {.34f, .72f}) {
            int x = first.x() + Math.round(span * fraction);
            float top = topRule(track, x);
            var center = symbol(ink, labels, width, height, x,
                    Math.round(top - gap * 3f), Math.round(top - gap * .38f), gap);
            if (center == null) return null;
            knots.add(center);
        }
        knots.add(last);

        var columns = new ArrayList<PrintedSlurContours.ForeignRun>();
        columns.add(first);
        int leftRuleSupports = 0, topRuleSupports = 0, radius = Math.round(gap * .26f);
        for (int x = first.x() + 1; x < last.x(); x++) {
            float guide = interpolate(knots, x);
            var local = track.at(x);
            float top = local[0] - 4 * local[1];
            int center = Math.round(guide), low = center - radius, high = center + radius;
            if (low < 0 || high >= height) return null;
            int selected = -1;
            float distance = Float.POSITIVE_INFINITY;
            for (int y = low; y <= high; y++) {
                float d = Math.abs(y - guide);
                if (d < distance && witnessed(ink, labels, width, x, y, top, local[1])) {
                    selected = y;
                    distance = d;
                }
            }
            if (selected < 0) return null;
            int lo = selected, hi = selected;
            while (lo > low && witnessed(ink, labels, width, x, lo - 1, top, local[1])) lo--;
            while (hi < high && witnessed(ink, labels, width, x, hi + 1, top, local[1])) hi++;
            if (hi - lo + 1 > Math.round(gap * .54f)) return null;
            float kept = (lo + hi) * .5f - top;
            if (Math.abs(kept) < gap * .20f) topRuleSupports++;
            if (Math.abs(kept - local[1]) < gap * .20f) leftRuleSupports++;
            columns.add(new PrintedSlurContours.ForeignRun(x, List.of(new PrintedSlurContours.RawBand(lo, hi))));
        }
        columns.add(last);
        if (topRuleSupports < 4 || leftRuleSupports < 4) return null;
        var bow = PrintedSlurContours.fitPixelCells(columns, track);
        return bow != null && bow.above() && bow.rmsInGaps() <= .13f && bow.bendInGaps() >= 1.5f
                && bow.bendInGaps() <= 3.7f ? bow : null;
    }

    private static PrintedSlurContours.ForeignRun symbol(byte[] ink, byte[] labels, int w, int h,
            int x, int low, int high, float gap) {
        if (low < 0 || high >= h) return null;
        int first = -1, last = -1;
        for (int y = low; y <= high; y++) {
            int at = y * w + x;
            if (labels[at] != OmrMeasurePostProcessor.SYMBOL || (ink[at] & 255) > 150) continue;
            if (first < 0) first = y;
            if (last >= 0 && y != last + 1) return null;
            last = y;
        }
        return first < 0 || last - first >= gap * .44f ? null
                : new PrintedSlurContours.ForeignRun(x, List.of(new PrintedSlurContours.RawBand(first, last)));
    }

    private static boolean witnessed(byte[] ink, byte[] labels, int width,
            int x, int y, float top, float gap) {
        int at = y * width + x;
        return (ink[at] & 255) <= 155 && (labels[at] == OmrMeasurePostProcessor.SYMBOL
                || labels[at] == OmrMeasurePostProcessor.STAFF
                        && (Math.abs(y - top) <= gap * .24f || Math.abs(y - top - gap) <= gap * .24f));
    }

    private static float topRule(StaffPitchTrack track, int x) {
        var column = track.at(x);
        return column[0] - 4 * column[1];
    }

    private static float interpolate(List<PrintedSlurContours.ForeignRun> knots, int x) {
        float result = 0;
        for (var point : knots) {
            var band = point.members().get(0);
            float sample = (band.first() + band.last()) * .5f;
            for (var other : knots)
                if (point != other) sample *= (x - other.x()) / (float) (point.x() - other.x());
            result += sample;
        }
        return result;
    }

    private static boolean owns(PrintedSlurContours.Bow bow, PrintedSlurOwners.Head a, PrintedSlurOwners.Head b,
            List<PrintedSlurOwners.Head> lane, byte[] ink, int width, int height, StaffPitchTrack track, float gap) {
        var start = PrintedSlurOwners.rawCapEvidence(bow.start(), true, true, lane, ink, width, height, track);
        var end = PrintedSlurOwners.rawCapEvidence(bow.end(), true, false, lane, ink, width, height, track);
        float entry = bow.start().y() - topRule(track, bow.start().x());
        float exit = bow.end().y() - topRule(track, bow.end().x());
        return start.owner().map(h -> h.owner() == a.owner()).orElse(false)
                && end.owner().map(h -> h.owner() == b.owner()).orElse(false)
                && entry > gap * 1.25f && entry < gap * 2f
                && exit < -gap * .19f && exit > -gap * 1.1f
                && PrintedSlurOwners.headBody(ink, width, height, a, gap);
    }
}
