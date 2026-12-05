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

/** Keeps a dotted-eighth chord and its reply on a separate clock from the three opposed sixteenths. */
final class OpposedOpeningChordVoices {
    private static final List<Integer> DOTTED_CHORD_RAIL = List.of(1);
    private static final List<Integer> SIXTEENTH_RAILS = List.of(3, 3);
    private static final String CLOSED_CHORD_BEAM = "opposed-closed-chord:";

    private record Figure(List<Integer> opening, List<Integer> reply, List<Integer> moving) {
        List<List<Integer>> chordColumns() { return List.of(opening, reply); }
        List<List<Integer>> movingColumns() { return moving.stream().map(List::of).toList(); }
    }

    private record PrintedGroup(List<List<Integer>> columns, List<Integer> rails) {}

    private record ClosingFigure(
            Figure figure, List<Integer> tail, ScoreRestEvent openingAlias, ScoreRestEvent closingAlias) {}

    private OpposedOpeningChordVoices() {}

    static ScorePageInterpretation capture(ScorePageInterpretation score, byte[] prepared, byte[] original,
            int width, int height, int page) {
        if (page < 0 || width < 1 || height < 1 || prepared == null || original == null
                || prepared.length != (long) width * height || original.length != prepared.length) return score;
        score = captureClosingFigures(score, prepared, original, width, height, page);
        var figures = figures(score);
        if (figures.isEmpty()) return score;
        var source = score.beamSource();
        var groups = new ArrayList<>(source.groups());
        var origins = new ArrayList<>(source.noteOrigins());
        var used = new HashSet<ScoreBeamSource.Anchor>();
        var ids = new HashSet<String>();
        for (var group : groups) {
            ids.add(group.id());
            for (var column : group.columns()) used.addAll(column.members());
        }
        for (var column : source.detachedColumns()) used.addAll(column.members());
        origins.forEach(a -> a.ifPresent(used::add));
        for (var e : figures.entrySet()) {
            var figure = e.getValue();
            var row = score.measures().get(e.getKey());
            var chord = new PrintedGroup(figure.chordColumns(), DOTTED_CHORD_RAIL);
            var run = new PrintedGroup(figure.movingColumns(), SIXTEENTH_RAILS);
            if (!free(chord, origins, used, ids, page) || !free(run, origins, used, ids, page)
                    || !proves(figure, score.notes(), row, prepared, width, height)
                    || !proves(figure, score.notes(), row, original, width, height)) continue;
            groups.add(admit(chord, origins, page));
            groups.add(admit(run, origins, page));
        }
        return groups.size() == source.groups().size() ? score
                : score.withBeamSource(new ScoreBeamSource(groups, source.detachedColumns(), origins));
    }

    private static boolean free(PrintedGroup group, List<Optional<ScoreBeamSource.Anchor>> origins,
            HashSet<ScoreBeamSource.Anchor> used, HashSet<String> ids, int page) {
        return !ids.contains(groupId(group, page)) && group.columns().stream().flatMap(List::stream)
                .allMatch(i -> origins.get(i).isEmpty() && !used.contains(new ScoreBeamSource.Anchor(page, i)));
    }

    private static String groupId(PrintedGroup group, int page) {
        return "printed-beam:" + page + ":" + group.columns().get(0).get(0);
    }

    private static ScoreBeamSource.Group admit(PrintedGroup group,
            List<Optional<ScoreBeamSource.Anchor>> origins, int page) {
        var columns = new ArrayList<ScoreBeamSource.Column>();
        for (var column : group.columns()) {
            var members = column.stream().map(i -> new ScoreBeamSource.Anchor(page, i)).toList();
            for (var anchor : members) origins.set(anchor.noteIndex(), Optional.of(anchor));
            columns.add(new ScoreBeamSource.Column(members));
        }
        return new ScoreBeamSource.Group(groupId(group, page), columns, group.rails(), List.of());
    }

