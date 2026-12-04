// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** Printed evidence and group projection for dotted arpeggio transitions. */
final class ClosedArpeggioDottedTransition {
    private ClosedArpeggioDottedTransition() {}

    static List<Integer> dottedTransitionOwners(
            MeasureRegion bar, List<ScoreNoteEvent> notes, List<Integer> row,
            byte[] gray, byte[] raw, int w, int h) {
        if (row.size() != 14 && row.size() != 15) return List.of();
        var owners = new ArrayList<>(row);
        ScoreNoteEvent alias = owners.size() == 15 ? notes.get(owners.remove(2)) : null;
        var music = owners.stream().map(notes::get).toList();
        if (!ClosedArpeggioTripletEvidence.matchesArpeggio(music)) return List.of();
        var first = music.get(0);
        if (first.augmentationDots() != 1 || music.get(3).augmentationDots() != 1) return List.of();
        for (int i = 0; i < music.size(); i++) {
            var n = music.get(i);
            int depth = i < 6 ? i % 3 == 1 ? 2 : 1 : 2;
            boolean optionalHook = i >= 6 && i % 2 == 1 && n.beamCount() == 3;
            int dots = i == 0 || i == 3 || i >= 6 && i % 2 == 0 ? 1 : 0;
            if (n.kind() != ScoreNoteEvent.Kind.PITCHED || n.staffCount() != 1 || n.staffIndex() != 0
                    || n.visualSize() != ScoreNoteEvent.VisualSize.FULL || n.stemDirection() != -1
                    || n.clefBottomDiatonic() != first.clefBottomDiatonic()
                    || n.beamCount() != depth && !optionalHook
                    || n.augmentationDots() > dots || n.unbeamedDurationBeats() != 0
                    || n.crossStaffBeam() || n.tiedFromPrevious() || n.boundaryTies() != 0
                    || n.leadingRestBeats() != 0 || n.followingRestBeats() != 0
                    || n.harmonicSemitones() != 0 || n.openStringTouch() != null
                    || (n.articulations() & NoteOrnament.GRACE) != 0
                    || !((n.tupletDivisor() == 1 && n.tupletNormalNotes() == 1)
                            || (i < 6 && n.tupletDivisor() == 3 && n.tupletNormalNotes() == 2))) return List.of();
        }
        if (alias != null && (alias.kind() != ScoreNoteEvent.Kind.PITCHED || alias.staffCount() != 1
                || alias.staffIndex() != 0 || alias.visualSize() != ScoreNoteEvent.VisualSize.FULL
                || alias.clefBottomDiatonic() != first.clefBottomDiatonic()
                || alias.stemDirection() == -1 || alias.augmentationDots() != 0 || alias.articulations() != 0
                || alias.writtenAccidental() != ScoreNoteEvent.ACCIDENTAL_FROM_KEY
                || alias.tupletDivisor() != 1 || alias.tiedFromPrevious() || alias.boundaryTies() != 0
                || alias.leadingRestBeats() != 0 || alias.followingRestBeats() != 0
                || alias.crossStaffBeam() || alias.harmonicSemitones() != 0 || alias.openStringTouch() != null))
            return List.of();
        if (!provesDottedTransition(raw, w, h, bar, music, alias)
                || gray != raw && !provesDottedTransition(gray, w, h, bar, music, alias)) return List.of();
        return owners;
    }

