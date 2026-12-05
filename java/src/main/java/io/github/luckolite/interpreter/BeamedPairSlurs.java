// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/** Reads complete slurs on the side opposite a short, evenly spaced printed beam group. */
final class BeamedPairSlurs {
    private static final int INK_LIMIT = 150;

    private BeamedPairSlurs() {}

    static ScoreSlurSource append(ScoreSlurSource source, ScorePageInterpretation score, int page,
            List<PrintedSlurOwners.Head> heads,
            List<PrintedSlurPageCapture.Frame<PrintedSlurOwners.Head>> frames,
            byte[] original, byte[] prepared, byte[] labels, int width, int height,
            Set<PrintedSlurOwners.Tie> ties) {
        if (original == null || prepared == null || original == prepared || labels == null
                || original.length != (long) width * height || prepared.length != original.length
                || labels.length != original.length) return source;
        var spans = new ArrayList<>(source.spans());
        var pending = new ArrayList<>(source.candidates());
        var notes = score.notes();
        long remaining = 400_000;
        int refits = 20;
        for (int i = 0; i + 1 < heads.size(); i++) {
            var a = heads.get(i);
            var first = notes.get(a.owner());
            boolean above = first.stemDirection() == -1 && first.beamCount() == 2;
            int distance = above ? 2 : 1;
            if (i + distance >= heads.size() || !owner(a, first, above)) continue;
            var b = heads.get(i + distance);
            var last = notes.get(b.owner());
            if (!owner(b, last, above) || first.measureIndex() != last.measureIndex()
                    || b.owner() != a.owner() + distance || a.voice() != b.voice() || a.attack() >= b.attack()
                    || b.soundingPitch() == a.soundingPitch() || last.tiedFromPrevious()
                    || ties.contains(new PrintedSlurOwners.Tie(a.owner(), b.owner()))
                    || spans.stream().anyMatch(s -> s.start().pageIndex() == page
                            && s.start().noteIndex() == a.owner())) continue;
            int rise = last.staffStep() - first.staffStep();
            if (above ? !monotone(notes, a, heads.get(i + 1), b, rise)
                    : Math.abs(rise) < 2 || Math.abs(rise) > 5) continue;

            var track = tracksFor(frames, a, b);
            var bar = score.measures().get(first.measureIndex());
            float gap = track == null
                    ? (bar.bottom() - bar.top()) * height / 8.5f : track.at(a.x())[1];
            float span = (b.x() - a.x()) / gap;
            if (gap < 11 || gap > 19 || (above ? span < 6.6f || span > 10.6f : span < 3.15f || span > 4.25f))
                continue;
            float floorA = a.y() + first.staffStep() * gap * .5f;
            float floorB = b.y() + last.staffStep() * gap * .5f;
            int left = Math.round(a.x() - gap * .62f), right = Math.round(b.x() + gap * .62f);
            int top = Math.round(Math.min(a.y(), b.y()) - gap * (above ? 4.3f : .3f));
            int bottom = Math.round(Math.max(a.y(), b.y()) + gap * (above ? .22f : 2.65f));
            if (left < 0 || right >= width || top < 0 || bottom >= height || top >= bottom) continue;
            int w = right - left + 1, h = bottom - top + 1;
            remaining -= 2L * w * h;
            if (remaining < 0) return source;
            if (track == null) {
                if (refits-- == 0) return source;
                track = localRules(original, prepared, width, height, a.x(), b.x(), floorA, floorB, gap);
                if (track == null) continue;
            }
            if (Math.abs(track.at(a.x())[0] - floorA) > gap * .4f
                    || Math.abs(track.at(b.x())[0] - floorB) > gap * .4f) continue;
            var raw = read(original, labels, width, left, top, w, h, track, a, b, gap, above);
            if (raw == null) continue;
            var ready = read(prepared, labels, width, left, top, w, h, track, a, b, gap, above);
            if (!OuterRuleSlurInk.sameStroke(raw, ready)) continue;
            var lane = heads.subList(Math.max(0, i - 2), Math.min(heads.size(), i + distance + 3));
            String id = "printed-page-" + page + "-masked-beamed-arc-" + a.owner();
            var rawOwned = PrintedSlurOwners.resolve(id, page, raw, lane, ties, original, width, height, track)
                    .span().orElse(null);
            var readyOwned = PrintedSlurOwners.resolve(id, page, ready, lane, ties, prepared, width, height, track)
                    .span().orElse(null);
            if (!connects(rawOwned, page, a, b) || !connects(readyOwned, page, a, b)) continue;
            spans.add(rawOwned);
            pending.removeIf(s -> connects(s, page, a, b));
        }
        return spans.size() == source.spans().size() ? source : ScoreSlurSource.capture(
                spans, pending, List.of(new ScoreSlurPages.Page(page, notes.size())));
    }