    static Map<ScoreNoteEvent, Double> onsets(ScorePageInterpretation score) {
        if (score.beamSource().groups().isEmpty()) return Map.of();
        var figures = figures(score);
        var closed = closedBeamMeasures(score);
        var closing = closed.isEmpty() ? Map.<Integer, ClosingFigure>of() : closingFigures(score, false);
        if (figures.isEmpty() && closing.isEmpty()) return Map.of();
        var groups = new HashSet<PrintedGroup>();
        for (var group : score.beamSource().resolve().groups()) {
            if (!group.source().hooks().isEmpty()) continue;
            if (group.columns().stream().anyMatch(c -> !c.usable())) continue;
            groups.add(new PrintedGroup(group.columns().stream()
                    .map(c -> c.owners().stream().sorted().toList()).toList(), group.source().bridges()));
        }
        var result = new IdentityHashMap<ScoreNoteEvent, Double>();
        var notes = score.notes();
        for (var e : closing.entrySet()) {
            var f = e.getValue();
            if (!closed.contains(e.getKey()) || !containsBoth(groups, f.figure())) continue;
            assignOpening(result, notes, f.figure());
            f.tail().forEach(i -> result.put(notes.get(i), 1.5d));
        }
        for (var f : figures.values()) {
            if (containsBoth(groups, f)) assignOpening(result, notes, f);
        }
        return result;
    }


    private static boolean containsBoth(HashSet<PrintedGroup> groups, Figure f) {
        return groups.contains(new PrintedGroup(f.chordColumns(), DOTTED_CHORD_RAIL))
                && groups.contains(new PrintedGroup(f.movingColumns(), SIXTEENTH_RAILS));
    }

    private static void assignOpening(Map<ScoreNoteEvent, Double> result,
            List<ScoreNoteEvent> notes, Figure f) {
        f.opening().forEach(i -> result.put(notes.get(i), 0d));
        f.reply().forEach(i -> result.put(notes.get(i), .75d));
        for (int i = 0; i < 3; i++) result.put(notes.get(f.moving().get(i)), .25 * i);
    }

    private static HashSet<Integer> closedBeamMeasures(ScorePageInterpretation score) {
        var result = new HashSet<Integer>();
        for (var group : score.beamSource().resolve().groups()) {
            if (!group.source().id().startsWith(CLOSED_CHORD_BEAM)
                    || group.columns().size() != 2 || !group.columns().get(0).usable()) continue;
            var first = group.columns().get(0).owners().get(0);
            result.add(score.notes().get(first).measureIndex());
        }
        return result;
    }

    /** A separately closed bass and its neighboring compound bar corroborate the local extent. */
    static java.util.Set<Integer> closedMeasures(
            ScorePageInterpretation score, java.util.Set<Integer> neighboring) {
        var verified = closedBeamMeasures(score);
        if (verified.isEmpty()) return java.util.Set.of();
        verified.retainAll(closingFigures(score, false).keySet());
        verified.removeIf(m -> !neighboring.contains(m + 1) && !neighboring.contains(m - 1));
        return verified;
    }

