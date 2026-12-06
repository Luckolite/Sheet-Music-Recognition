// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Restores omitted beam links when the printed shafts and rails agree across the two rasters. */
final class PrintedBeamCompletion {
    private PrintedBeamCompletion() {}

    private record Head(ScoreNoteEvent note, float x, float y, PlayingTechniqueDetector.Staff staff) {}
    private record Planes(byte[] prepared, byte[] raw, int width, int height) {}

    static ScorePageInterpretation apply(ScorePageInterpretation score, byte[] prepared, byte[] raw,
            int width, int height, List<PlayingTechniqueDetector.Staff> staffs) {
        if (width < 1 || height < 1 || raw == null || prepared == null || raw == prepared
                || prepared.length != (long) width * height || raw.length != prepared.length) return score;
        var planes = new Planes(prepared, raw, width, height);
        score = restoreThreeUpperQuartets(score, planes, staffs);
        var source = score.beamSource();
        var notes = score.notes();
        var occupied = new HashSet<ScoreBeamSource.Anchor>();
        var seen = new HashSet<ScoreBeamSource.Anchor>();
        for (var origin : source.noteOrigins()) {
            if (origin.isPresent() && !seen.add(origin.get())) occupied.add(origin.get());
        }
        for (var group : source.groups())
            for (var column : group.columns()) occupied.addAll(column.members());
        for (var column : source.detachedColumns()) occupied.addAll(column.members());
        var groups = new ArrayList<>(source.groups());
        var resolved = source.resolve().groups();
        for (int i = 0; i < resolved.size(); i++) {
            var group = resolved.get(i);
            var original = group.source();
            if (!original.hooks().isEmpty() || original.tupletMark() != null
                    || group.columns().stream().anyMatch(c -> c.owners().size() != 1
                            || c.source().members().size() != 1 || !c.usable())) continue;
            int first = group.columns().get(0).owners().get(0);
            int last = group.columns().get(group.columns().size() - 1).owners().get(0);
            if (last - first + 1 != group.columns().size()) continue;
            var completed = completeSecondaryRail(score, planes, staffs, original, first);
            if (completed != original) {
                groups.set(i, completed);
                original = completed;
            }
            int mask = original.bridges().get(0);
            if ((mask != 1 && mask != 3) || original.bridges().stream().anyMatch(bridge -> bridge != mask))
                continue;
            var mixedTail = mixedTripletTail(score, planes, staffs, source, occupied, original, first, last);
            if (mixedTail != null) {
                groups.set(i, mixedTail);
                continue;
            }
            var left = column(source, occupied, first - 1);
            var right = column(source, occupied, last + 1);
            var start = original.columns().get(0);
            if (left != null && (!samePage(start, left) || !edge(score, planes, staffs, first - 1, first, mask)))
                left = null;
            if (right != null && (!samePage(start, right) || !edge(score, planes, staffs, last, last + 1, mask)))
                right = null;
            if (left == null && right == null) continue;
            var columns = new ArrayList<>(original.columns());
            var bridges = new ArrayList<>(original.bridges());
            if (left != null) {
                columns.add(0, left);
                bridges.add(0, mask);
                occupied.addAll(left.members());
            }
            if (right != null) {
                columns.add(right);
                bridges.add(mask);
                occupied.addAll(right.members());
            }
            groups.set(i, new ScoreBeamSource.Group(original.id(), columns, bridges, List.of()));
        }
        for (int i = 0; i + 1 < notes.size(); i++) {
            var a = column(source, occupied, i);
            var b = column(source, occupied, i + 1);
            if (a == null || b == null || !samePage(a, b)) continue;
            boolean grace = gracePair(score, planes, staffs, i);
            if (grace) {
                add(groups, occupied, List.of(a, b), List.of(1));
                continue;
            }
            var c = column(source, occupied, i + 2);
            if (c == null || !samePage(a, c) || !eighthTriplet(notes.get(i)) || !eighthTriplet(notes.get(i + 1))
                    || !eighthTriplet(notes.get(i + 2)) || !edge(score, planes, staffs, i, i + 1, 1)
                    || !edge(score, planes, staffs, i + 1, i + 2, 1)) continue;
            add(groups, occupied, List.of(a, b, c), List.of(1, 1));
        }
        return groups.equals(source.groups()) ? score
                : score.withBeamSource(new ScoreBeamSource(groups, source.detachedColumns(), source.noteOrigins()));
    }

