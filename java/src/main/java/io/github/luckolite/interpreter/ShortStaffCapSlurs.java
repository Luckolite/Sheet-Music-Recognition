// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** Resolves small upper arches through the ruled area beside completed note stems. */
final class ShortStaffCapSlurs {
    private ShortStaffCapSlurs() {}

    static ScoreSlurSource append(ScoreSlurSource source, ScorePageInterpretation score, int page,
            List<PrintedSlurPageCapture.Frame<PrintedSlurOwners.Head>> frames,
            byte[] original, byte[] prepared, byte[] labels, int width, int height,
            Set<PrintedSlurOwners.Tie> ties) {
        return append(source, score, page, frames, original, prepared, labels, width, height, ties, false);
    }

    static ScoreSlurSource appendInner(ScoreSlurSource source, ScorePageInterpretation score, int page,
            List<PrintedSlurPageCapture.Frame<PrintedSlurOwners.Head>> frames,
            byte[] original, byte[] prepared, byte[] labels, int width, int height,
            Set<PrintedSlurOwners.Tie> ties) {
        return append(source, score, page, frames, original, prepared, labels, width, height, ties, true);
    }

    private static ScoreSlurSource append(ScoreSlurSource source, ScorePageInterpretation score, int page,
            List<PrintedSlurPageCapture.Frame<PrintedSlurOwners.Head>> frames,
            byte[] original, byte[] prepared, byte[] labels, int width, int height,
            Set<PrintedSlurOwners.Tie> ties, boolean innerOnly) {
        if (original == null || prepared == null || original == prepared || labels == null
                || original.length != (long) width * height || prepared.length != original.length
                || labels.length != original.length) return source;
        var notes = score.notes();
        var spans = new ArrayList<>(source.spans());
        var pending = new ArrayList<>(source.candidates());
        long remaining = 320_000;
        int refits = 8;
        for (var frame : frames) {
            var frameTrack = frame.track();
            var lane = frame.heads().stream().sorted(Comparator.comparingDouble(PrintedSlurOwners.Head::x)).toList();
            for (int i = 0; i + 1 < lane.size(); i++) {
                var a = lane.get(i);
                var first = notes.get(a.owner());
                boolean half = first.stemDirection() == -1 && plain(first, 2);
                int distance = half ? 1 : 2;
                if (!eligible(a, first) || !half && !eighth(first) || i + distance >= lane.size())
                    continue;
                var b = lane.get(i + distance);
                var last = notes.get(b.owner());
                if (!eligible(b, last) || b.owner() != a.owner() + distance || first.measureIndex() != last.measureIndex()
                        || a.voice() != b.voice() || a.attack() >= b.attack() || last.tiedFromPrevious()
                        || a.soundingPitch() == b.soundingPitch()
                        || ties.contains(new PrintedSlurOwners.Tie(a.owner(), b.owner()))
                        || spans.stream().anyMatch(s -> s.start().pageIndex() == page
                                && s.start().noteIndex() == a.owner())) continue;

                int rise = last.staffStep() - first.staffStep();
                if (half) {
                    if (rise < -7 || rise > -4 || last.stemDirection() != 1 || !plain(last, 1)) continue;
                } else {
                    var mid = lane.get(i + 1);
                    var middle = notes.get(mid.owner());
                    if (!eighth(last) || last.stemDirection() != -1 || rise < 3 || rise > 6
                            || !eligible(mid, middle) || middle.measureIndex() != first.measureIndex()
                            || mid.voice() != a.voice() || mid.attack() <= a.attack() || mid.attack() >= b.attack()
                            || middle.stemDirection() != -1 || middle.beamCount() != 0
                            || middle.unbeamedDurationBeats() != 1 || middle.augmentationDots() != 1
                            || middle.staffStep() <= first.staffStep() || middle.staffStep() >= last.staffStep())
                        continue;
                }

                var track = frameTrack;
                float gap = track.at(a.x())[1], span = (b.x() - a.x()) / gap;
                if (gap < 13 || gap > 22 || (half ? span < 2.55f || span > 4.75f : span < 5.6f || span > 9.15f))
                    continue;
                if (innerOnly) {
                    if (!half || first.staffStep() < 4 || first.staffStep() > 6
                            || last.staffStep() < -2 || last.staffStep() > 0) continue;
                    if (refits-- == 0) return updated(source, page, notes.size(), spans, pending);
                    var inner = innerRuleHalf(page, frame, lane, a, b, ties,
                            original, prepared, labels, width, height, gap);
                    if (inner != null) {
                        spans.add(inner);
                        pending.removeIf(s -> connects(s, page, a, b));
                    }
                    continue;
                }
                if (!track.verifiedAt(a.x()) || !track.verifiedAt(b.x())) {
                    if (!half || refits == 0) continue;
                    refits--;
                    track = BeamedPairSlurs.localRules(original, prepared, width, height, a.x(), b.x(),
                            frameTrack.at(a.x())[0], frameTrack.at(b.x())[0], gap);
                    if (track == null) continue;
                }
                int left = Math.round(a.x() - gap * .6f), right = Math.round(b.x() + gap * .65f);
                int top = Math.round(Math.min(a.y(), b.y()) - gap * 4);
                float[] endStaff = track.at(b.x());
                int bottom = Math.round(endStaff[0] - endStaff[1] * 2.42f);
                if (left < frame.left() || right > frame.right()
                        || top < frame.top() || bottom > frame.bottom() || top >= bottom) continue;
                int w = right - left + 1, h = bottom - top + 1;
                remaining -= 2L * w * h;
                if (remaining < 0) return source;
                boolean raised = !half && first.stemDirection() == 1;
                var raw = read(original, labels, width, left, top, w, h, track, a, b, gap, half, raised);
                if (raw == null) continue;
                var ready = read(prepared, labels, width, left, top, w, h, track, a, b, gap, half, raised);
                if (!sameRibbon(raw, ready, track, gap, half)) continue;
                String id = "printed-page-" + page + "-staff-cap-arc-" + a.owner();
                var rawOwner = bind(id, page, raw, a, b, raised, lane, ties, original, width, height, track, gap);
                var readyOwner = bind(id, page, ready, a, b, raised, lane, ties, prepared, width, height, track, gap);
                if (rawOwner == null || readyOwner == null) continue;
                spans.add(rawOwner);
                pending.removeIf(s -> connects(s, page, a, b));
            }
        }
        return updated(source, page, notes.size(), spans, pending);
    }

