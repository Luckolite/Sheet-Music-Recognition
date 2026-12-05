// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Recover long slurs when dense downstem beams obscure the lower rules in a local staff strip. */
final class LocalBeamSlurs {
    private static final float[] STAFF_SAMPLES =
            {-.30f, -.20f, -.10f, 0, .125f, .25f, .375f, .50f, .625f, .75f, .875f, 1, 1.125f};

    private LocalBeamSlurs() {}

    static ScoreSlurSource append(ScoreSlurSource source, int page, ScorePageInterpretation score,
            List<PrintedSlurOwners.Head> heads, byte[] original, byte[] prepared, byte[] labels,
            int width, int height, Set<PrintedSlurOwners.Tie> ties) {
        if (original == null || original == prepared || original.length != (long) width * height
                || prepared.length != original.length || labels == null || labels.length != original.length)
            return source;
        var spans = new ArrayList<>(source.spans());
        var pending = new ArrayList<>(source.candidates());
        var notes = score.notes();
        int remaining = 12;
        for (int i = 0; i + 4 < heads.size();) {
            int start = i++;
            var first = heads.get(start);
            var a = notes.get(first.owner());
            if (!eligible(first, a)) continue;
            while (i < heads.size() && continues(heads.get(i - 1), heads.get(i), a, notes)) i++;
            var group = heads.subList(start, i);
            if (group.size() < 5 || group.size() > 8) continue;
            var last = group.get(group.size() - 1);
            var b = notes.get(last.owner());
            if (first.soundingPitch() == last.soundingPitch() || spans.stream().anyMatch(s ->
                    s.start().pageIndex() == page && s.start().noteIndex() == first.owner()
                            && s.placement() == ScoreSlurSpan.Placement.ABOVE)) continue;
            var bar = score.measures().get(a.measureIndex());
            float gap = (bar.bottom() - bar.top()) * height / 8.5f;
            float span = last.x() - first.x();
            if (gap < 9 || gap > 20 || span < gap * 17 || span > gap * 29 || !even(group, span))
                continue;
            int left = Math.round(first.x() - gap * .8f), right = Math.round(last.x() + gap * .8f);
            int top = Math.round(Math.min(first.y(), last.y()) - gap * 5);
            int bottom = Math.round(Math.max(first.y(), last.y()) - gap * .5f);
            if (left < 0 || right >= width || top < 0 || bottom >= height || top >= bottom)
                continue;
            if (remaining-- == 0) break;
            float firstFloor = first.y() + a.staffStep() * gap * .5f;
            float lastFloor = last.y() + b.staffStep() * gap * .5f;
            boolean completeGroup = group.size() == 6;
            var terminal = completeGroup && endsSystem(score.measures(), a.measureIndex(), bar, last.x(), width, gap)
                    ? bar : null;
            var rawTrack = localTrack(original, width, height, first.x(), span, firstFloor, lastFloor, gap, terminal);
            var readyTrack = localTrack(prepared, width, height, first.x(), span, firstFloor, lastFloor, gap, terminal);
            if (rawTrack == null || readyTrack == null || !consistentStaff(group, notes, rawTrack, readyTrack))
                continue;
            var lane = heads.subList(Math.max(0, start - 2), Math.min(heads.size(), i + 2));
            var raw = read(original, labels, width, height, rawTrack, lane, first, last,
                    left, top, right, bottom, gap, page, ties);
            var ready = raw == null ? null : read(prepared, labels, width, height, readyTrack,
                    lane, first, last, left, top, right, bottom, gap, page, ties);
            if (ready == null || !agree(raw.bow(), ready.bow(), gap)) {
                if (!completeGroup) continue;
                raw = completeSymbol(original, labels, width, height, rawTrack, lane, first, last,
                        left, top, right, bottom, gap, page, ties);
                if (raw == null) continue;
                ready = completeSymbol(prepared, labels, width, height, readyTrack, lane, first, last,
                        left, top, right, bottom, gap, page, ties);
                if (ready == null || !agree(raw.bow(), ready.bow(), gap)) continue;
            }
            var accepted = ready.span();
            spans.add(accepted);
            pending.removeIf(s -> s.start().equals(accepted.start()) && s.end().equals(accepted.end()));
        }
        return spans.size() == source.spans().size() ? source
                : ScoreSlurSource.capture(spans, pending, List.of(new ScoreSlurPages.Page(page, notes.size())));
    }

