// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;

/** A long-stem dotted dyad followed by two printed beamed runs. */
final class DottedOpeningLedgerRun {
    private static final List<Integer> FIRST_RAILS = List.of(1, 3, 3);
    private static final List<Integer> LAST_RAILS = List.of(3, 3);
    private static final int[] RAIL_DEPTH = {1, 2, 2, 0, 2, 2};

    private record Beam(List<List<Integer>> columns, List<Integer> rails) {}
    private record Run(List<Integer> noteIds, int tiedReply, int detachedFlag) {
        List<Integer> replyColumn() {
            int upper = noteIds.get(2);
            return tiedReply < 0 ? List.of(upper)
                    : List.of(Math.min(upper, tiedReply), Math.max(upper, tiedReply));
        }

        Beam first() {
            return new Beam(List.of(noteIds.subList(0, 2), replyColumn(),
                    List.of(noteIds.get(3)), List.of(noteIds.get(4))), FIRST_RAILS);
        }
        Beam last() {
            return new Beam(List.of(List.of(noteIds.get(5)), List.of(noteIds.get(6)),
                    List.of(noteIds.get(7))), LAST_RAILS);
        }
    }

    private DottedOpeningLedgerRun() {}

    static ScorePageInterpretation capture(ScorePageInterpretation score, byte[] gray, byte[] raw,
            int width, int height, int page) {
        if (page < 0 || width < 1 || height < 1 || gray == null || raw == null
                || gray.length != (long) width * height || raw.length != gray.length) return score;
        score = BeamedDottedLedgerVoices.capture(score, gray, raw, width, height, page);
        var runs = runs(score, RepeatedTripleRailBass.onsets(score), 0);
        if (runs.isEmpty()) return score;
        var source = score.beamSource();
        var groups = new ArrayList<>(source.groups());
        var origins = new ArrayList<>(source.noteOrigins());
        var detached = new ArrayList<>(source.detachedColumns());
        var protectedAnchors = new HashSet<ScoreBeamSource.Anchor>();
        var groupIds = new HashSet<String>();
        for (var group : groups) {
            groupIds.add(group.id());
            group.columns().forEach(c -> protectedAnchors.addAll(c.members()));
        }
        source.detachedColumns().forEach(c -> protectedAnchors.addAll(c.members()));
        origins.forEach(origin -> origin.ifPresent(protectedAnchors::add));
        var notes = new ArrayList<>(score.notes());
        var owners = new ArrayList<>(IntStream.range(0, notes.size()).boxed().toList());
        var repaired = new HashSet<Integer>();
        for (var entry : runs.entrySet()) {
            var run = entry.getValue();
            if (run.first().columns.stream().flatMap(List::stream).anyMatch(i -> origins.get(i).isPresent()
                    || protectedAnchors.contains(new ScoreBeamSource.Anchor(page, i)))
                    || run.last().columns.stream().flatMap(List::stream).anyMatch(i -> origins.get(i).isPresent()
                    || protectedAnchors.contains(new ScoreBeamSource.Anchor(page, i)))
                    || groupIds.contains(id(run.first(), page)) || groupIds.contains(id(run.last(), page))) continue;
            var bar = score.measures().get(entry.getKey());
            float gap = gap(notes, run, height);
            if (!(gap >= 12 && gap <= 24) || !proves(raw, width, height, bar, notes, run, gap)
                    || gray != raw && !proves(gray, width, height, bar, notes, run, gap)) continue;
            groups.add(admit(run.first(), origins, page));
            groups.add(admit(run.last(), origins, page));
            for (int i : run.noteIds.subList(0, 2)) {
                notes.set(i, notes.get(i).withBeamAndStem(1, 1));
                repaired.add(i);
            }
            if (run.tiedReply >= 0) {
                for (int i : run.replyColumn()) {
                    notes.set(i, notes.get(i).withBeamAndStem(2, 1));
                    repaired.add(i);
                }
            }
            int head = run.noteIds.get(5);
            var merged = notes.get(head);
            if (merged.tiedFromPrevious() || merged.articulations() != 0 || notes.size() >= ScoreBeamSource.MAX_NOTES)
                continue;
            float x = (bar.left() + merged.positionInMeasure() * (bar.right() - bar.left())) * width;
            if (!SharedDottedFlagInk.proves(gray, raw, width, height, x, merged.pageY() * height, gap)) continue;
            var anchor = freeFlagAnchor(protectedAnchors, page, notes.size());
            if (anchor == null) continue;
            notes.set(head, merged.withBeamDotsAndStem(2, 0, 1));
            notes.add(merged.withBeamDotsAndStem(1, 1, -1));
            owners.add(-1);
            origins.add(Optional.of(anchor));
            detached.add(new ScoreBeamSource.Column(List.of(anchor)));
            repaired.add(head);
        }
        if (repaired.isEmpty()) return score;
        var edited = score.withNotes(notes, owners);
        return edited.withBeamSource(new ScoreBeamSource(groups, detached, origins))
                .withClockContextSource(edited.clockContextSource().withoutNoteObservations(repaired));
    }

