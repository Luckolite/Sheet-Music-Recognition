// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Refit small inclined staffs across a detached arc that the full-staff trace has split. */
final class InclinedStaffSlurs {
    private InclinedStaffSlurs() {}

    static ScoreSlurSource append(ScoreSlurSource source, ScorePageInterpretation score, int page,
            List<PrintedSlurOwners.Head> heads, List<PlayingTechniqueDetector.Staff> staffs,
            byte[] original, byte[] prepared, byte[] labels, int width, int height,
            Set<PrintedSlurOwners.Tie> ties) {
        if (original == null || prepared == null || original == prepared || labels == null
                || original.length != (long) width * height || prepared.length != original.length
                || labels.length != original.length)
            return source;
        var spans = new ArrayList<>(source.spans());
        var notes = score.notes();
        boolean hasSmallStaff = staffs.stream().anyMatch(InclinedStaffSlurs::smallStaff);
        long remaining = 850_000, remainingCompact = 90_000;
        for (int i = 0; i + 1 < heads.size(); i++) {
            var a = heads.get(i);
            var first = notes.get(a.owner());
            boolean compact = compactUpperOwner(a, first);
            if ((!compact && (!hasSmallStaff || !owner(a, first))) || spans.stream().anyMatch(span -> span.start().pageIndex() == page
                    && span.start().noteIndex() == a.owner()
                    && span.placement() == ScoreSlurSpan.Placement.ABOVE)) continue;
            var bar = score.measures().get(first.measureIndex());
            float gap = compact ? (bar.bottom() - bar.top()) * height / 9 : nominalGap(staffs, bar, height);
            if (gap == 0 || compact && (gap < 8.5f || gap > 14)) continue;
            for (int j = i + 1; j < Math.min(heads.size(), i + (compact ? 2 : 4)); j++) {
                var b = heads.get(j);
                var last = notes.get(b.owner());
                if ((compact ? !compactUpperOwner(b, last) : !owner(b, last))
                        || last.measureIndex() != first.measureIndex()
                        || b.voice() != a.voice() || b.attack() <= a.attack()) break;
                if (last.tiedFromPrevious() || a.soundingPitch() == b.soundingPitch()) continue;
                float span = b.x() - a.x();
                boolean longCrossing = !compact && span >= gap * 28 && span <= gap * 44 && j == i + 2
                        && first.beamCount() == 1 && last.beamCount() == 1
                        && first.stemDirection() == -1 && last.stemDirection() == -1
                        && notes.get(heads.get(i + 1).owner()).beamCount() == 1;
                if (compact) {
                    float rise = a.y() - b.y();
                    if (b.owner() != a.owner() + 1 || span < gap * 3.75f || span > gap * 4.45f
                            || rise < gap * .5f || rise > gap * 1.25f || last.staffStep() <= first.staffStep())
                        continue;
                } else if (span < gap * 8 || span > gap * 25 && !longCrossing) continue;
                int left = Math.round(a.x() - gap * .5f), right = Math.round(b.x() + gap * .5f);
                int top = Math.round(Math.min(a.y(), b.y()) - gap * 3.7f);
                int bottom = Math.round(Math.max(a.y(), b.y()));
                if (left < 0 || right >= width || top < 0 || bottom >= height) continue;
                long work = 2L * (right - left + 1) * (bottom - top + 1);
                if (compact) {
                    if (remainingCompact < work) break;
                    remainingCompact -= work;
                } else {
                    remaining -= work;
                    if (remaining < 0) return source;
                }
                var track = longCrossing
                        ? refit(original, prepared, width, height, a, b, first, last, gap) : null;
                if (longCrossing && track == null) continue;
                var raw = longCrossing
                        ? crossedColumns(original, labels, width, left, top, right, bottom, a, b, gap, track)
                        : columns(original, labels, width, left, top, right, bottom, a, b, gap);
                if (raw.isEmpty()) continue;
                var ready = longCrossing
                        ? crossedColumns(prepared, labels, width, left, top, right, bottom, a, b, gap, track)
                        : columns(prepared, labels, width, left, top, right, bottom, a, b, gap);
                if (ready.isEmpty()) continue;
                if (track == null) track = refit(original, prepared, width, height, a, b, first, last, gap);
                if (track == null || compact && (!matchesStaffStep(track, a, first)
                        || !matchesStaffStep(track, b, last))) continue;
                var rawBow = PrintedSlurContours.fitPixelCells(raw, track);
                var preparedBow = PrintedSlurContours.fitPixelCells(ready, track);
                if (rawBow == null || !OuterRuleSlurInk.sameStroke(rawBow, preparedBow)
                        || (compact ? !compactUpperShape(rawBow, track, gap)
                                        || !compactUpperShape(preparedBow, track, gap)
                                    : !shape(rawBow, longCrossing) || !shape(preparedBow, longCrossing))) continue;
                String id = "printed-page-" + page + "-inclined-staff-" + a.owner();
                var lane = heads.subList(Math.max(0, i - 2), Math.min(heads.size(), j + 3));
                var rawOwner = PrintedSlurOwners.resolve(id, page, rawBow, lane, ties, original,
                        width, height, track).span().orElse(null);
                var preparedOwner = PrintedSlurOwners.resolve(id, page, preparedBow, lane, ties, prepared,
                        width, height, track).span().orElse(null);
                if (!owns(rawOwner, a, b) || !owns(preparedOwner, a, b)) continue;
                spans.add(rawOwner);
                break;
            }
        }
        if (spans.size() == source.spans().size()) return source;
        return ScoreSlurSource.capture(spans, source.candidates(),
                List.of(new ScoreSlurPages.Page(page, notes.size())));
    }