    private static boolean eligible(PrintedSlurOwners.Head head, ScoreNoteEvent note) {
        return !head.grace() && head.soundingPitch() >= 0 && head.staffCount() == 1
                && note.kind() == ScoreNoteEvent.Kind.PITCHED && note.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && !note.tiedFromPrevious() && !note.crossStaffBeam()
                && note.beamCount() == 2 && note.stemDirection() == -1
                && note.augmentationDots() == 0 && note.tupletDivisor() == 1;
    }

    private static boolean continues(PrintedSlurOwners.Head prior, PrintedSlurOwners.Head head,
            ScoreNoteEvent first, List<ScoreNoteEvent> notes) {
        var note = notes.get(head.owner());
        return head.owner() == prior.owner() + 1 && head.attack() > prior.attack()
                && head.x() > prior.x() && head.voice() == prior.voice()
                && note.measureIndex() == first.measureIndex()
                && note.clefBottomDiatonic() == first.clefBottomDiatonic() && eligible(head, note);
    }

    private static boolean even(List<PrintedSlurOwners.Head> group, float span) {
        long ticks = group.get(1).attack() - group.get(0).attack();
        float stride = span / (group.size() - 1);
        for (int i = 1; i < group.size(); i++) {
            var previous = group.get(i - 1);
            var current = group.get(i);
            if (current.attack() - previous.attack() != ticks
                    || Math.abs(current.x() - previous.x() - stride) > stride * .15f) return false;
        }
        return true;
    }

    private static boolean endsSystem(List<MeasureRegion> measures, int index, MeasureRegion bar,
            float last, int width, float gap) {
        float margin = bar.right() * width - last;
        return margin > 0 && margin <= gap * 2.7f
                && (index + 1 == measures.size() || measures.get(index + 1).top() >= bar.bottom());
    }

    private static StaffPitchTrack localTrack(byte[] ink, int width, int height, float left,
            float span, float firstFloor, float lastFloor, float gap, MeasureRegion terminal) {
        var samples = new ArrayList<float[]>();
        for (float t : STAFF_SAMPLES) {
            float x = left + t * span;
            float hint = firstFloor + t * (lastFloor - firstFloor);
            var rules = PrintedDirectionStaff.printedRules(ink, width, height, x, hint, gap);
            if (rules == null && t > 1 && terminal != null)
                rules = TerminalDirectionRails.read(ink, width, height, x, hint, gap,
                        terminal.left(), terminal.right());
            if (rules != null && Math.abs(rules[0] - hint) <= gap * .38f
                    && Math.abs(rules[1] - gap) <= gap * .12f)
                samples.add(new float[] {x, rules[0], rules[1]});
        }
        if (samples.size() < 5 || samples.get(0)[0] >= left
                || samples.get(samples.size() - 1)[0] <= left + span) return null;
        return StaffPitchTrack.fromVerifiedSamples(samples);
    }

    private static boolean consistentStaff(List<PrintedSlurOwners.Head> group, List<ScoreNoteEvent> notes,
            StaffPitchTrack raw, StaffPitchTrack ready) {
        for (var head : group) {
            var a = raw.at(head.x());
            var b = ready.at(head.x());
            int step = notes.get(head.owner()).staffStep();
            if (Math.abs(a[0] - b[0]) > a[1] * .16f || Math.abs(a[1] - b[1]) > a[1] * .08f
                    || Math.abs(a[0] - step * a[1] * .5f - head.y()) > a[1] * .48f
                    || Math.abs(b[0] - step * b[1] * .5f - head.y()) > b[1] * .48f) return false;
        }
        return true;
    }

    private record Proof(PrintedSlurContours.Bow bow, ScoreSlurPages.Span span) {}

