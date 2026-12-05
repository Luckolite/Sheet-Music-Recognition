// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Short, wide-interval slurs whose tips approach the upper staff rule on an inclined row. */
final class ShortInclinedStaffSlurs {
    private ShortInclinedStaffSlurs() {}

    static ScoreSlurSource append(ScoreSlurSource source, ScorePageInterpretation score, int page,
            List<PrintedSlurOwners.Head> heads, List<PlayingTechniqueDetector.Staff> staffs,
            byte[] original, byte[] prepared, byte[] labels, int width, int height,
            Set<PrintedSlurOwners.Tie> ties) {
        if (original == null || original == prepared || prepared == null || labels == null
                || original.length != (long) width * height || prepared.length != original.length
                || labels.length != original.length || staffs.stream().noneMatch(InclinedStaffSlurs::smallStaff))
            return source;
        var spans = new ArrayList<>(source.spans());
        var notes = score.notes();
        long remaining = 500_000, remainingQuarterRises = 60_000;
        int refits = 32, quarterRiseRefits = 12;
        for (int i = 1; i < heads.size(); i++) {
            var a = heads.get(i - 1);
            var b = heads.get(i);
            var first = notes.get(a.owner());
            var last = notes.get(b.owner());
            boolean quarterRise = last.stemDirection() == -1 && last.beamCount() == 0
                    && first.staffStep() >= 3 && first.staffStep() <= 6
                    && last.staffStep() - first.staffStep() == 2;
            if (a.staffCount() != 1 || b.staffCount() != 1 || a.grace() || b.grace()
                    || a.attack() >= b.attack() || a.voice() != b.voice()
                    || a.soundingPitch() < 0 || b.soundingPitch() < 0 || a.soundingPitch() == b.soundingPitch()
                    || b.owner() != a.owner() + 1 || first.measureIndex() != last.measureIndex()
                    || first.kind() != ScoreNoteEvent.Kind.PITCHED || last.kind() != ScoreNoteEvent.Kind.PITCHED
                    || first.visualSize() != ScoreNoteEvent.VisualSize.FULL || last.visualSize() != ScoreNoteEvent.VisualSize.FULL
                    || first.crossStaffBeam() || last.crossStaffBeam() || last.tiedFromPrevious()
                    || first.stemDirection() != -1 || first.beamCount() != 0
                    || last.beamCount() > (last.stemDirection() == 1 ? 1 : 0)
                    || Math.abs(first.staffStep() - last.staffStep()) < 3 && !quarterRise
                    || ties.contains(new PrintedSlurOwners.Tie(a.owner(), b.owner()))
                    || spans.stream().anyMatch(span -> span.start().pageIndex() == page
                            && span.start().noteIndex() == a.owner()
                            && span.placement() == ScoreSlurSpan.Placement.ABOVE)) continue;
            var bar = score.measures().get(first.measureIndex());
            float gap = InclinedStaffSlurs.nominalGap(staffs, bar, height);
            float distance = b.x() - a.x();
            if (gap == 0 || distance < gap * 4.4f || distance > gap * 5.85f) continue;
            int left = Math.round(a.x() - gap * .55f), right = Math.round(b.x() + gap * .55f);
            float floorA = a.y() + first.staffStep() * gap * .5f;
            float floorB = b.y() + last.staffStep() * gap * .5f;
            int top = Math.round(floorA - gap * 6.9f), bottom = Math.round(floorB - gap * 2.05f);
            if (left < 0 || right >= width || top < 0 || bottom >= height || top >= bottom) continue;
            int w = right - left + 1, h = bottom - top + 1;
            long work = 2L * w * h;
            if (quarterRise) {
                if (remainingQuarterRises < work) continue;
                remainingQuarterRises -= work;
            } else {
                remaining -= work;
                if (remaining < 0) return source;
            }
            var raw = columns(original, labels, width, left, top, w, h, a, b, gap, quarterRise);
            if (raw.isEmpty()) continue;
            var ready = columns(prepared, labels, width, left, top, w, h, a, b, gap, quarterRise);
            if (ready.isEmpty()) continue;
            if (quarterRise) {
                if (quarterRiseRefits == 0) continue;
                quarterRiseRefits--;
            } else if (refits-- == 0) return source;
            var track = InclinedStaffSlurs.refit(original, prepared, width, height, a, b, first, last, gap);
            if (track == null) continue;
            var rawBow = bow(raw, track, a, b, gap);
            var readyBow = bow(ready, track, a, b, gap);
            if (rawBow == null || !OuterRuleSlurInk.sameStroke(rawBow, readyBow)
                    || quarterRise && (!crossesUpperRule(rawBow, track, gap)
                            || !crossesUpperRule(readyBow, track, gap))) continue;

            String id = "printed-page-" + page + "-short-inclined-" + a.owner();
            var lane = heads.subList(Math.max(0, i - 3), Math.min(heads.size(), i + 3));
            var rawOwner = PrintedSlurOwners.resolve(id, page, rawBow, lane, ties, original,
                    width, height, track).span().orElse(null);
            var readyOwner = PrintedSlurOwners.resolve(id, page, readyBow, lane, ties, prepared,
                    width, height, track).span().orElse(null);
            if (owns(rawOwner, a, b) && owns(readyOwner, a, b)) spans.add(rawOwner);
        }
        if (spans.size() == source.spans().size()) return source;
        return ScoreSlurSource.capture(spans, source.candidates(),
                List.of(new ScoreSlurPages.Page(page, notes.size())));
    }