    private static ScorePageInterpretation captureClosingFigures(ScorePageInterpretation score,
            byte[] prepared, byte[] raw, int width, int height, int page) {
        var candidates = closingFigures(score, true);
        if (candidates.isEmpty()) return score;
        var neighbors = OpposedDottedEighthVoices.closedCompoundMeasures(score);
        for (var entry : candidates.entrySet()) {
            int measure = entry.getKey();
            if (!neighbors.contains(measure - 1) && !neighbors.contains(measure + 1)) continue;
            var f = entry.getValue();
            var bar = score.measures().get(measure);
            if (!provesClosingFigure(f, score.notes(), bar, prepared, raw, width, height)) continue;
            var beam = score.beamSource();
            var columns = new ArrayList<ScoreBeamSource.Group>();
            var temporaryOrigins = new ArrayList<>(beam.noteOrigins());
            if (f.figure().chordColumns().stream().flatMap(List::stream)
                            .anyMatch(i -> temporaryOrigins.get(i).isPresent())
                    || f.figure().moving().stream().anyMatch(i -> temporaryOrigins.get(i).isPresent()))
                continue;
            var upper = admit(new PrintedGroup(f.figure().chordColumns(), DOTTED_CHORD_RAIL),
                    temporaryOrigins, page);
            var run = admit(new PrintedGroup(f.figure().movingColumns(), SIXTEENTH_RAILS), temporaryOrigins, page);
            String name = CLOSED_CHORD_BEAM + page + ":" + f.figure().opening().get(0);
            columns.add(new ScoreBeamSource.Group(name, upper.columns(), DOTTED_CHORD_RAIL, List.of()));
            columns.add(run);
            var patch = ScoreBeamSource.capture(page, score.notes().size(), columns, List.of());
            var merged = PrintedBeamSource.supplement(beam, patch, page);
            if (merged.groups().stream().noneMatch(g -> g.id().equals(name))
                    || merged.groups().stream().noneMatch(g -> g.id().equals(run.id()))) continue;
            var notes = new ArrayList<>(score.notes());
            for (int i : f.tail()) {
                var n = notes.get(i);
                notes.set(i, n.withBeamDotsAndStem(1, 1, 1).withFollowingRest(0));
            }
            var updated = score.withBeamSource(merged)
                    .withRests(score.rests().stream().filter(r -> r != f.openingAlias()
                            && r != f.closingAlias()).toList())
                    .withNotes(notes, java.util.stream.IntStream.range(0, notes.size()).boxed().toList());
            score = updated.withClockContextSource(updated.clockContextSource()
                    .withoutNoteObservations(new HashSet<>(f.tail())));
        }
        return score;
    }

    private static Map<Integer, ClosingFigure> closingFigures(ScorePageInterpretation score, boolean unread) {
        var bass = RepeatedTripleRailBass.onsets(score);
        if (bass.isEmpty()) return Map.of();
        int firstMeter = score.meterChanges().stream().mapToInt(ScoreMeterChange::measureIndex)
                .min().orElse(score.measures().size());
        var notes = score.notes();
        var membersByMeasure = new HashMap<Integer, List<Integer>>();
        for (int i = 0; i < notes.size(); i++)
            membersByMeasure.computeIfAbsent(notes.get(i).measureIndex(), unused -> new ArrayList<>()).add(i);
        var restsByMeasure = new HashMap<Integer, List<ScoreRestEvent>>();
        for (var rest : score.rests())
            restsByMeasure.computeIfAbsent(rest.measureIndex(), unused -> new ArrayList<>()).add(rest);
        var figures = new HashMap<Integer, ClosingFigure>();
        for (var entry : membersByMeasure.entrySet()) {
            int m = entry.getKey();
            var members = entry.getValue();
            if (m <= 0 || m >= firstMeter || members.size() != 27
                    || members.stream().filter(i -> bass.containsKey(notes.get(i))).count() != 18) continue;
            var upper = members.stream().filter(i -> notes.get(i).staffIndex() == 0
                    && notes.get(i).staffCount() == 2).toList();
            if (upper.size() != 9) continue;
            var tail = upper.stream().filter(i -> notes.get(i).positionInMeasure() > .52f).toList();
            if (tail.size() != 2) continue;
            var a = notes.get(tail.get(0));
            var b = notes.get(tail.get(1));
            if (a.stemDirection() != 1 || b.stemDirection() != 1 || a.beamCount() != 1 || b.beamCount() != 1
                    || a.tupletDivisor() != 1 || b.tupletDivisor() != 1 || a.crossStaffBeam() || b.crossStaffBeam()
                    || a.kind() != ScoreNoteEvent.Kind.PITCHED || b.kind() != ScoreNoteEvent.Kind.PITCHED
                    || a.visualSize() != ScoreNoteEvent.VisualSize.FULL || b.visualSize() != ScoreNoteEvent.VisualSize.FULL
                    || a.clefBottomDiatonic() != b.clefBottomDiatonic()
                    || Math.abs(a.positionInMeasure() - b.positionInMeasure()) > .018f
                    || Math.abs(a.staffStep() - b.staffStep()) < 2
                    || a.augmentationDots() != (unread ? 0 : 1) || b.augmentationDots() != a.augmentationDots()) continue;
            var leading = upper.stream().filter(i -> !tail.contains(i)).toList();
            var opening = figure(notes, leading, .25);
            if (opening == null) continue;
            var rests = restsByMeasure.getOrDefault(m, List.of());
            if (rests.size() != (unread ? 3 : 1) || rests.stream().anyMatch(r -> r.staffIndex() != 0
                    || r.staffCount() != 2 || r.isFullMeasure())) continue;
            ScoreRestEvent literal = null, openingAlias = null, closingAlias = null;
            float left = notes.get(opening.opening().get(0)).positionInMeasure();
            float reply = notes.get(opening.reply().get(0)).positionInMeasure();
            for (var rest : rests) {
                float x = rest.positionInMeasure();
                if (rest.durationBeats() == .25 && x > reply + .07f && x < a.positionInMeasure() - .055f)
                    literal = rest;
                else if (unread && rest.durationBeats() == .5 && Math.abs(x - left) < .03f) openingAlias = rest;
                else if (unread && rest.durationBeats() == 1 && x > a.positionInMeasure()
                        && x - a.positionInMeasure() < .09f) closingAlias = rest;
            }
            if (literal != null && (!unread || openingAlias != null && closingAlias != null))
                figures.put(m, new ClosingFigure(opening, tail, openingAlias, closingAlias));
        }
        return figures;
    }