    private static boolean provesDottedTransition(byte[] ink, int w, int h, MeasureRegion bar,
            List<ScoreNoteEvent> music, ScoreNoteEvent alias) {
        float gap = (bar.bottom() - bar.top()) * h / 8.2f;
        if (gap < 10 || gap > 25 || !ClosedDottedSixteenths.hasClosingRule(ink, w, h, bar)) return false;
        var budget = new PrintedBeamShafts.Budget(500_000);
        var axes = new ArrayList<PrintedBeamShafts.Shaft>(music.size());
        var heads = new ArrayList<OwnedTertiaryBeamlets.Head>(music.size());
        for (int i = 0; i < music.size(); i++) {
            var note = music.get(i);
            float x = xAt(bar, note, w), y = note.pageY() * h;
            var found = PrintedBeamShafts.at(ink, w, h, x, y, gap, budget);
            if (found.size() != 1 || found.get(0).direction() != 1 || budget.refused()) return false;
            var axis = found.get(0);
            if (i > 0) {
                float advance = x - heads.get(i - 1).x();
                var prior = axes.get(i - 1);
                if (advance < 1.65f * gap || advance > 4.45f * gap
                        || !(ClosedArpeggioTripletEvidence.GROUP_STARTS.contains(i)
                                ? WrappedEighthTriplets.cutBetweenRecoveredGroups(ink, w, h, bar, prior, axis, gap)
                                : WrappedEighthTriplets.matchesBeamRails(ink, w, h, prior, axis, gap, i < 6 ? 1 : 2)))
                    return false;
            }
            axes.add(axis);
            heads.add(new OwnedTertiaryBeamlets.Head(i, note, x, y, gap));
        }
        for (int i : new int[] {0, 3, 6, 8, 10, 12}) {
            var head = heads.get(i);
            float next = Math.min(heads.get(i + 1).x(), head.x() + 2.20f * gap);
            float minimum = (i < 6 ? .98f : .75f) * gap;
            var core = WrappedTripletDotInk.singleAugmentationCore(ink, w, h, head.x(), head.y(), next, gap);
            if (core == null || core.x() - head.x() < minimum)
                core = WrappedTripletDotInk.singleAugmentationCore(
                        ink, w, h, head.x() + (i < 6 ? .24f : -.10f) * gap, head.y(), next, gap);
            if (core == null || core.x() - head.x() < minimum) return false;
        }
        for (int i : new int[] {7, 9, 11, 13}) {
            var head = heads.get(i);
            var prior = heads.get(i - 1);
            float next = i + 1 < heads.size() ? heads.get(i + 1).x() : bar.right() * w;
            if (WrappedTripletDotInk.hasIndependentCore(ink, w, h, head.x(), head.y(), next, gap)
                    || !(OwnedTertiaryBeamlets.provesMonophonicBackwardHook(ink, w, h, head, prior, gap)
                            || OwnedTertiaryBeamlets.provesBackwardHookOnJoinedRails(
                                    ink, w, h, head.x(), head.y(), prior.x(), prior.y(), gap)
                            || OwnedTertiaryBeamlets.provesBackwardHookFromStemTrace(
                                    ink, w, h, head, prior, gap))) return false;
        }
        return hasSecondaryHook(ink, w, axes.get(0), axes.get(1), gap)
                && hasSecondaryHook(ink, w, axes.get(3), axes.get(4), gap)
                && (alias == null
                        || transitionRailOwnsAlias(ink, w, h, bar, alias, axes.get(1), axes.get(2), gap, budget));
    }

    private static boolean hasSecondaryHook(byte[] ink, int width, PrintedBeamShafts.Shaft left,
            PrintedBeamShafts.Shaft right, float gap) {
        int x = (right.left() + right.right()) / 2;
        int start = (left.left() + left.right()) / 2;
        float slope = (right.endY() - left.endY()) / (float) (x - start);
        int near = Math.round(gap * .22f), reach = Math.round(gap * .68f);
        int far = Math.round(gap * 1.37f);
        if (x - far - 2 <= start || x >= width) return false;
        for (int depth = Math.round(gap * .95f); depth <= far; depth++) {
            int connected = 0, clear = 0;
            for (int d = near; d <= reach; d++) {
                int y = Math.round(right.endY() - d * slope) - depth;
                if (y >= 0 && y < ink.length / width && (ink[y * width + x - d] & 255) < 155) connected++;
            }
            for (int d = far - 3; d <= far + 2; d++) {
                int y = Math.round(right.endY() - d * slope) - depth;
                if (y >= 0 && y < ink.length / width && (ink[y * width + x - d] & 255) >= 155) clear++;
            }
            if (connected >= reach - near && clear >= 5) return true;
        }
        return false;
    }