    private static ScoreSlurSource updated(ScoreSlurSource source, int page, int noteCount,
            List<ScoreSlurPages.Span> spans, List<ScoreSlurPages.Span> pending) {
        return spans.size() == source.spans().size() ? source : ScoreSlurSource.capture(
                spans, pending, List.of(new ScoreSlurPages.Page(page, noteCount)));
    }

    /** The tapered closing tip can disappear where the prepared plane meets the second staff rule. */
    private static ScoreSlurPages.Span innerRuleHalf(int page,
            PrintedSlurPageCapture.Frame<PrintedSlurOwners.Head> frame, List<PrintedSlurOwners.Head> lane,
            PrintedSlurOwners.Head a, PrintedSlurOwners.Head b, Set<PrintedSlurOwners.Tie> ties,
            byte[] original, byte[] prepared, byte[] labels, int width, int height, float gap) {
        var track = BeamedPairSlurs.localRules(original, prepared, width, height, a.x(), b.x(),
                frame.track().at(a.x())[0], frame.track().at(b.x())[0], gap);
        if (track == null) return null;
        int left = Math.max(frame.left(), Math.round(a.x() - gap * .66f));
        int right = Math.min(frame.right(), Math.round(b.x() + gap * .68f));
        int top = Math.max(frame.top(), Math.round(track.at(a.x())[0] - gap * 4.7f));
        int bottom = Math.min(frame.bottom(), Math.round(track.at(b.x())[0] - gap * 1.7f));
        var owner = PrintedSlurOwners.headEvidence(lane, original, width, height, track);
        var scan = PrintedSlurContours.find(original, labels, width, height, left, top, right, bottom,
                track, null, owner);
        if (scan.limitReached()) return null;
        ScoreSlurPages.Span found = null;
        String id = "printed-page-" + page + "-inner-staff-cap-arc-" + a.owner();
        for (var bow : scan.bows()) {
            if (!bow.above() || bow.asymmetric() || bow.rmsInGaps() > .085f
                    || bow.bendInGaps() < .53f || bow.bendInGaps() > 1.35f
                    || Math.abs(bow.start().x() - a.x()) > gap * .38f
                    || Math.abs(bow.end().x() - b.x()) > gap * .38f) continue;
            float start = depth(bow.start(), track) / gap, end = depth(bow.end(), track) / gap;
            if (start < .18f || start > .83f || end < 1.28f || end > 2.04f
                    || !preparedInnerArms(bow, prepared, width, height, track)) continue;
            var bound = bind(id, page, bow, a, b, false, lane, ties, original, width, height, track, gap);
            if (bound == null) continue;
            if (found != null) return null;
            found = bound;
        }
        return found;
    }

    static boolean preparedInnerArms(PrintedSlurContours.Bow bow, byte[] prepared,
            int width, int height, StaffPitchTrack track) {
        int[] visible = new int[3], total = new int[3];
        float span = bow.end().x() - bow.start().x();
        for (var point : bow.points()) {
            float ruleDepth = depth(point, track) / track.at(point.x())[1];
            if (Math.abs(ruleDepth - Math.round(ruleDepth)) <= .17f) continue;
            int arm = Math.min(2, (int) ((point.x() - bow.start().x()) * 3 / span));
            total[arm]++;
            int row = Math.round(point.y());
            for (int y = Math.max(0, row - 1); y <= Math.min(height - 1, row + 1); y++)
                if ((prepared[y * width + point.x()] & 255) <= 145) {
                    visible[arm]++;
                    break;
                }
        }
        for (int i = 0; i < 3; i++)
            if (total[i] < 5 || visible[i] < total[i] * .86f) return false;
        return true;
    }