    private static Proof read(byte[] ink, byte[] labels, int width, int height, StaffPitchTrack track,
            List<PrintedSlurOwners.Head> lane, PrintedSlurOwners.Head first, PrintedSlurOwners.Head last,
            int left, int top, int right, int bottom, float gap, int page, Set<PrintedSlurOwners.Tie> ties) {
        var hints = PrintedSlurOwners.headEvidence(lane, ink, width, height, track);
        var found = PrintedSlurContours.find(ink, labels, width, height, left, top, right, bottom,
                track, null, hints);
        if (found.limitReached()) return null;
        Proof result = null;
        for (var bow : found.bows()) {
            var proof = own(bow, ink, width, height, track, lane, first, last, gap, page, ties);
            if (proof == null) continue;
            if (result != null) return null;
            result = proof;
        }
        return result;
    }

    /** At a line intersection the slur's symbol pixels can remain connected on their own. */
    private static Proof completeSymbol(byte[] ink, byte[] labels, int width, int height, StaffPitchTrack track,
            List<PrintedSlurOwners.Head> lane, PrintedSlurOwners.Head first, PrintedSlurOwners.Head last,
            int left, int top, int right, int bottom, float gap, int page, Set<PrintedSlurOwners.Tie> ties) {
        int w = right - left + 1, h = bottom - top + 1;
        var graph = OuterRuleSlurInk.symbolComponents(ink, labels, width, left, top, w, h);
        Proof result = null;
        for (var part : graph.components()) {
            if (part.left == 0 || part.right == w - 1 || part.top == 0 || part.bottom == h - 1
                    || Math.abs(part.left + left - first.x()) > gap * .28f
                    || Math.abs(part.right + left - last.x()) > gap * .28f) continue;
            // A measured rule junction may contribute one extra pixel to an otherwise thin column.
            var columns = DetachedLedgerSlurComponents.columns(part, w, gap * 1.12f, left, top);
            var bow = PrintedSlurContours.fitPixelCells(columns, track);
            var proof = own(bow, ink, width, height, track, lane, first, last, gap, page, ties);
            if (proof == null) continue;
            if (result != null) return null;
            result = proof;
        }
        return result;
    }

    private static Proof own(PrintedSlurContours.Bow bow, byte[] ink, int width, int height, StaffPitchTrack track,
            List<PrintedSlurOwners.Head> lane, PrintedSlurOwners.Head first, PrintedSlurOwners.Head last,
            float gap, int page, Set<PrintedSlurOwners.Tie> ties) {
        if (bow == null || !bow.above() || bow.asymmetric() || bow.bendInGaps() < 1.35f || bow.bendInGaps() > 3.35f
                || bow.rmsInGaps() > .085f || !nearTip(bow.start(), first, gap)
                || !nearTip(bow.end(), last, gap)) return null;
        var bound = PrintedSlurOwners.resolve("printed-page-" + page + "-local-beam-" + first.owner(),
                page, bow, lane, ties, ink, width, height, track);
        var span = bound.span().orElse(null);
        return span != null && span.start().noteIndex() == first.owner() && span.end().noteIndex() == last.owner()
                ? new Proof(bow, span) : null;
    }

    private static boolean nearTip(PrintedSlurContours.Point tip, PrintedSlurOwners.Head head, float gap) {
        return Math.abs(tip.x() - head.x()) <= gap * .28f && head.y() - tip.y() >= gap * .6f
                && head.y() - tip.y() <= gap * 1.95f;
    }

    private static boolean agree(PrintedSlurContours.Bow raw, PrintedSlurContours.Bow ready, float gap) {
        return Math.abs(raw.start().x() - ready.start().x()) <= 2
                && Math.abs(raw.end().x() - ready.end().x()) <= 2
                && Math.abs(raw.start().y() - ready.start().y()) <= 2
                && Math.abs(raw.end().y() - ready.end().y()) <= 2
                && Math.abs(raw.bendInGaps() - ready.bendInGaps()) <= 2.5f / gap;
    }
}