    private static ScoreBeamSource.Anchor freeFlagAnchor(HashSet<ScoreBeamSource.Anchor> occupied,
            int page, int preferred) {
        // A rebased beam can retain an anchor equal to the next note's array index.
        for (int index = preferred; index < ScoreBeamSource.MAX_NOTES; index++) {
            var anchor = new ScoreBeamSource.Anchor(page, index);
            if (occupied.add(anchor)) return anchor;
        }
        return null;
    }

    private static String id(Beam beam, int page) {
        return "printed-beam:" + page + ":" + beam.columns.get(0).get(0);
    }

    private static ScoreBeamSource.Group admit(Beam beam, List<Optional<ScoreBeamSource.Anchor>> origins, int page) {
        var columns = new ArrayList<ScoreBeamSource.Column>();
        for (var indices : beam.columns) {
            var members = indices.stream().map(i -> new ScoreBeamSource.Anchor(page, i)).toList();
            members.forEach(a -> origins.set(a.noteIndex(), Optional.of(a)));
            columns.add(new ScoreBeamSource.Column(members));
        }
        return new ScoreBeamSource.Group(id(beam, page), columns, beam.rails, List.of());
    }

    record Clock(Map<ScoreNoteEvent, Double> onsets, Map<ScoreNoteEvent, Double> sharedDurations) {
        static Clock empty() { return new Clock(Map.of(), Map.of()); }
    }

    static Map<ScoreNoteEvent, Double> onsets(ScorePageInterpretation score, Map<ScoreNoteEvent, Double> bass) {
        return clock(score, bass).onsets();
    }

    static Clock clock(ScorePageInterpretation score, Map<ScoreNoteEvent, Double> bass) {
        var candidates = runs(score, bass, 1);
        var result = new IdentityHashMap<ScoreNoteEvent, Double>();
        var durations = new IdentityHashMap<ScoreNoteEvent, Double>();
        BeamedDottedLedgerVoices.retainClock(score, result, durations);
        if (candidates.isEmpty()) return new Clock(result, durations);
        var beams = new HashSet<Beam>();
        var source = score.beamSource().resolve();
        var flags = new HashSet<Integer>();
        for (var column : source.detachedColumns())
            if (column.usable() && column.owners().size() == 1) flags.add(column.owners().get(0));
        for (var group : source.groups()) {
            var rails = group.source().bridges();
            if (!rails.equals(FIRST_RAILS) && !rails.equals(LAST_RAILS)
                    || !group.source().hooks().isEmpty() || group.source().tupletMark() != null
                    || group.columns().stream().anyMatch(c -> !c.usable())) continue;
            beams.add(new Beam(group.columns().stream()
                    .map(c -> c.owners().stream().sorted().toList()).toList(), rails));
        }
        for (var run : candidates.values()) {
            if (!beams.contains(run.first()) || !beams.contains(run.last())
                    || run.detachedFlag >= 0 && !flags.contains(run.detachedFlag)) continue;
            for (int i = 0; i < run.noteIds.size(); i++)
                result.put(score.notes().get(run.noteIds.get(i)), i < 2 ? 0 : .75 + (i - 2) * .25);
            if (run.tiedReply >= 0) result.put(score.notes().get(run.tiedReply), .75);
            if (run.detachedFlag >= 0) {
                var beamed = score.notes().get(run.noteIds.get(5));
                var flagged = score.notes().get(run.detachedFlag);
                result.put(flagged, 1.5);
                durations.put(beamed, ScoreNoteTiming.writtenDurationBeats(beamed));
                durations.put(flagged, ScoreNoteTiming.writtenDurationBeats(flagged));
            }
        }
        return new Clock(result, durations);
    }

