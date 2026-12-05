// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/** Finds short rising slurs with a faint tip beside the upper rule. */
final class ShortRisingSlurs {
    private ShortRisingSlurs() {}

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
        int remaining = 24;
        for (int i = 1; i < heads.size(); i++) {
            var a = heads.get(i - 1);
            var b = heads.get(i);
            var first = notes.get(a.owner());
            var last = notes.get(b.owner());
            int rise = last.staffStep() - first.staffStep();
            if (!beamedHead(a, first) || !beamedHead(b, last) || b.owner() != a.owner() + 1
                    || a.attack() >= b.attack() || a.voice() != b.voice() || a.soundingPitch() >= b.soundingPitch()
                    || first.measureIndex() != last.measureIndex() || rise < 3 || rise > 5
                    || ties.contains(new PrintedSlurOwners.Tie(a.owner(), b.owner()))
                    || spans.stream().anyMatch(span -> span.start().pageIndex() == page
                            && span.start().noteIndex() == a.owner()
                            && span.placement() == ScoreSlurSpan.Placement.ABOVE)) continue;
            float gap = InclinedStaffSlurs.nominalGap(staffs, score.measures().get(first.measureIndex()), height);
            float distance = b.x() - a.x();
            if (gap == 0 || distance < gap * 4.4f || distance > gap * 5.85f) continue;
            float aFloor = a.y() + first.staffStep() * gap * .5f;
            float bFloor = b.y() + last.staffStep() * gap * .5f;
            int left = Math.round(a.x() - gap * .55f), right = Math.round(b.x() + gap * .55f);
            int top = Math.round(aFloor - gap * 6.9f), bottom = Math.round(bFloor - gap * 2.05f);
            if (left < 0 || right >= width || top < 0 || bottom >= height || top >= bottom) continue;
            if (remaining-- == 0) break;
            var raw = columns(original, labels, width, left, top, right, bottom, a, b, gap);
            if (raw.isEmpty()) continue;
            var ready = columns(prepared, labels, width, left, top, right, bottom, a, b, gap);
            if (ready.isEmpty()) continue;
            var track = flankTrack(original, prepared, width, height, a, b, aFloor, bFloor, gap);
            if (track == null) continue;
            var rawBow = bow(raw, track, gap);
            var readyBow = bow(ready, track, gap);
            if (rawBow == null || !OuterRuleSlurInk.sameStroke(rawBow, readyBow)) continue;
            String id = "printed-page-" + page + "-short-rising-" + a.owner();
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

    private static boolean beamedHead(PrintedSlurOwners.Head head, ScoreNoteEvent note) {
        return head.staffCount() == 1 && !head.grace() && head.soundingPitch() >= 0
                && note.kind() == ScoreNoteEvent.Kind.PITCHED && note.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && !note.crossStaffBeam() && !note.tiedFromPrevious() && note.stemDirection() == -1
                && note.beamCount() == 1;
    }

    private static StaffPitchTrack flankTrack(byte[] original, byte[] prepared, int width, int height,
            PrintedSlurOwners.Head a, PrintedSlurOwners.Head b, float aFloor, float bFloor, float gap) {
        var samples = new ArrayList<float[]>();
        boolean internal = false;
        for (int k : new int[] {-7, -6, -5, -4, -3, -2, -1, 0, 1, 2, 3, 4, 6}) {
            float fraction = k / 5f;
            float x = a.x() + fraction * (b.x() - a.x());
            float hint = aFloor + fraction * (bFloor - aFloor);
            var raw = PrintedDirectionStaff.printedRules(original, width, height, x, hint, gap);
            if (raw == null) continue;
            var ready = PrintedDirectionStaff.printedRules(prepared, width, height, x, hint, gap);
            if (ready == null || Math.abs(ready[0] - raw[0]) > gap * .18f
                    || Math.abs(ready[1] - raw[1]) > gap * .09f
                    || Math.abs(raw[0] - hint) > gap * .42f) continue;
            samples.add(new float[] {x, (raw[0] + ready[0]) * .5f, (raw[1] + ready[1]) * .5f});
            if (x >= a.x() && x <= b.x()) internal = true;
        }
        if (samples.size() < 5 || !internal) return null;
        var first = samples.get(0);
        var last = samples.get(samples.size() - 1);
        float slope = (last[1] - first[1]) / (last[0] - first[0]);
        if (first[0] > a.x() - gap * .5f || last[0] < b.x() + gap * .5f
                || Math.abs(slope) < .025f || Math.abs(slope) > .14f) return null;
        return StaffPitchTrack.fromVerifiedSamples(samples);
    }

    private static List<PrintedSlurContours.ForeignRun> columns(byte[] ink, byte[] labels,
            int width, int left, int top, int right, int bottom,
            PrintedSlurOwners.Head a, PrintedSlurOwners.Head b, float gap) {
        int w = right - left + 1, h = bottom - top + 1;
        byte[] crop = new byte[w * h];
        Arrays.fill(crop, (byte) 255);
        int flank = Math.round(gap * .44f);
        int weakTip = Math.round(b.x() - gap * 1.3f);
        if (top < flank) return List.of();
        for (int y = top; y <= bottom; y++) {
            for (int x = left; x <= right; x++) {
                int at = y * width + x, tone = ink[at] & 255;
                if (labels[at] == OmrMeasurePostProcessor.SYMBOL
                        && (tone <= 150 || x >= weakTip && tone <= 180
                                && (ink[at - flank * width] & 255) >= tone + 30))
                    crop[(y - top) * w + x - left] = (byte) 0;
            }
        }
        var components = RawNumeralComponents.captureLongWindow(crop, w, h, 0, 0, w - 1, h - 1, 0);
        List<PrintedSlurContours.ForeignRun> found = List.of();
        for (var part : components.components()) {
            if (part.left == 0 || part.right == w - 1 || part.top == 0 || part.bottom == h - 1
                    || Math.abs(part.left + left - a.x()) > gap * .36f
                    || Math.abs(part.right + left - b.x()) > gap * .41f) continue;
            var next = DetachedLedgerSlurComponents.columns(part, w, gap * 1.36f, left, top);
            if (next.isEmpty()) continue;
            if (!found.isEmpty()) return List.of();
            found = next;
        }
        return found;
    }

    private static PrintedSlurContours.Bow bow(List<PrintedSlurContours.ForeignRun> columns,
            StaffPitchTrack track, float gap) {
        var bow = PrintedSlurContours.fitPixelCells(columns, track);
        if (bow == null || !bow.above() || bow.asymmetric() || bow.rmsInGaps() > .058f
                || bow.bendInGaps() < .72f || bow.bendInGaps() > 1.28f) return null;
        float start = depth(bow.start(), track), end = depth(bow.end(), track);
        return start > gap * .42f && start < gap * 1.14f && end < -gap * .48f && end > -gap * 1.5f
                ? bow : null;
    }

    private static float depth(PrintedSlurContours.Point point, StaffPitchTrack track) {
        var staff = track.at(point.x());
        return point.y() - (staff[0] - 4 * staff[1]);
    }

    private static boolean owns(ScoreSlurPages.Span span, PrintedSlurOwners.Head a, PrintedSlurOwners.Head b) {
        return span != null && span.start().noteIndex() == a.owner() && span.end().noteIndex() == b.owner();
    }
}