    private static boolean plain(ScoreNoteEvent note, float value) {
        return note.beamCount() == 0 && note.augmentationDots() == 0 && note.unbeamedDurationBeats() == value;
    }

    private static boolean eighth(ScoreNoteEvent note) {
        return note.beamCount() == 1 && note.augmentationDots() == 0
                && (note.stemDirection() == -1 || note.stemDirection() == 1);
    }

    private static boolean eligible(PrintedSlurOwners.Head head, ScoreNoteEvent note) {
        return head.staffCount() == 1 && !head.grace() && head.soundingPitch() >= 0
                && note.kind() == ScoreNoteEvent.Kind.PITCHED && note.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && !note.crossStaffBeam();
    }

    private static PrintedSlurContours.Bow read(byte[] ink, byte[] labels, int width,
            int left, int top, int w, int h, StaffPitchTrack track,
            PrintedSlurOwners.Head a, PrintedSlurOwners.Head b, float gap, boolean half, boolean raised) {
        PrintedSlurContours.Bow found = null;
        for (var part : OuterRuleSlurInk.symbolComponents(ink, labels, width, left, top, w, h).components()) {
            float startOffset = part.left + left - a.x();
            if (part.left == 0 || part.right == w - 1 || part.top == 0 || part.bottom == h - 1
                    || part.right - part.left < gap * 2.45f || Math.abs(part.right + left - b.x()) > gap * .42f
                    || (raised ? startOffset < gap || startOffset > gap * 1.52f : Math.abs(startOffset) > gap * .42f))
                continue;
            var columns = BeamedPairSlurs.railColumns(part, w, left, top, ink, labels, width, track, gap, .52f, half);
            var bow = PrintedSlurContours.fitPixelCells(columns, track);
            if (bow == null || !bow.above() || bow.asymmetric() || bow.rmsInGaps() > .061f
                    || bow.bendInGaps() < .61f || bow.bendInGaps() > (half ? 1.32f : 1.56f)
                    || !staffShape(bow, track, gap, half)) continue;
            if (found != null) return null;
            found = bow;
        }
        return found;
    }

    private static boolean staffShape(PrintedSlurContours.Bow bow, StaffPitchTrack track, float gap, boolean half) {
        float start = depth(bow.start(), track) / gap, stop = depth(bow.end(), track) / gap;
        float apex = Float.POSITIVE_INFINITY;
        for (var p : bow.points()) apex = Math.min(apex, depth(p, track) / gap);
        return half ? start >= -1.2f && start <= -.24f && stop >= .11f && stop <= .98f && apex <= -.54f
                : start >= -.65f && start <= .37f && stop >= -1.55f && stop <= -.25f && apex <= -1.05f;
    }

    private static float depth(PrintedSlurContours.Point p, StaffPitchTrack track) {
        var staff = track.at(p.x());
        return p.y() - (staff[0] - 4 * staff[1]);
    }

    private static boolean sameRibbon(PrintedSlurContours.Bow raw, PrintedSlurContours.Bow ready,
            StaffPitchTrack track, float gap, boolean half) {
        if (OuterRuleSlurInk.sameStroke(raw, ready)) return true;
        if (!half || ready == null || Math.abs(raw.start().x() - ready.start().x()) > 2
                || Math.abs(raw.start().y() - ready.start().y()) > 2
                || Math.abs(raw.end().x() - ready.end().x()) > 2
                || Math.abs(raw.bendInGaps() - ready.bendInGaps()) > .16f
                || Math.abs(depth(raw.end(), track)) > gap * .42f
                || Math.abs(depth(ready.end(), track)) > gap * .42f) return false;
        // One plane may lose the final tapered column where the tip leaves the rule.
        // Compare the same physical column at the shorter endpoint before accepting it.
        var shorter = raw.end().x() <= ready.end().x() ? raw : ready;
        var longer = shorter == raw ? ready : raw;
        return longer.points().stream().anyMatch(p -> p.x() == shorter.end().x()
                && Math.abs(p.y() - shorter.end().y()) <= 2);
    }

    private static ScoreSlurPages.Span bind(String id, int page, PrintedSlurContours.Bow bow,
            PrintedSlurOwners.Head a, PrintedSlurOwners.Head b, boolean raised,
            List<PrintedSlurOwners.Head> lane, Set<PrintedSlurOwners.Tie> ties, byte[] ink,
            int width, int height, StaffPitchTrack track, float gap) {
        if (raised)
            return OuterRuleSlurInk.ownsRaisedStemStart(bow, track, lane, a, b, ink, width, height, gap)
                    ? PrintedSlurOwners.geometryBinding(id, page, bow, a, b, width, height).span().orElse(null)
                    : null;
        var bound = PrintedSlurOwners.resolve(id, page, bow, lane, ties, ink, width, height, track).span().orElse(null);
        return connects(bound, page, a, b) ? bound : null;
    }

    private static boolean connects(ScoreSlurPages.Span span, int page,
            PrintedSlurOwners.Head a, PrintedSlurOwners.Head b) {
        return span != null && span.start().pageIndex() == page
                && span.start().noteIndex() == a.owner() && span.end().noteIndex() == b.owner();
    }
}