    private static boolean provesClosingFigure(ClosingFigure f, List<ScoreNoteEvent> notes,
            MeasureRegion bar, byte[] gray, byte[] raw, int width, int height) {
        var a = notes.get(f.tail().get(0));
        var b = notes.get(f.tail().get(1));
        float gap = 2 * height * Math.abs(a.pageY() - b.pageY()) / Math.abs(a.staffStep() - b.staffStep());
        if (!(gap >= 12 && gap <= 28)) return false;
        var high = a.pageY() < b.pageY() ? a : b;
        var low = high == a ? b : a;
        float x = (bar.left() + low.positionInMeasure() * (bar.right() - bar.left())) * width;
        float edge = bar.right() * width;
        var firstDot = WrappedTripletDotInk.singleAugmentationCore(gray, width, height, x, high.pageY() * height, edge, gap);
        var lastDot = WrappedTripletDotInk.singleAugmentationCore(raw, width, height, x, low.pageY() * height, edge, gap);
        if (firstDot == null || lastDot == null || Math.abs(firstDot.x() - lastDot.x()) > .18f * gap) return false;
        for (byte[] ink : List.of(gray, raw)) {
            var opening = sharedChordShaft(f.figure().opening(), notes, bar, ink, width, height, gap);
            var reply = sharedChordShaft(f.figure().reply(), notes, bar, ink, width, height, gap);
            var terminal = sharedChordShaft(f.tail(), notes, bar, ink, width, height, gap);
            if (opening == null || reply == null || terminal == null
                    || !rail(ink, width, height, opening, reply, gap, 1, 1)
                    || !OmrScoreInterpreter.printedUpFlag(ink, width, height, terminal, gap)
                    || !closingDotGap(ink, width, height, low, terminal, firstDot, lastDot, gap)
                    || !pairedDescenders(ink, width, height, bar, f.openingAlias(), gap)) return false;
            PairedTremoloInk.Stem previous = null;
            for (int i : f.figure().moving()) {
                var arm = shaft(notes.get(i), bar, ink, width, height, gap);
                if (arm == null || previous == null && (arm.x() <= opening.x() || arm.x() - opening.x() > gap * 1.05f)
                        || previous != null && !rail(ink, width, height, previous, arm, gap, -1, 2)
                                && !smudgedTwoRails(ink, width, height, previous, arm, gap)) return false;
                previous = arm;
            }
        }
        return true;
    }

    private static PairedTremoloInk.Stem sharedChordShaft(List<Integer> chord, List<ScoreNoteEvent> notes,
            MeasureRegion bar, byte[] ink, int width, int height, float gap) {
        var a = shaft(notes.get(chord.get(0)), bar, ink, width, height, gap);
        var b = shaft(notes.get(chord.get(1)), bar, ink, width, height, gap);
        if (a == null || b == null || Math.abs(a.x() - b.x()) > .18f * gap) return null;
        var upper = a.headY() < b.headY() ? a : b;
        var lower = upper == a ? b : a;
        return lower.endY() <= upper.headY() - .25f * gap ? upper : null;
    }