    /** Some terminal shafts lose the second rail until the complete upper lane is known. */
    private static ScorePageInterpretation restoreThreeUpperQuartets(
            ScorePageInterpretation score, Planes planes, List<PlayingTechniqueDetector.Staff> staffs) {
        var notes = score.notes();
        var source = score.beamSource();
        if (source.noteOrigins().size() != notes.size() || notes.size() < 12) return score;
        var byMeasure = new java.util.LinkedHashMap<Integer, List<Integer>>();
        for (int index = 0; index < notes.size(); index++) {
            var note = notes.get(index);
            if (note.staffCount() == 2 && note.staffIndex() == 0
                    && note.measureIndex() >= 0 && note.measureIndex() < score.measures().size())
                byMeasure.computeIfAbsent(note.measureIndex(), ignored -> new ArrayList<>()).add(index);
        }
        for (var rest : score.rests())
            if (rest.staffIndex() == 0) byMeasure.remove(rest.measureIndex());
        List<ScoreNoteEvent> edited = null;
        var changed = new HashSet<Integer>();
        for (var entry : byMeasure.entrySet()) {
            var owners = entry.getValue();
            if (owners.size() != 12 || owners.stream().noneMatch(i -> notes.get(i).beamCount() == 1)
                    || owners.stream().anyMatch(i -> !ordinaryDownstemHead(notes.get(i)))) continue;
            owners.sort(java.util.Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
            var bar = score.measures().get(entry.getKey());
            float gap = upperQuartetGap(notes.get(owners.get(0)), bar, planes, staffs);
            if (gap == 0 || bar.cadenceQuarterBeats() != 0) continue;
            var firstOrigin = source.noteOrigins().get(owners.get(0));
            if (firstOrigin.isEmpty()) continue;
            var heads = new ArrayList<ClosedSixteenthDyads.Head>(12);
            for (int owner : owners) {
                var note = notes.get(owner);
                float x = (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * planes.width();
                heads.add(new ClosedSixteenthDyads.Head(owner, note.withBeamAndStem(2, -1),
                        x, note.pageY() * planes.height()));
            }
            if (!threePairedClosedQuartets(heads, planes, gap)) continue;
            var rebuilt = ClosedSixteenthDyads.replaceMonophonicDoubleRails(
                    source, firstOrigin.get().pageIndex(), heads);
            if (rebuilt == source) continue;
            source = rebuilt;
            if (edited == null) edited = new ArrayList<>(notes);
            for (var head : heads)
                if (!head.note().equals(notes.get(head.owner()))) {
                    edited.set(head.owner(), head.note());
                    changed.add(head.owner());
                }
        }
        return edited == null ? score
                : score.withNotes(edited, java.util.stream.IntStream.range(0, notes.size()).boxed().toList())
                        .withBeamSource(source)
                        .withClockContextSource(score.clockContextSource().withoutNoteObservations(changed));
    }

    private static boolean ordinaryDownstemHead(ScoreNoteEvent note) {
        return note.kind() == ScoreNoteEvent.Kind.PITCHED && note.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && note.beamCount() >= 1 && note.beamCount() <= 2 && note.stemDirection() <= 0
                && note.unbeamedDurationBeats() == 0 && note.augmentationDots() == 0
                && note.tupletDivisor() == 1 && note.tupletNormalNotes() == 1
                && !note.crossStaffBeam() && (note.articulations() & NoteOrnament.GRACE) == 0
                && NoteOrnament.tremoloBeams(note.articulations()) == 0
                && note.leadingRestBeats() == 0 && note.followingRestBeats() == 0;
    }

    private static float upperQuartetGap(ScoreNoteEvent first, MeasureRegion bar, Planes planes,
            List<PlayingTechniqueDetector.Staff> staffs) {
        float y = first.pageY() * planes.height();
        for (var staff : staffs)
            if (staff.count() == 2 && staff.index() == 0 && staff.gap() >= 11 && staff.gap() <= 29
                    && staff.top() >= bar.top() * planes.height() - staff.gap()
                    && staff.bottom() <= bar.bottom() * planes.height() + staff.gap()
                    && Math.abs(y - (staff.bottom() - first.staffStep() * staff.gap() * .5f))
                            <= staff.gap() * .7f) return staff.gap();
        return 0;
    }

    private static boolean threePairedClosedQuartets(List<ClosedSixteenthDyads.Head> heads,
            Planes planes, float gap) {
        var x = new float[4];
        var y = new float[4];
        for (int group = 0; group < 12; group += 4) {
            for (int i = 0; i < 4; i++) {
                var head = heads.get(group + i);
                x[i] = head.x();
                y[i] = head.y();
            }
            if (PairedGraceBeamInk.closedDownstemQuartet(
                    planes.prepared(), planes.raw(), planes.width(), planes.height(), x, y, gap) == null)
                return false;
        }
        return true;
    }

    private static ScoreBeamSource.Group completeSecondaryRail(
            ScorePageInterpretation score, Planes planes, List<PlayingTechniqueDetector.Staff> staffs,
            ScoreBeamSource.Group group, int first) {
        if (!group.bridges().contains(3) || !group.bridges().contains(1)) return group;
        var bridges = new ArrayList<>(group.bridges());
        for (int i = 0; i < bridges.size(); i++) {
            if (bridges.get(i) == 1 && edge(score, planes, staffs, first + i, first + i + 1, 3))
                bridges.set(i, 3);
        }
        return bridges.equals(group.bridges()) ? group
                : new ScoreBeamSource.Group(group.id(), group.columns(), bridges, List.of());
    }

    /** Two sixteenths can begin the same triplet as two following eighths. */
    private static ScoreBeamSource.Group mixedTripletTail(
            ScorePageInterpretation score, Planes planes, List<PlayingTechniqueDetector.Staff> staffs,
            ScoreBeamSource source, Set<ScoreBeamSource.Anchor> occupied, ScoreBeamSource.Group group,
            int first, int last) {
        var notes = score.notes();
        if (last != first + 1 || last + 2 >= notes.size() || !group.bridges().equals(List.of(3))
                || !eighthTriplet(notes.get(last + 1)) || !eighthTriplet(notes.get(last + 2))
                || !ClosedMonophonicSixteenths.regularBeamHead(notes.get(first), 2)
                || notes.get(first).tupletDivisor() != 3 || notes.get(first).tupletNormalNotes() != 2) return null;
        var third = column(source, occupied, last + 1);
        var fourth = column(source, occupied, last + 2);
        var start = group.columns().get(0);
        if (third == null || fourth == null || !samePage(start, third) || !samePage(start, fourth)
                || !edge(score, planes, staffs, last, last + 1, 1, 2)
                || !edge(score, planes, staffs, last + 1, last + 2, 1)) return null;
        occupied.addAll(third.members());
        occupied.addAll(fourth.members());
        var columns = new ArrayList<>(group.columns());
        columns.add(third);
        columns.add(fourth);
        return new ScoreBeamSource.Group(group.id(), columns, List.of(3, 1, 1), List.of());
    }

    private static ScoreBeamSource.Column column(ScoreBeamSource source, Set<ScoreBeamSource.Anchor> occupied,
            int owner) {
        if (owner < 0 || owner >= source.noteOrigins().size()) return null;
        return source.noteOrigins().get(owner).filter(a -> !occupied.contains(a))
                .map(a -> new ScoreBeamSource.Column(List.of(a))).orElse(null);
    }

    private static boolean samePage(ScoreBeamSource.Column a, ScoreBeamSource.Column b) {
        return a.members().get(0).pageIndex() == b.members().get(0).pageIndex();
    }

    private static void add(List<ScoreBeamSource.Group> groups, Set<ScoreBeamSource.Anchor> occupied,
            List<ScoreBeamSource.Column> columns, List<Integer> bridges) {
        var first = columns.get(0).members().get(0);
        groups.add(new ScoreBeamSource.Group("beam-completion:" + first.pageIndex() + ":" + first.noteIndex(),
                columns, bridges, List.of()));
        for (var column : columns) occupied.addAll(column.members());
    }

    private static boolean eighthTriplet(ScoreNoteEvent note) {
        return ClosedMonophonicSixteenths.regularBeamHead(note, 1)
                && note.tupletDivisor() == 3 && note.tupletNormalNotes() == 2;
    }

    private static boolean edge(ScorePageInterpretation score, Planes planes,
            List<PlayingTechniqueDetector.Staff> staffs, int first, int second, int mask) {
        return edge(score, planes, staffs, first, second, mask, Integer.bitCount(mask));
    }

    private static boolean edge(ScorePageInterpretation score, Planes planes,
            List<PlayingTechniqueDetector.Staff> staffs, int first, int second, int mask, int firstLevels) {
        var a = score.notes().get(first);
        var b = score.notes().get(second);
        int levels = Integer.bitCount(mask);
        if (!sameStaffBar(a, b) || !ClosedMonophonicSixteenths.regularBeamHead(a, firstLevels)
                || !ClosedMonophonicSixteenths.regularBeamHead(b, levels)
                || a.stemDirection() != b.stemDirection() || a.tupletDivisor() != b.tupletDivisor()
                || a.tupletNormalNotes() != b.tupletNormalNotes() || a.augmentationDots() != 0
                || b.augmentationDots() != 0
                || score.rests().stream().anyMatch(r -> r.measureIndex() == a.measureIndex()
                        && r.staffIndex() == a.staffIndex() && r.positionInMeasure() > a.positionInMeasure()
                        && r.positionInMeasure() < b.positionInMeasure())) return false;
        var left = head(score, planes, staffs, a);
        var right = head(score, planes, staffs, b);
        if (left == null || right == null || left.staff() != right.staff()) return false;
        float gap = left.staff().gap();
        float span = right.x() - left.x();
        if (span < gap * 1.25f || span > gap * 3.8f) return false;
        var pl = shaft(planes.prepared(), planes, left, null);
        var pr = shaft(planes.prepared(), planes, right, null);
        if (!rails(planes.prepared(), planes, left.staff(), pl, pr, levels)) return false;
        var rl = shaft(planes.raw(), planes, left, levels == 2 ? pl : null);
        var rr = shaft(planes.raw(), planes, right, levels == 2 ? pr : null);
        return rails(planes.raw(), planes, left.staff(), rl, rr, levels);
    }

    private static PrintedBeamShafts.Shaft shaft(byte[] ink, Planes planes, Head head,
            PrintedBeamShafts.Shaft positioned) {
        var candidates = PrintedBeamShafts.at(ink, planes.width(), planes.height(), head.x(), head.y(),
                head.staff().gap(), new PrintedBeamShafts.Budget(26_000));
        if (candidates.size() == 1 && candidates.get(0).direction() == -head.note().stemDirection())
            return candidates.get(0);
        if (!candidates.isEmpty() || positioned == null) return null;
        int top = Math.min(positioned.startY(), positioned.endY());
        int bottom = Math.max(positioned.startY(), positioned.endY());
        for (int x = positioned.left(); x <= positioned.right(); x++) {
            int run = 0;
            for (int y = top; y <= bottom; y++) {
                run = (ink[y * planes.width() + x] & 255) < 170 ? run + 1 : 0;
                if (run >= (bottom - top + 1) * .86f) return positioned;
            }
        }
        return null;
    }

    private static boolean rails(byte[] ink, Planes planes, PlayingTechniqueDetector.Staff staff,
            PrintedBeamShafts.Shaft a, PrintedBeamShafts.Shaft b, int levels) {
        if (a == null || b == null || a.right() >= b.left() || a.direction() != b.direction()) return false;
        float gap = staff.gap();
        if (levels == 1) return WrappedEighthTriplets.matchesBeamRails(
                ink, planes.width(), planes.height(), a, b, gap, 1);
        var track = StaffPitchTrack.linear(planes.width(), staff.bottom(), gap, 0);
        return WrappedEighthTriplets.matchesExactlyTwoBeamRails(
                ink, planes.width(), planes.height(), a, b, gap, track);
    }

    private static boolean gracePair(ScorePageInterpretation score, Planes planes,
            List<PlayingTechniqueDetector.Staff> staffs, int first) {
        var notes = score.notes();
        var a = notes.get(first);
        var b = notes.get(first + 1);
        if (!sameStaffBar(a, b) || (a.articulations() & NoteOrnament.GRACE_SLASH) == 0
                || !grace(b) || a.beamCount() != 1 || b.beamCount() != 1
                || a.stemDirection() > 0 || b.stemDirection() > 0
                || first > 0 && sameStaffBar(notes.get(first - 1), a) && grace(notes.get(first - 1))
                || first + 2 >= notes.size() || !sameStaffBar(b, notes.get(first + 2))
                || grace(notes.get(first + 2))) return false;
        var left = head(score, planes, staffs, a);
        var right = head(score, planes, staffs, b);
        return left != null && right != null && left.staff() == right.staff()
                && SingleGracePairBeamInk.provesConnection(planes.raw(), planes.prepared(), planes.width(), planes.height(),
                        left.x(), left.y(), right.x(), right.y(), left.staff().gap());
    }

    private static boolean grace(ScoreNoteEvent note) {
        return (note.articulations() & NoteOrnament.GRACE) != 0;
    }

    private static boolean sameStaffBar(ScoreNoteEvent a, ScoreNoteEvent b) {
        return a.measureIndex() == b.measureIndex() && a.staffIndex() == b.staffIndex()
                && a.staffCount() == 1 && b.staffCount() == 1;
    }

    private static Head head(ScorePageInterpretation score, Planes planes,
            List<PlayingTechniqueDetector.Staff> staffs, ScoreNoteEvent note) {
        var bar = score.measures().get(note.measureIndex());
        float x = (bar.left() + (bar.right() - bar.left()) * note.positionInMeasure()) * planes.width();
        float y = note.pageY() * planes.height();
        PlayingTechniqueDetector.Staff selected = null;
        float error = Float.POSITIVE_INFINITY;
        for (var staff : staffs) {
            if (staff.count() != 1 || staff.gap() < 8 || staff.gap() > 30) continue;
            float e = Math.abs(y - (staff.bottom() - note.staffStep() * staff.gap() * .5f));
            if (e < error) {
                selected = staff;
                error = e;
            }
        }
        return selected == null || error > selected.gap() * .8f ? null : new Head(note, x, y, selected);
    }
}