    private static boolean owner(PrintedSlurOwners.Head head, ScoreNoteEvent note, boolean above) {
        return !head.grace() && head.staffCount() == 1 && head.soundingPitch() >= 0
                && note.kind() == ScoreNoteEvent.Kind.PITCHED && note.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && !note.crossStaffBeam() && note.beamCount() == (above ? 2 : 1)
                && note.stemDirection() == (above ? -1 : 1)
                && (note.articulations() & NoteArticulation.STACCATO) == 0;
    }

    private static boolean monotone(List<ScoreNoteEvent> notes, PrintedSlurOwners.Head a,
            PrintedSlurOwners.Head mid, PrintedSlurOwners.Head b, int rise) {
        var first = notes.get(a.owner());
        var interior = notes.get(mid.owner());
        return Math.abs(rise) == 4 && interior.staffStep() - first.staffStep() == rise / 2
                && owner(mid, interior, true) && interior.measureIndex() == first.measureIndex()
                && mid.voice() == a.voice() && mid.attack() > a.attack() && mid.attack() < b.attack()
                && Math.abs(mid.x() - (a.x() + b.x()) * .5f) <= (b.x() - a.x()) * .05f;
    }

    private static boolean connects(ScoreSlurPages.Span span, int page,
            PrintedSlurOwners.Head a, PrintedSlurOwners.Head b) {
        return span != null && span.start().pageIndex() == page
                && span.start().noteIndex() == a.owner() && span.end().noteIndex() == b.owner();
    }

    private static StaffPitchTrack tracksFor(List<PrintedSlurPageCapture.Frame<PrintedSlurOwners.Head>> frames,
            PrintedSlurOwners.Head a, PrintedSlurOwners.Head b) {
        for (var frame : frames)
            if (frame.heads().contains(a) && frame.heads().contains(b)
                    && frame.track().verifiedAt(a.x()) && frame.track().verifiedAt(b.x()))
                return frame.track();
        return null;
    }

    static StaffPitchTrack localRules(byte[] original, byte[] prepared, int width, int height,
            float left, float right, float startFloor, float endFloor, float gap) {
        var samples = new ArrayList<float[]>();
        for (int i = 0; i <= 6; i++) {
            float t = i / 6f;
            float x = left + (right - left) * t, expected = startFloor + (endFloor - startFloor) * t;
            var a = PrintedDirectionStaff.printedRules(original, width, height, x, expected, gap);
            var b = PrintedDirectionStaff.printedRules(prepared, width, height, x, expected, gap);
            if (a == null || b == null || Math.abs(a[0] - expected) > gap * .38f
                    || Math.abs(a[0] - b[0]) > gap * .16f || Math.abs(a[1] - b[1]) > gap * .09f) continue;
            samples.add(new float[] {x, (a[0] + b[0]) * .5f, (a[1] + b[1]) * .5f});
        }
        if (samples.size() < 6 || samples.get(0)[0] != left || Math.abs(samples.get(samples.size() - 1)[0] - right) > .01f)
            return null;
        return StaffPitchTrack.fromVerifiedSamples(samples);
    }

    private static PrintedSlurContours.Bow read(byte[] ink, byte[] labels, int width, int left, int top,
            int w, int h, StaffPitchTrack track, PrintedSlurOwners.Head a, PrintedSlurOwners.Head b,
            float gap, boolean above) {
        PrintedSlurContours.Bow accepted = null;
        for (var part : OuterRuleSlurInk.symbolComponents(ink, labels, width, left, top, w, h).components()) {
            if (part.left == 0 || part.right == w - 1 || part.top == 0 || part.bottom == h - 1
                    || Math.abs(part.left + left - a.x()) > gap * .4f
                    || Math.abs(part.right + left - b.x()) > gap * .4f) continue;
            var columns = above ? railColumns(part, w, left, top, ink, labels, width, track, gap)
                    : DetachedLedgerSlurComponents.columns(part, w, gap * 1.24f, left, top);
            var bow = PrintedSlurContours.fitPixelCells(columns, track);
            if (bow == null || bow.above() != above || bow.asymmetric() || bow.rmsInGaps() > .077f
                    || bow.bendInGaps() < .59f || bow.bendInGaps() > (above ? 1.62f : 1.35f)
                    || !nearHead(bow.start(), a, gap, above) || !nearHead(bow.end(), b, gap, above)) continue;
            if (!above) {
                float farthest = Float.NEGATIVE_INFINITY;
                for (var point : bow.points())
                    farthest = Math.max(farthest, point.y() - track.at(point.x())[0]);
                if (farthest < gap * .46f || farthest > gap * 2.8f) continue;
            }
            if (accepted != null) return null;
            accepted = bow;
        }
        return accepted;
    }