    private static Map<Integer, Run> runs(ScorePageInterpretation score, Map<ScoreNoteEvent, Double> bass,
            int openingBeams) {
        if (bass.isEmpty()) return Map.of();
        var bassNotes = new HashMap<Integer, Integer>();
        for (var n : bass.keySet()) if (n.staffIndex() == 1) bassNotes.merge(n.measureIndex(), 1, Integer::sum);
        var blocked = new HashSet<Integer>();
        for (var rest : score.rests()) if (rest.staffIndex() == 0) blocked.add(rest.measureIndex());
        var upper = new HashMap<Integer, List<Integer>>();
        var notes = score.notes();
        for (int i = 0; i < notes.size(); i++) {
            var n = notes.get(i);
            if (n.staffCount() == 2 && n.staffIndex() == 0 && !blocked.contains(n.measureIndex())
                    && bassNotes.getOrDefault(n.measureIndex(), 0) == 18)
                upper.computeIfAbsent(n.measureIndex(), m -> new ArrayList<>(8)).add(i);
        }
        var result = new HashMap<Integer, Run>();
        for (var entry : upper.entrySet()) {
            var indices = entry.getValue();
            int measure = entry.getKey();
            if (indices.size() < 8 || indices.size() > (openingBeams == 0 ? 9 : 10)
                    || measure < 0 || measure >= score.measures().size()
                    || measure == 0 && score.openingPickup()) continue;
            indices.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
            int flag = openingBeams == 1 ? retainedFlag(notes, indices) : -1;
            if (flag >= 0) indices.remove(Integer.valueOf(flag));
            if (indices.size() < 8 || indices.size() > 9) continue;
            int tiedReply = -1;
            if (indices.size() == 9) {
                tiedReply = tiedLowerOwner(notes, indices, openingBeams);
                if (tiedReply < 0) continue;
                indices.remove(Integer.valueOf(tiedReply));
            }
            if (!matches(notes, indices, openingBeams, tiedReply >= 0, flag >= 0)) continue;
            if (flag >= 0 && !samePrintedHead(notes.get(indices.get(5)), notes.get(flag))) continue;
            if (indices.get(0) > indices.get(1)) {
                int a = indices.get(0);
                indices.set(0, indices.get(1));
                indices.set(1, a);
            }
            result.put(measure, new Run(indices, tiedReply, flag));
        }
        return result;
    }

    private static int tiedLowerOwner(List<ScoreNoteEvent> notes, List<Integer> indices, int openingBeams) {
        int first = indices.get(2), second = indices.get(3);
        int lower = notes.get(first).pageY() > notes.get(second).pageY() ? first : second;
        var n = notes.get(lower);
        var upper = notes.get(lower == first ? second : first);
        var openingA = notes.get(indices.get(0));
        var openingB = notes.get(indices.get(1));
        var from = openingA.pageY() > openingB.pageY() ? openingA : openingB;
        if (!n.tiedFromPrevious() || n.staffStep() != from.staffStep()
                || Math.abs(n.positionInMeasure() - upper.positionInMeasure()) > .018f
                || n.kind() != ScoreNoteEvent.Kind.PITCHED || n.visualSize() != ScoreNoteEvent.VisualSize.FULL
                || n.augmentationDots() != 0 || n.boundaryTies() != 0 || n.crossStaffBeam()
                || n.leadingRestBeats() != 0 || n.followingRestBeats() != 0 || n.tupletDivisor() != 1
                || n.tupletNormalNotes() != 1 || n.clefBottomDiatonic() != from.clefBottomDiatonic()
                || n.beamCount() != 2 && (openingBeams != 0 || n.beamCount() != 0)
                || (n.articulations() & NoteOrnament.GRACE) != 0) return -1;
        return lower;
    }

    private static int retainedFlag(List<ScoreNoteEvent> notes, List<Integer> indices) {
        int found = -1;
        for (int i : indices) {
            var n = notes.get(i);
            if (n.beamCount() != 1 || n.augmentationDots() != 1 || n.stemDirection() != -1) continue;
            if (found >= 0) return -1;
            found = i;
        }
        return found;
    }

    private static boolean samePrintedHead(ScoreNoteEvent main, ScoreNoteEvent flag) {
        return main.kind() == flag.kind() && main.visualSize() == flag.visualSize()
                && main.staffStep() == flag.staffStep() && main.pageY() == flag.pageY()
                && main.positionInMeasure() == flag.positionInMeasure()
                && main.clefBottomDiatonic() == flag.clefBottomDiatonic()
                && main.writtenAccidental() == flag.writtenAccidental()
                && main.octaveShift() == flag.octaveShift() && main.tupletDivisor() == flag.tupletDivisor()
                && main.tupletNormalNotes() == flag.tupletNormalNotes() && !flag.tiedFromPrevious()
                && flag.boundaryTies() == 0 && flag.leadingRestBeats() == 0 && flag.followingRestBeats() == 0
                && !flag.crossStaffBeam() && flag.articulations() == 0;
    }