    private static List<PrintedSlurContours.ForeignRun> columns(byte[] ink, byte[] labels,
            int width, int left, int top, int w, int h, PrintedSlurOwners.Head a, PrintedSlurOwners.Head b,
            float gap, boolean quarterRise) {
        List<PrintedSlurContours.ForeignRun> found = List.of();
        for (var part : OuterRuleSlurInk.symbolComponents(ink, labels, width, left, top, w, h).components()) {
            if (part.left == 0 || part.right == w - 1 || part.top == 0 || part.bottom == h - 1
                    || Math.abs(part.left + left - a.x()) > gap * .45f
                    || Math.abs(part.right + left - b.x()) > gap * .62f) continue;
            var next = DetachedLedgerSlurComponents.columns(part, w, gap * 1.20f, left, top);
            if (next.isEmpty() && quarterRise) next = connectedColumns(part, w, left, top, gap);
            if (next.isEmpty()) continue;
            if (!found.isEmpty()) return List.of();
            found = next;
        }
        return found;
    }

    /** Keep the unique thin band connected across the window when another mark shares its crop. */
    private static List<PrintedSlurContours.ForeignRun> connectedColumns(
            RawNumeralComponents.Component part, int stride, int left, int top, float gap) {
        int rows = part.bottom - part.top + 1, columns = part.right - part.left + 1;
        if (rows > gap * 2.3f) return List.of();
        var ink = new boolean[rows * columns];
        for (int i = 0; i < part.size(); i++) {
            int pixel = part.pixel(i);
            ink[(pixel % stride - part.left) * rows + pixel / stride - part.top] = true;
        }
        var trace = new ArrayList<PrintedSlurContours.ForeignRun>(columns);
        int maximumWidth = Math.round(gap * .42f);
        PrintedSlurContours.RawBand previous = null;
        for (int x = 0; x < columns; x++) {
            PrintedSlurContours.RawBand selected = null;
            int row = 0, offset = x * rows;
            while (row < rows) {
                if (!ink[offset + row]) {
                    row++;
                    continue;
                }
                int start = row++;
                while (row < rows && ink[offset + row]) row++;
                if (row - start > maximumWidth) continue;
                int first = top + part.top + start, last = top + part.top + row - 1;
                // Stay on the existing stroke even when another dark band enters this column.
                if (previous != null && (first > previous.last() + 1 || last < previous.first() - 1
                        || Math.abs(first + last - previous.first() - previous.last()) > gap * .52f))
                    continue;
                if (selected != null) return List.of();
                selected = new PrintedSlurContours.RawBand(first, last);
            }
            if (selected == null) return List.of();
            trace.add(new PrintedSlurContours.ForeignRun(left + part.left + x, List.of(selected)));
            previous = selected;
        }
        return trace;
    }

    private static boolean crossesUpperRule(PrintedSlurContours.Bow bow, StaffPitchTrack track, float gap) {
        float from = upperRuleDepth(bow.start().x(), bow.start().y(), track);
        float to = upperRuleDepth(bow.end().x(), bow.end().y(), track);
        var middle = bow.points().get(bow.points().size() / 2);
        return from >= gap * .5f && to >= -gap * .48f && to <= gap * .18f
                && upperRuleDepth(middle.x(), middle.y(), track) <= -gap * .28f;
    }

    private static PrintedSlurContours.Bow bow(List<PrintedSlurContours.ForeignRun> columns,
            StaffPitchTrack track, PrintedSlurOwners.Head a, PrintedSlurOwners.Head b, float gap) {
        int thick = 0, normalWidth = Math.round(gap * .42f);
        for (var column : columns) {
            var band = column.members().get(0);
            if (band.last() - band.first() + 1 > normalWidth
                    && (++thick > 1 || Math.abs(upperRuleDepth(column.x(),
                            (band.first() + band.last()) * .5f, track)) > gap * .34f)) return null;
        }
        var bow = PrintedSlurContours.fitPixelCells(columns, track);
        if (bow == null || !bow.above() || bow.asymmetric() || bow.rmsInGaps() > .058f
                || bow.bendInGaps() < .62f || bow.bendInGaps() > 1.02f
                || !tipNearHead(bow.start(), a, gap) || !tipNearHead(bow.end(), b, gap)) return null;
        float apex = Float.POSITIVE_INFINITY;
        for (var point : bow.points()) apex = Math.min(apex, upperRuleDepth(point.x(), point.y(), track));
        float lowerTip = Math.max(upperRuleDepth(bow.start().x(), bow.start().y(), track),
                upperRuleDepth(bow.end().x(), bow.end().y(), track));
        return apex >= -gap * 1.25f && apex <= gap * .36f
                && lowerTip >= gap * .46f && lowerTip <= gap * 1.95f ? bow : null;
    }

    private static float upperRuleDepth(int x, float y, StaffPitchTrack track) {
        var staff = track.at(x);
        return y - (staff[0] - 4 * staff[1]);
    }

    private static boolean tipNearHead(PrintedSlurContours.Point tip, PrintedSlurOwners.Head head, float gap) {
        float dy = head.y() - tip.y();
        return dy >= gap * .67f && dy <= gap * 2.65f;
    }

    private static boolean owns(ScoreSlurPages.Span span, PrintedSlurOwners.Head a, PrintedSlurOwners.Head b) {
        return span != null && span.start().noteIndex() == a.owner() && span.end().noteIndex() == b.owner();
    }
}