    /** Defer only contaminated ruled columns; their interpolated stroke must still have real ink. */
    private static List<PrintedSlurContours.ForeignRun> railColumns(RawNumeralComponents.Component part,
            int stride, int left, int top, byte[] ink, byte[] labels, int width, StaffPitchTrack track, float gap) {
        return railColumns(part, stride, left, top, ink, labels, width, track, gap, .42f, false);
    }

    static List<PrintedSlurContours.ForeignRun> railColumns(RawNumeralComponents.Component part,
            int stride, int left, int top, byte[] ink, byte[] labels, int width, StaffPitchTrack track,
            float gap, float bandWidth, boolean allowRailTail) {
        int n = part.right - part.left + 1;
        int[] low = new int[n], high = new int[n], counts = new int[n];
        Arrays.fill(low, Integer.MAX_VALUE);
        for (int i = 0; i < part.size(); i++) {
            int cell = part.pixel(i), x = cell % stride - part.left, y = top + cell / stride;
            low[x] = Math.min(low[x], y);
            high[x] = Math.max(high[x], y);
            counts[x]++;
        }
        var cols = new ArrayList<PrintedSlurContours.ForeignRun>(n);
        int maxWidth = Math.round(gap * bandWidth), skipped = 0;
        for (int i = 0; i < n; i++) {
            int x = left + part.left + i;
            if (counts[i] == 0) return List.of();
            if (counts[i] != high[i] - low[i] + 1 || counts[i] > maxWidth) {
                if (i == 0 || (i == n - 1 && !allowRailTail) || ++skipped > n * .095f
                        || high[i] - low[i] + 1 > gap * .65f
                        || !nearRule(x, (low[i] + high[i]) * .5f, track, gap)) return List.of();
                continue;
            }
            cols.add(new PrintedSlurContours.ForeignRun(x, List.of(new PrintedSlurContours.RawBand(low[i], high[i]))));
        }
        for (int i = 1; i < cols.size(); i++) {
            var a = cols.get(i - 1);
            var b = cols.get(i);
            int dx = b.x() - a.x();
            if (dx <= 1) continue;
            if (dx - 1 > Math.round(gap * .40f)) return List.of();
            var c = a.members().get(0);
            var d = b.members().get(0);
            float start = (c.first() + c.last()) * .5f, end = (d.first() + d.last()) * .5f;
            for (int x = a.x() + 1; x < b.x(); x++) {
                int y = Math.round(start + (end - start) * (x - a.x()) / dx);
                if (!symbolInk(ink, labels, width, x, y)) return List.of();
            }
        }
        return cols;
    }

    private static boolean symbolInk(byte[] ink, byte[] labels, int width, int x, int y) {
        for (int dy = -2; dy <= 2; dy++) {
            int i = (y + dy) * width + x;
            if (i >= 0 && i < ink.length && labels[i] == OmrMeasurePostProcessor.SYMBOL
                    && (ink[i] & 255) <= INK_LIMIT) return true;
        }
        return false;
    }

    private static boolean nearRule(int x, float y, StaffPitchTrack track, float gap) {
        var staff = track.at(x);
        float phase = (staff[0] - y) / staff[1];
        int rule = Math.round(phase);
        return rule >= 0 && rule <= 4 && Math.abs(y - (staff[0] - rule * staff[1])) <= gap * .31f;
    }

    private static boolean nearHead(PrintedSlurContours.Point point, PrintedSlurOwners.Head head,
            float gap, boolean above) {
        float clearance = above ? head.y() - point.y() : point.y() - head.y();
        return clearance >= gap * .68f && clearance <= gap * (above ? 1.30f : 1.64f);
    }
}