    private static boolean smudgedTwoRails(byte[] ink, int width, int height,
            PairedTremoloInk.Stem a, PairedTremoloInk.Stem b, float gap) {
        int dx = b.x() - a.x(), dy = b.endY() - a.endY();
        if (dx < 1.5f * gap || dx > 5 * gap || Math.abs(dy) > .25f * gap) return false;
        int visible = 0;
        for (int i = 1; i <= 9; i++) {
            int x = Math.round(a.x() + i * .1f * dx), y = Math.round(a.endY() + i * .1f * dy);
            if (!dark(ink, width, height, x, y - Math.round(.23f * gap))
                    || !dark(ink, width, height, x, y - Math.round(1.06f * gap))) return false;
            if (railColumn(ink, width, height, x, y, gap, -1, 2)) visible++;
        }
        return visible >= 3;
    }

    /** Only staff-rule ink may join the independent dots to the right of the flag. */
    private static boolean closingDotGap(byte[] ink, int width, int height, ScoreNoteEvent low,
            PairedTremoloInk.Stem shaft, WrappedTripletDotInk.Center upper,
            WrappedTripletDotInk.Center lower, float gap) {
        int around = Math.round(.46f * gap);
        int left = shaft.x() + Math.round(.52f * gap), right = lower.x() + around;
        int first = upper.y() + Math.round(.30f * gap), last = lower.y() - Math.round(.34f * gap);
        if (first >= last) return false;
        float bottom = height * low.pageY() + low.staffStep() * gap / 2;
        int emptyRows = 0;
        for (int y = first; y <= last; y++) {
            float fromRule = Math.abs((y - bottom) / gap - Math.round((y - bottom) / gap));
            if (fromRule <= .20f) continue;
            for (int x = left; x <= right; x++)
                if (dark(ink, width, height, x, y)) return false;
            emptyRows++;
        }
        return emptyRows >= 3;
    }

    /** The paired text glyphs have similar bowls and left descenders, outside the staff. */
    private static boolean pairedDescenders(byte[] ink, int width, int height,
            MeasureRegion bar, ScoreRestEvent rest, float gap) {
        int x0 = Math.round((bar.left() + rest.positionInMeasure() * (bar.right() - bar.left())) * width);
        int y0 = Math.round(rest.pageY() * height), radius = Math.round(.88f * gap);
        int left = x0 - Math.round(1.48f * gap), right = x0 + Math.round(2.28f * gap);
        var runs = new ArrayList<int[]>();
        int start = -1;
        for (int x = left; x <= right + 1; x++) {
            int hits = 0;
            if (x <= right)
                for (int y = y0 - radius; y <= y0 + radius; y++) if (dark(ink, width, height, x, y)) hits++;
            if (hits >= 3 && start < 0) start = x;
            if (hits < 3 && start >= 0) {
                if (x - start >= .85f * gap) runs.add(new int[] {start, x - 1});
                start = -1;
            }
        }
        if (runs.size() != 2 || x0 < runs.get(0)[0] || x0 > runs.get(0)[1]) return false;
        for (int[] run : runs) {
            int middle = (run[0] + run[1]) / 2;
            int lowerLeft = 0, lowerRight = 0;
            for (int x = run[0]; x <= run[1]; x++)
                for (int y = y0 + Math.round(.36f * gap); y <= y0 + radius; y++)
                    if (dark(ink, width, height, x, y)) {
                        if (x <= middle) lowerLeft++;
                        else lowerRight++;
                    }
            if (lowerLeft < gap * .7f || lowerRight > gap * .25f) return false;
        }
        return true;
    }

    private static boolean dark(byte[] ink, int width, int height, int x, int y) {
        return x >= 0 && x < width && y >= 0 && y < height && (ink[y * width + x] & 255) < 167;
    }