    private static boolean owner(PrintedSlurOwners.Head head, ScoreNoteEvent note) {
        return head.staffCount() == 1 && !head.grace() && head.soundingPitch() >= 0
                && note.kind() == ScoreNoteEvent.Kind.PITCHED && note.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && !note.crossStaffBeam() && note.stemDirection() <= 0;
    }

    private static boolean compactUpperOwner(PrintedSlurOwners.Head head, ScoreNoteEvent note) {
        return head.staffCount() == 2 && head.staffIndex() == 1 && !head.grace() && head.soundingPitch() >= 0
                && note.kind() == ScoreNoteEvent.Kind.PITCHED && note.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && !note.crossStaffBeam() && note.stemDirection() == -1 && note.beamCount() == 0
                && note.staffStep() >= 3 && note.staffStep() <= 7;
    }

    static boolean smallStaff(PlayingTechniqueDetector.Staff staff) {
        return staff.count() == 1 && staff.gap() >= 8.5f && staff.gap() <= 11.65f;
    }

    static float nominalGap(List<PlayingTechniqueDetector.Staff> staffs, MeasureRegion bar, int height) {
        float gap = 0;
        for (var staff : staffs) {
            if (!smallStaff(staff)) continue;
            float center = (staff.top() + staff.bottom()) * .5f / height;
            if (center < bar.top() || center >= bar.bottom()) continue;
            if (gap != 0) return 0;
            gap = staff.gap();
        }
        return gap;
    }

    static StaffPitchTrack refit(byte[] raw, byte[] ready, int width, int height,
            PrintedSlurOwners.Location a, PrintedSlurOwners.Location b, ScoreNoteEvent first,
            ScoreNoteEvent last, float gap) {
        float firstFloor = a.y() + first.staffStep() * gap * .5f;
        float lastFloor = b.y() + last.staffStep() * gap * .5f;
        var samples = new ArrayList<float[]>();
        for (int k = -1; k <= 6; k++) {
            float fraction = k * .2f;
            float x = a.x() + (b.x() - a.x()) * fraction;
            float hint = firstFloor + (lastFloor - firstFloor) * fraction;
            var p = PrintedDirectionStaff.printedRules(raw, width, height, x, hint, gap);
            var q = PrintedDirectionStaff.printedRules(ready, width, height, x, hint, gap);
            if (p == null || q == null || Math.abs(p[0] - hint) > gap * .44f
                    || Math.abs(q[0] - p[0]) > gap * .18f || Math.abs(q[1] - p[1]) > gap * .09f)
                continue;
            samples.add(new float[] {x, (p[0] + q[0]) * .5f, (p[1] + q[1]) * .5f});
        }
        if (samples.size() < 6) return null;
        var left = samples.get(0);
        var right = samples.get(samples.size() - 1);
        float slope = Math.abs(right[1] - left[1]) / (right[0] - left[0]);
        if (left[0] > a.x() || right[0] < b.x() || slope < .025f || slope > .14f) return null;
        return StaffPitchTrack.fromVerifiedSamples(samples);
    }

    private static List<PrintedSlurContours.ForeignRun> columns(byte[] raster, byte[] labels, int width,
            int left, int top, int right, int bottom,
            PrintedSlurOwners.Head a, PrintedSlurOwners.Head b, float gap) {
        int w = right - left + 1, h = bottom - top + 1;
        List<PrintedSlurContours.ForeignRun> found = List.of();
        for (var part : OuterRuleSlurInk.symbolComponents(raster, labels, width, left, top, w, h).components()) {
            if (part.left == 0 || part.right == w - 1 || part.top == 0 || part.bottom == h - 1
                    || Math.abs(part.left + left - a.x()) > gap * .36f
                    || Math.abs(part.right + left - b.x()) > gap * .36f) continue;
            var next = DetachedLedgerSlurComponents.columns(part, w, gap * 1.12f, left, top);
            if (next.isEmpty()) continue;
            if (!found.isEmpty()) return List.of();
            found = next;
        }
        return found;
    }