    private static boolean transitionRailOwnsAlias(byte[] ink, int w, int h, MeasureRegion bar,
            ScoreNoteEvent alias, PrintedBeamShafts.Shaft a, PrintedBeamShafts.Shaft b, float gap,
            PrintedBeamShafts.Budget budget) {
        float x = xAt(bar, alias, w), y = alias.pageY() * h;
        int ax = (a.left() + a.right()) / 2, bx = (b.left() + b.right()) / 2;
        if (x - ax < gap * 1.1f || bx - x < gap * .60f || bx <= ax) return false;
        float slope = (b.endY() - a.endY()) / (float) (bx - ax);
        float outer = a.endY() + slope * (x - ax);
        if (slope > -.14f || slope < -.35f || outer - y < gap * .14f || outer - y > gap * .60f) return false;
        var claims = PrintedBeamShafts.at(ink, w, h, x, y, gap, budget);
        // An apparent reverse shaft may be the real terminal shaft read from its beam end.
        if (budget.refused() || claims.size() > 1) return false;
        if (!claims.isEmpty()) {
            var claim = claims.get(0);
            if (claim.direction() != -1 || claim.left() > b.right() || claim.right() < b.left()
                    || Math.abs(claim.endY() - b.startY()) > .38f * gap) return false;
        }
        int radius = Math.round(gap * .18f), span = Math.round(gap * .60f);
        int cx = Math.round(x);
        if (cx - span < 0 || cx + span >= w || y - gap < 0 || y + gap >= h) return false;
        for (int offset = -span; offset <= span; offset++) {
            int row = Math.round(y + slope * offset), dark = 0;
            for (int dy = -radius; dy <= radius; dy++)
                if ((ink[(row + dy) * w + cx + offset] & 255) < 155) dark++;
            if (dark < radius) return false;
        }
        return true;
    }

    private static float xAt(MeasureRegion bar, ScoreNoteEvent note, int width) {
        return (bar.left() + (bar.right() - bar.left()) * note.positionInMeasure()) * width;
    }

    static ScoreBeamSource projectDottedTransition(ScoreBeamSource beam,
            List<Integer> row, List<Integer> owners) {
        var anchors = owners.stream().map(i -> beam.noteOrigins().get(i).orElse(null)).toList();
        if (anchors.contains(null) || new HashSet<>(anchors).size() != owners.size()) return beam;
        int page = anchors.get(0).pageIndex();
        if (anchors.stream().anyMatch(a -> a.pageIndex() != page)) return beam;
        var local = new HashSet<>(anchors);
        for (int index : row) beam.noteOrigins().get(index).ifPresent(local::add);
        var groups = new ArrayList<ScoreBeamSource.Group>();
        var ids = new HashSet<String>();
        var tripletMarks = new ScoreBeamSource.TupletMark[] {
                ScoreBeamSource.TupletMark.UNNUMBERED, ScoreBeamSource.TupletMark.UNNUMBERED};
        for (var group : beam.groups()) {
            var members = group.columns().stream().flatMap(c -> c.members().stream()).toList();
            if (members.stream().anyMatch(local::contains)) {
                if (!local.containsAll(members)) return beam;
                if (group.tupletMark() != null && group.tupletMark().numbered()) {
                    if (members.equals(anchors.subList(0, 3))) tripletMarks[0] = group.tupletMark();
                    else if (members.equals(anchors.subList(3, 6))) tripletMarks[1] = group.tupletMark();
                    else return beam;
                }
            } else {
                groups.add(group);
                ids.add(group.id());
            }
        }
        var detached = new ArrayList<ScoreBeamSource.Column>();
        for (var column : beam.detachedColumns()) {
            if (column.members().stream().noneMatch(local::contains)) detached.add(column);
            else if (!local.containsAll(column.members()) || column.members().size() != 1) return beam;
        }
        for (int group = 0; group < 4; group++) {
            int start = ClosedArpeggioTripletEvidence.GROUP_STARTS.get(group), end = ClosedArpeggioTripletEvidence.GROUP_STARTS.get(group + 1);
            var columns = anchors.subList(start, end).stream().map(a -> new ScoreBeamSource.Column(List.of(a))).toList();
            String id = "printed-beam:" + page + ":" + anchors.get(start).noteIndex();
            if (!ids.add(id)) return beam;
            boolean triplet = group < 2;
            var backward = ScoreBeamSource.Direction.BACKWARD;
            var hooks = triplet ? List.of(new ScoreBeamSource.Hook(1, 2, backward))
                    : List.of(new ScoreBeamSource.Hook(1, 3, backward), new ScoreBeamSource.Hook(3, 3, backward));
            groups.add(new ScoreBeamSource.Group(id, columns,
                    triplet ? List.of(1, 1) : List.of(3, 3, 3), hooks,
                    triplet ? tripletMarks[group] : null));
        }
        return new ScoreBeamSource(groups, detached, beam.noteOrigins());
    }
}