    private static Map<Integer, Figure> figures(ScorePageInterpretation score) {
        var upper = new HashMap<Integer, List<Integer>>();
        var trailing = new HashMap<Integer, Double>();
        var early = new HashSet<Integer>();
        for (var rest : score.rests()) {
            if (rest.staffCount() != 2 || rest.staffIndex() != 0) continue;
            if (rest.isFullMeasure() || rest.positionInMeasure() < .44f) early.add(rest.measureIndex());
            else trailing.merge(rest.measureIndex(), rest.durationBeats(), Double::sum);
        }
        for (int i = 0; i < score.notes().size(); i++) {
            var n = score.notes().get(i);
            if (n.staffCount() == 2 && n.staffIndex() == 0 && trailing.containsKey(n.measureIndex())
                    && !early.contains(n.measureIndex()))
                upper.computeIfAbsent(n.measureIndex(), k -> new ArrayList<>()).add(i);
        }
        var result = new HashMap<Integer, Figure>();
        for (var e : upper.entrySet()) {
            if (e.getValue().size() != 7 || e.getKey() < 0 || e.getKey() >= score.measures().size()
                    || e.getKey() == 0 && score.openingPickup()) continue;
            var figure = figure(score.notes(), e.getValue(), trailing.get(e.getKey()));
            if (figure != null) result.put(e.getKey(), figure);
        }
        return result;
    }

    private static Figure figure(List<ScoreNoteEvent> notes, List<Integer> members, double trailingRest) {
        var up = new ArrayList<Integer>();
        var down = new ArrayList<Integer>();
        int clef = notes.get(members.get(0)).clefBottomDiatonic();
        for (int i : members) {
            var n = notes.get(i);
            if (n.kind() != ScoreNoteEvent.Kind.PITCHED || n.visualSize() != ScoreNoteEvent.VisualSize.FULL
                    || n.tiedFromPrevious() || n.boundaryTies() != 0 || n.crossStaffBeam()
                    || n.tupletDivisor() != 1 || n.tupletNormalNotes() != 1 || n.clefBottomDiatonic() != clef
                    || n.leadingRestBeats() != 0
                    || (n.articulations() & NoteOrnament.GRACE) != 0
                    || NoteOrnament.tremoloBeams(n.articulations()) != 0) return null;
            if (n.stemDirection() == 1 && n.beamCount() == 1) up.add(i);
            else if (n.stemDirection() == -1 && n.beamCount() == 2 && n.augmentationDots() == 0) down.add(i);
            else return null;
        }
        if (up.size() != 4 || down.size() != 3) return null;
        var byX = Comparator.comparingDouble((Integer i) -> notes.get(i).positionInMeasure());
        up.sort(byX);
        down.sort(byX);
        var first = notes.get(up.get(0));
        var last = notes.get(up.get(2));
        float start = first.positionInMeasure(), end = last.positionInMeasure();
        if (start > .11f || end - start < .21f || end > .43f
                || !chord(first, notes.get(up.get(1)), 1) || !chord(last, notes.get(up.get(3)), 0)) return null;
        float m0 = notes.get(down.get(0)).positionInMeasure(), m1 = notes.get(down.get(1)).positionInMeasure();
        float m2 = notes.get(down.get(2)).positionInMeasure();
        if (down.stream().anyMatch(i -> notes.get(i).followingRestBeats() != 0)
                || up.subList(0, 2).stream().anyMatch(i -> notes.get(i).followingRestBeats() != 0)
                || up.subList(2, 4).stream().anyMatch(i -> notes.get(i).followingRestBeats() != 0
                    && notes.get(i).followingRestBeats() != trailingRest)) return null;
        if (m0 - start < .018f || m0 - start > .075f || m1 - m0 < .052f || m1 - m0 > .14f
                || m2 - m1 < .052f || m2 - m1 > .14f || end - m2 < .06f || end - m2 > .16f) return null;
        return new Figure(up.subList(0, 2).stream().sorted().toList(),
                up.subList(2, 4).stream().sorted().toList(), down);
    }