    /** Rejoin the short entering arm only over a single observed column of the top staff rule. */
    private static List<PrintedSlurContours.ForeignRun> crossedColumns(byte[] raster, byte[] labels,
            int width, int left, int top, int right, int bottom,
            PrintedSlurOwners.Head a, PrintedSlurOwners.Head b, float gap, StaffPitchTrack track) {
        int w = right - left + 1, h = bottom - top + 1;
        var components = OuterRuleSlurInk.symbolComponents(raster, labels, width, left, top, w, h).components();
        List<PrintedSlurContours.ForeignRun> accepted = List.of();
        for (var body : components) {
            if (body.left == 0 || body.right == w - 1 || body.top == 0 || body.bottom == h - 1
                    || body.right - body.left < (b.x() - a.x()) * .88f
                    || Math.abs(body.right + left - b.x()) > gap * .36f) continue;
            int crossing = body.left + left - 1;
            var staff = track.at(crossing);
            float rule = staff[0] - 4 * staff[1];
            var crown = DetachedLedgerSlurComponents.columns(body, w, gap * 1.12f, left, top);
            if (crown.isEmpty()) continue;
            for (var arm : components) {
                if (arm.right + 2 != body.left || arm.left == 0 || arm.top == 0 || arm.bottom == h - 1
                        || arm.right - arm.left < gap || arm.right - arm.left > 2.4f * gap
                        || Math.abs(arm.left + left - a.x()) > gap * .36f) continue;
                var entry = DetachedLedgerSlurComponents.columns(arm, w, gap, left, top);
                if (entry.isEmpty()) continue;
                var first = entry.get(0);
                var field = track.at(first.x());
                float depth = center(first) - (field[0] - 4 * field[1]);
                float before = center(entry.get(entry.size() - 1)), after = center(crown.get(0));
                if (depth < gap * .34f || depth > gap * .94f || Math.abs(before - rule) > gap * .22f
                        || Math.abs(after - rule) > gap * .22f || Math.abs(before - after) > 2)
                    continue;
                int y = rulePixel(raster, labels, width, crossing, top, bottom, (before + after) * .5f, rule);
                if (y < 0 || crown.size() < Math.round(gap * 2)) continue;
                var emerged = crown.get(Math.round(gap));
                var beyond = track.at(emerged.x());
                if (center(emerged) >= beyond[0] - 4 * beyond[1] - gap * .15f) continue;
                if (!accepted.isEmpty()) return List.of();
                var joined = new ArrayList<>(entry);
                joined.add(new PrintedSlurContours.ForeignRun(crossing,
                        List.of(new PrintedSlurContours.RawBand(y, y))));
                joined.addAll(crown);
                accepted = joined;
            }
        }
        return accepted;
    }

    private static float center(PrintedSlurContours.ForeignRun column) {
        var band = column.members().get(0);
        return (band.first() + band.last()) * .5f;
    }

    private static int rulePixel(byte[] raster, byte[] labels, int width, int x,
            int top, int bottom, float continuation, float rule) {
        int result = -1;
        float closest = Float.POSITIVE_INFINITY;
        for (int y = Math.max(top, (int) Math.ceil(continuation - 1.5f));
                y <= Math.min(bottom, (int) Math.floor(continuation + 1.5f)); y++) {
            int at = y * width + x;
            float distance = Math.abs(y - continuation);
            if (distance < closest && Math.abs(y - rule) <= 1.6f
                    && labels[at] == OmrMeasurePostProcessor.STAFF && (raster[at] & 255) <= 145) {
                result = y;
                closest = distance;
            }
        }
        return result;
    }

    private static boolean shape(PrintedSlurContours.Bow bow, boolean longCrossing) {
        return bow != null && bow.above() && !bow.asymmetric() && bow.rmsInGaps() <= .07f
                && bow.bendInGaps() >= (longCrossing ? 1.7f : .75f)
                && bow.bendInGaps() <= (longCrossing ? 2.65f : 2.05f);
    }

    private static boolean matchesStaffStep(StaffPitchTrack track, PrintedSlurOwners.Head head,
            ScoreNoteEvent note) {
        var staff = track.at(head.x());
        return Math.abs(head.y() + note.staffStep() * staff[1] * .5f - staff[0]) <= staff[1] * .22f;
    }

    /** The bow crosses out of the upper rule and returns to a cap just above it. */
    private static boolean compactUpperShape(PrintedSlurContours.Bow bow, StaffPitchTrack track, float gap) {
        if (bow == null || !bow.above() || bow.asymmetric() || bow.rmsInGaps() > .07f
                || bow.bendInGaps() < .60f || bow.bendInGaps() > 1.05f) return false;
        float start = upperRuleOffset(bow.start(), track) / gap;
        float end = upperRuleOffset(bow.end(), track) / gap;
        if (start < .35f || start > 1f || end < -.42f || end > -.08f) return false;
        float apex = Float.POSITIVE_INFINITY;
        for (var point : bow.points()) apex = Math.min(apex, upperRuleOffset(point, track) / gap);
        return apex >= -.85f && apex <= -.30f;
    }

    private static float upperRuleOffset(PrintedSlurContours.Point point, StaffPitchTrack track) {
        var staff = track.at(point.x());
        return point.y() - (staff[0] - 4 * staff[1]);
    }

    private static boolean owns(ScoreSlurPages.Span span, PrintedSlurOwners.Head a, PrintedSlurOwners.Head b) {
        return span != null && span.start().noteIndex() == a.owner() && span.end().noteIndex() == b.owner();
    }
}