    private static boolean matches(List<ScoreNoteEvent> notes, List<Integer> indices, int beams,
            boolean tiedReply, boolean separateFlag) {
        var a = notes.get(indices.get(0));
        var b = notes.get(indices.get(1));
        float x = (a.positionInMeasure() + b.positionInMeasure()) * .5f;
        if (x > .11f || Math.abs(a.positionInMeasure() - b.positionInMeasure()) > .018f
                || Math.abs(a.staffStep() - b.staffStep()) < 5 || Math.abs(a.staffStep() - b.staffStep()) > 8)
            return false;
        boolean readOpeningBeam = beams == 0 && a.beamCount() == 1 && b.beamCount() == 1;
        int openingBeams = readOpeningBeam ? 1 : beams;
        for (int i = 0; i < indices.size(); i++) {
            var n = notes.get(indices.get(i));
            if (n.kind() != ScoreNoteEvent.Kind.PITCHED || n.visualSize() != ScoreNoteEvent.VisualSize.FULL
                    || n.clefBottomDiatonic() != a.clefBottomDiatonic() || n.boundaryTies() != 0
                    || n.leadingRestBeats() != 0 || n.followingRestBeats() != 0 || n.crossStaffBeam()
                    || n.tupletDivisor() != 1 || n.tupletNormalNotes() != 1
                    || (n.articulations() & NoteOrnament.GRACE) != 0
                    || n.beamCount() != (i < 2 ? openingBeams : 2)
                        && !(i == 2 && tiedReply && beams == 0 && n.beamCount() == 0)
                    || n.augmentationDots() != (i < 2 || i == 5 && !separateFlag ? 1 : 0)
                    || i < 2 && (n.stemDirection() != 1 || n.tiedFromPrevious()
                            || n.beamCount() == 0 && n.unbeamedDurationBeats() != 1)
                    || i == 5 && n.stemDirection() != (separateFlag ? 1 : 0)) return false;
            if (i < 2) continue;
            float advance = n.positionInMeasure() - x;
            if (i == 2 && (advance < .22f || advance > .38f)
                    || i > 2 && (advance < .065f || advance > .16f)) return false;
            x = n.positionInMeasure();
        }
        return x >= .84f;
    }

    private static float gap(List<ScoreNoteEvent> notes, Run run, int height) {
        var estimates = new ArrayList<Float>();
        for (int i : run.noteIds) for (int j : run.noteIds) {
            var high = notes.get(i);
            var low = notes.get(j);
            int steps = high.staffStep() - low.staffStep();
            if (steps < 3) continue;
            float estimate = (low.pageY() - high.pageY()) * height * 2 / steps;
            if (estimate >= 12 && estimate <= 24) estimates.add(estimate);
        }
        estimates.sort(Float::compare);
        return estimates.size() < 4 ? Float.NaN : estimates.get(estimates.size() / 2);
    }

    private static boolean proves(byte[] ink, int width, int height, MeasureRegion bar,
            List<ScoreNoteEvent> notes, Run run, float gap) {
        var low = notes.get(run.noteIds.get(0));
        var high = notes.get(run.noteIds.get(1));
        if (high.pageY() > low.pageY()) {
            var exchange = high;
            high = low;
            low = exchange;
        }
        var first = shaft(ink, width, height, bar, high, gap);
        var lower = shaft(ink, width, height, bar, low, gap);
        if (first == null || lower == null || Math.abs(first.x() - lower.x()) > .25f * gap
                || lower.endY() > first.headY() - .60f * gap) return false;
        var previous = first;
        for (int i = 2; i < run.noteIds.size(); i++) {
            var stem = shaft(ink, width, height, bar, notes.get(run.noteIds.get(i)), gap);
            if (stem == null) return false;
            if (i == 2 && run.tiedReply >= 0) {
                var mate = shaft(ink, width, height, bar, notes.get(run.tiedReply), gap);
                if (mate == null || Math.abs(stem.x() - mate.x()) > .25f * gap
                        || mate.endY() > stem.headY() - .65f * gap) return false;
            }
            int rails = RAIL_DEPTH[i - 2];
            if (rails > 0 && !OpposedOpeningChordVoices.rail(ink, width, height, previous, stem, gap, 1, rails)
                    || rails == 0 && (BeamInkConnectivity.connected(ink, width, height, previous.x(),
                            previous.endY(), stem.x(), stem.endY(), gap)
                            || Math.abs(previous.endY() - stem.endY()) < 1.7f * gap)) return false;
            previous = stem;
        }
        return true;
    }

    private static PairedTremoloInk.Stem shaft(byte[] ink, int width, int height, MeasureRegion bar,
            ScoreNoteEvent note, float gap) {
        float x = (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * width;
        return RepeatedTripleRailBass.traceInterruptedShaft(ink, width, height, x, note.pageY() * height,
                gap, 1, 2.1f, 13f);
    }
}