    private static boolean chord(ScoreNoteEvent a, ScoreNoteEvent b, int dots) {
        return a.augmentationDots() == dots && b.augmentationDots() == dots
                && Math.abs(a.positionInMeasure() - b.positionInMeasure()) <= .018f
                && Math.abs(a.staffStep() - b.staffStep()) >= 4;
    }

    private static boolean proves(Figure f, List<ScoreNoteEvent> notes, MeasureRegion row,
            byte[] gray, int width, int height) {
        var a = notes.get(f.opening().get(0));
        var b = notes.get(f.opening().get(1));
        var c = notes.get(f.reply().get(0));
        var d = notes.get(f.reply().get(1));
        float gap = height * (Math.abs(a.pageY() - b.pageY()) / Math.abs(a.staffStep() - b.staffStep())
                + Math.abs(c.pageY() - d.pageY()) / Math.abs(c.staffStep() - d.staffStep()));
        if (!(gap >= 10 && gap <= 30)) return false;
        var first = commonShaft(f.opening(), notes, row, gray, width, height, gap);
        var last = commonShaft(f.reply(), notes, row, gray, width, height, gap);
        if (first == null || last == null || !rail(gray, width, height, first, last, gap, 1, 1)) return false;
        PairedTremoloInk.Stem previous = null;
        for (int i : f.moving()) {
            var arm = shaft(notes.get(i), row, gray, width, height, gap);
            if (arm == null || previous == null && (arm.x() - first.x() < .16f * gap
                    || arm.x() - first.x() > 1.05f * gap)
                    || previous != null && !rail(gray, width, height, previous, arm, gap, -1, 2)) return false;
            previous = arm;
        }
        return true;
    }

    private static PairedTremoloInk.Stem commonShaft(List<Integer> chord, List<ScoreNoteEvent> notes,
            MeasureRegion row, byte[] gray, int width, int height, float gap) {
        var a = shaft(notes.get(chord.get(0)), row, gray, width, height, gap);
        var b = shaft(notes.get(chord.get(1)), row, gray, width, height, gap);
        return a != null && b != null && Math.abs(a.x() - b.x()) <= .18f * gap
                && Math.abs(a.endY() - b.endY()) <= .20f * gap ? a : null;
    }

    private static PairedTremoloInk.Stem shaft(ScoreNoteEvent n, MeasureRegion row, byte[] gray,
            int width, int height, float gap) {
        return PairedTremoloInk.stem(gray, width, height,
                (row.left() + (row.right() - row.left()) * n.positionInMeasure()) * width,
                n.pageY() * height, gap, n.stemDirection(), 165);
    }

    static boolean rail(byte[] gray, int width, int height, PairedTremoloInk.Stem a,
            PairedTremoloInk.Stem b, float gap, int direction, int count) {
        int dx = b.x() - a.x(), dy = b.endY() - a.endY();
        if (dx < 1.5f * gap || dx > 13 * gap || Math.abs(dy) > .23f * dx) return false;
        int hits = 0;
        for (int i = 0; i < 5; i++) {
            float fraction = .18f + .16f * i;
            int x = Math.round(a.x() + fraction * dx), y = Math.round(a.endY() + fraction * dy);
            if (railColumn(gray, width, height, x, y, gap, direction, count)) hits++;
        }
        return hits >= 4;
    }

    private static boolean railColumn(byte[] ink, int width, int height, int x, int y,
            float gap, int direction, int expected) {
        int reach = Math.round(2.0f * gap), upper = -Math.round(.55f * gap), found = 0, last = 0;
        if (y - reach < 0 || y + reach >= height || x < 0 || x >= width) return false;
        for (int d = upper; d < reach;) {
            if ((ink[(y + d * direction) * width + x] & 255) >= 145) {
                d++;
                continue;
            }
            int from = d++;
            while (d < reach && (ink[(y + d * direction) * width + x] & 255) < 145) d++;
            int thickness = d - from;
            if (thickness < .31f * gap) continue;
            if (found == 0 && Math.abs(from) > .47f * gap) continue;
            if (found > 0 && from - last > .43f * gap) break;
            if (found == expected || d == reach || thickness > .82f * gap) return false;
            last = d;
            found++;
        }
        return found == expected;
    }
}
