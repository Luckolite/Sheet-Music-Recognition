// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Owns the written advance of a complete two-quartet sixteenth-note lane. */
final class ShortSixteenthMeasure {
    private record Lane(int measure, int staff) {}
    private static final List<Integer> DOUBLE_RAILS = List.of(3, 3, 3);

    private ShortSixteenthMeasure() {}

    static ScorePageInterpretation restoreBeamGroups(
            ScorePageInterpretation score, byte[] ink, int width, int height) {
        if (ink == null || ink.length != (long) width * height || width <= 0 || height <= 0) return score;
        score = restoreCrossedQuartets(score, ink, width, height);
        score = restoreSteepBassQuartets(score, ink, width, height);
        ScoreBeamSource source = score.beamSource();
        var lanes = lanes(score);
        if (lanes.isEmpty()) return score;
        var groups = groupsByAnchor(source);
        for (var entry : lanes.entrySet()) {
            List<Integer> owners = entry.getValue();
            if (completeGroups(source, groups, owners) || hasConflictingGroups(source, groups, owners)) continue;
            var region = score.measures().get(entry.getKey().measure());
            var heads = new ArrayList<ClosedSixteenthDyads.Head>(8);
            for (int owner : owners) {
                var n = score.notes().get(owner);
                float x = (region.left() + (region.right() - region.left()) * n.positionInMeasure()) * width;
                heads.add(new ClosedSixteenthDyads.Head(owner, n, x, n.pageY() * height));
            }
            if (provesBothQuartets(ink, width, height, heads)
                    || restsAcrossLane(score, entry.getKey())
                            && provesLowDoubleRails(ink, width, height, heads)) {
                var page = source.noteOrigins().get(owners.get(0)).orElseThrow().pageIndex();
                source = ClosedSixteenthDyads.replaceMonophonicDoubleRails(source, page, heads);
            }
        }
        return source == score.beamSource() ? score : score.withBeamSource(source);
    }

    /** Two owned upper quartets can disprove a third beam borrowed from adjacent staff ink. */
    static List<ScoreNoteEvent> trimOvercountedUpperQuartets(
            List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests, List<MeasureRegion> bars,
            byte[] prepared, byte[] original, int width, int height) {
        if (original == null || prepared == null || prepared.length != (long) width * height
                || original.length != prepared.length) return notes;
        var candidates = new java.util.LinkedHashMap<Integer, List<Integer>>();
        for (var n : notes) {
            if (n.staffCount() == 2 && n.staffIndex() == 0 && n.beamCount() == 3 && n.stemDirection() > 0
                    && n.measureIndex() > 0 && n.measureIndex() < bars.size()
                    && bars.get(n.measureIndex()).cadenceQuarterBeats() == 0)
                candidates.computeIfAbsent(n.measureIndex(), unused -> new ArrayList<>());
        }
        if (candidates.isEmpty()) return notes;
        for (var r : rests)
            if (r.staffCount() == 2 && r.staffIndex() == 0) candidates.remove(r.measureIndex());
        for (int i = 0; i < notes.size(); i++) {
            var n = notes.get(i);
            var owners = candidates.get(n.measureIndex());
            if (owners != null && n.staffIndex() == 0) owners.add(i);
        }
        List<ScoreNoteEvent> edited = null;
        for (var entry : candidates.entrySet()) {
            var owners = entry.getValue();
            if (owners.size() != 8) continue;
            owners.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
            if (!regularSixteenths(notes, null, owners, false, false, true)) continue;
            var lane = owners.stream().map(notes::get).toList();
            if (lane.stream().anyMatch(n -> n.stemDirection() < 0 || n.tupletNormalNotes() != 1
                    || n.unbeamedDurationBeats() != 0 || NoteOrnament.tremoloBeams(n.articulations()) != 0))
                continue;
            int measure = entry.getKey();
            var bar = bars.get(measure);
            var leftBar = bars.get(measure - 1);
            if (!WrittenThreeBeatSpans.sameRow(leftBar, bar)) continue;
            float left = (leftBar.right() + bar.left()) * .5f;
            float right = measure + 1 < bars.size() && WrittenThreeBeatSpans.sameRow(bar, bars.get(measure + 1))
                    ? (bar.right() + bars.get(measure + 1).left()) * .5f : bar.right();
            if (!WrittenThreeBeatSpans.separator(bar, left, prepared, original, width, height)
                    || !WrittenThreeBeatSpans.separator(bar, right, prepared, original, width, height))
                continue;
            float gap = sourceQuartets(lane, bar, original, width, height, QuartetShafts.UP, .57f, true);
            if (gap == 0 || !WrittenTwoBeatSpans.contrastedDivider(bar, left, original, width, height, gap)
                    || !WrittenTwoBeatSpans.contrastedDivider(bar, right, original, width, height, gap)
                    || sourceQuartets(lane, bar, prepared, width, height, QuartetShafts.UP, .57f, true) == 0)
                continue;
            if (edited == null) edited = new ArrayList<>(notes);
            for (int owner : owners) {
                var n = notes.get(owner);
                if (n.beamCount() == 3) edited.set(owner, n.withBeamAndStem(2, n.stemDirection()));
            }
        }
        return edited == null ? notes : List.copyOf(edited);
    }

    /** Repeated lower-staff quartets can retain a faint secondary rail missed by segmentation. */
    private static ScorePageInterpretation restoreSteepBassQuartets(
            ScorePageInterpretation score, byte[] source, int width, int height) {
        var notes = score.notes();
        var regions = score.measures();
        var beams = score.beamSource();
        var groups = groupsByAnchor(beams);
        var lower = new HashMap<Integer, List<Integer>>();
        for (int i = 0; i < notes.size(); i++) {
            var n = notes.get(i);
            if (n.staffCount() == 2 && n.staffIndex() == 1 && n.measureIndex() > 0
                    && n.measureIndex() < regions.size())
                lower.computeIfAbsent(n.measureIndex(), ignored -> new ArrayList<>()).add(i);
        }
        for (var rest : score.rests()) if (rest.staffIndex() == 1) lower.remove(rest.measureIndex());
        var proved = new HashMap<Integer, List<Integer>>();
        for (var entry : lower.entrySet()) {
            int m = entry.getKey();
            var owners = entry.getValue();
            var bar = regions.get(m);
            if (owners.size() != 8 || bar.cadenceQuarterBeats() != 0 || contradictedByMeter(score, m)
                    || owners.stream().noneMatch(i -> notes.get(i).beamCount() == 1)) continue;
            owners.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
            if (!regularSixteenths(notes, beams, owners, false, true)
                    || hasConflictingGroups(beams, groups, owners)) continue;
            var lane = owners.stream().map(notes::get).toList();
            float gap = sourceDownwardQuartets(lane, bar, source, width, height);
            if (gap == 0) continue;
            float left = WrittenThreeBeatSpans.sameRow(regions.get(m - 1), bar)
                    ? (regions.get(m - 1).right() + bar.left()) * .5f : bar.left();
            float right = m + 1 < regions.size() && WrittenThreeBeatSpans.sameRow(bar, regions.get(m + 1))
                    ? (bar.right() + regions.get(m + 1).left()) * .5f : bar.right();
            if (WrittenTwoBeatSpans.contrastedDivider(bar, left, source, width, height, gap)
                    && WrittenTwoBeatSpans.contrastedDivider(bar, right, source, width, height, gap))
                proved.put(m, owners);
        }

        List<ScoreNoteEvent> edited = null;
        var changed = new java.util.HashSet<Integer>();
        for (var entry : proved.entrySet()) {
            int bar = entry.getKey();
            var region = regions.get(bar);
            float tolerance = (region.bottom() - region.top()) * .15f;
            boolean repeated = proved.keySet().stream().anyMatch(near -> near != bar && Math.abs(near - bar) <= 2
                    && Math.abs(regions.get(near).top() - region.top()) <= tolerance
                    && Math.abs(regions.get(near).bottom() - region.bottom()) <= tolerance);
            if (!repeated) continue;
            var owners = entry.getValue();
            var heads = new ArrayList<ClosedSixteenthDyads.Head>(8);
            for (int i : owners) {
                var n = notes.get(i).withBeamAndStem(2, -1);
                float x = (region.left() + (region.right() - region.left()) * n.positionInMeasure()) * width;
                heads.add(new ClosedSixteenthDyads.Head(i, n, x, n.pageY() * height));
            }
            int page = beams.noteOrigins().get(owners.get(0)).orElseThrow().pageIndex();
            var rebuilt = ClosedSixteenthDyads.replaceMonophonicDoubleRails(beams, page, heads);
            if (rebuilt == beams && !completeGroups(beams, groups, owners)) continue;
            beams = rebuilt;
            if (edited == null) edited = new ArrayList<>(notes);
            for (var head : heads) {
                if (!head.note().equals(notes.get(head.owner()))) {
                    edited.set(head.owner(), head.note());
                    changed.add(head.owner());
                }
            }
        }
        if (edited == null) return score;
        return score.withNotes(edited, java.util.stream.IntStream.range(0, edited.size()).boxed().toList())
                .withBeamSource(beams)
                .withClockContextSource(score.clockContextSource().withoutNoteObservations(changed));
    }

    /** Neighboring lower-staff bars can retain complete upstem quartets after beam capture misses them. */
    static ScorePageInterpretation restoreUpwardBassQuartets(
            ScorePageInterpretation score, byte[] prepared, byte[] raw, int width, int height) {
        if (width <= 0 || height <= 0 || prepared == null || raw == null
                || raw.length != (long) width * height || prepared.length != raw.length) return score;
        var candidates = lanes(score, true);
        if (candidates.size() < 2) return score;
        var regions = score.measures();
        var notes = score.notes();
        var source = score.beamSource();
        var groups = groupsByAnchor(source);
        var proved = new HashMap<Integer, BassQuartets>();
        for (var entry : candidates.entrySet()) {
            int m = entry.getKey().measure();
            var owners = entry.getValue();
            if (contradictedByMeter(score, m) || hasConflictingGroups(source, groups, owners)
                    || owners.stream().anyMatch(i -> notes.get(i).stemDirection() < 0)) continue;
            var bar = regions.get(m);
            boolean previous = candidates.containsKey(new Lane(m - 1, 1))
                    && WrittenThreeBeatSpans.sameRow(regions.get(m - 1), bar);
            boolean next = candidates.containsKey(new Lane(m + 1, 1))
                    && WrittenThreeBeatSpans.sameRow(bar, regions.get(m + 1));
            if (!previous && !next) continue;
            var lane = owners.stream().map(notes::get).toList();
            float gap = sourceQuartets(lane, bar, raw, width, height, QuartetShafts.UP, .30f, true);
            if (gap == 0 || prepared != raw
                    && sourceQuartets(lane, bar, prepared, width, height, QuartetShafts.UP, .30f, true) == 0)
                continue;
            float right = m + 1 < regions.size() && WrittenThreeBeatSpans.sameRow(bar, regions.get(m + 1))
                    ? (bar.right() + regions.get(m + 1).left()) * .5f : bar.right();
            if (WrittenTwoBeatSpans.contrastedDivider(bar, right, raw, width, height, gap))
                proved.put(m, new BassQuartets(owners, gap));
        }

        List<ScoreNoteEvent> edited = null;
        var rhythmChanges = new java.util.HashSet<Integer>();
        for (var entry : proved.entrySet()) {
            int m = entry.getKey();
            var bar = regions.get(m);
            var evidence = entry.getValue();
            boolean reinforced = proved.containsKey(m - 1) && WrittenThreeBeatSpans.sameRow(regions.get(m - 1), bar)
                    && Math.abs(proved.get(m - 1).gap() - evidence.gap()) <= .12f * evidence.gap()
                    || proved.containsKey(m + 1) && WrittenThreeBeatSpans.sameRow(bar, regions.get(m + 1))
                    && Math.abs(proved.get(m + 1).gap() - evidence.gap()) <= .12f * evidence.gap();
            if (!reinforced) continue;
            var owners = evidence.owners();
            var handles = new ArrayList<ClosedSixteenthDyads.Head>(8);
            for (int i : owners) {
                var n = notes.get(i).withBeamAndStem(2, 1);
                float x = (bar.left() + (bar.right() - bar.left()) * n.positionInMeasure()) * width;
                handles.add(new ClosedSixteenthDyads.Head(i, n, x, n.pageY() * height));
            }
            var page = source.noteOrigins().get(owners.get(0)).orElseThrow().pageIndex();
            var rebuilt = ClosedSixteenthDyads.replaceMonophonicDoubleRails(source, page, handles);
            if (rebuilt == source) continue;
            source = rebuilt;
            if (edited == null) edited = new ArrayList<>(notes);
            for (var head : handles) {
                if (head.note().beamCount() != notes.get(head.owner()).beamCount()) rhythmChanges.add(head.owner());
                edited.set(head.owner(), head.note());
            }
        }
        if (edited == null) return score;
        return score.withNotes(edited, java.util.stream.IntStream.range(0, notes.size()).boxed().toList())
                .withBeamSource(source)
                .withClockContextSource(score.clockContextSource().withoutNoteObservations(rhythmChanges));
    }

    private record BassQuartets(List<Integer> owners, float gap) {}

    /** Use complete neighboring evidence without substituting an inferred page-wide meter. */
    static Map<ScoreNoteEvent, Double> onsets(ScorePageInterpretation score) {
        var proved = lanes(score);
        var source = score.beamSource();
        var groups = groupsByAnchor(source);
        proved.entrySet().removeIf(entry -> !completeGroups(source, groups, entry.getValue())
                || contradictedByMeter(score, entry.getKey().measure()));
        var result = new IdentityHashMap<ScoreNoteEvent, Double>();
        for (var owners : crossedBars(score)) {
            if (completeGroups(source, groups, owners)
                    && owners.subList(0, 4).stream().allMatch(i -> score.notes().get(i).crossStaffBeam()))
                addOnsets(score, owners, result);
        }
        for (var entry : proved.entrySet()) {
            var lane = entry.getKey();
            boolean corroborated = false;
            for (int delta = -3; delta <= 3 && !corroborated; delta++) {
                int measure = lane.measure() + delta;
                if (measure < 0 || measure >= score.measures().size()) continue;
                if (delta == 0) {
                    corroborated = proved.containsKey(new Lane(measure, 1 - lane.staff()));
                } else if (proved.containsKey(new Lane(measure, 0)) || proved.containsKey(new Lane(measure, 1))) {
                    var a = score.measures().get(lane.measure());
                    var b = score.measures().get(measure);
                    corroborated = Math.abs(a.top() - b.top()) < (a.bottom() - a.top()) * .2f;
                }
            }
            if (!corroborated) continue;
            addOnsets(score, entry.getValue(), result);
        }
        return result;
    }

    private static final List<List<Integer>> SHORT_MIXED_RAILS = List.of(DOUBLE_RAILS, List.of(1));

    private static Map<Integer, List<Integer>> mixedBars(ScorePageInterpretation score) {
        var rows = new HashMap<Integer, List<Integer>>();
        for (int i = 0; i < score.notes().size(); i++) {
            var note = score.notes().get(i);
            int bar = note.measureIndex();
            if (bar > 0 && bar < score.measures().size() && note.staffIndex() == 0 && note.staffCount() == 2)
                rows.computeIfAbsent(bar, unused -> new ArrayList<>()).add(i);
        }
        for (var rest : score.rests()) if (rest.staffIndex() == 0) rows.remove(rest.measureIndex());
        rows.entrySet().removeIf(entry -> {
            var row = entry.getValue();
            if (row.size() < 6 || row.size() > 7 || contradictedByMeter(score, entry.getKey())
                    || score.measures().get(entry.getKey()).cadenceQuarterBeats() != 0) return true;
            // An opposing shaft on the secondary rail is separate from the downstem melody.
            // Keep that event and require all six actual melody shafts independently below.
            row.removeIf(i -> score.notes().get(i).stemDirection() > 0);
            if (row.size() != 6) return true;
            row.sort(Comparator.comparingDouble(i -> score.notes().get(i).positionInMeasure()));
            return !mixedHeads(score.notes(), row);
        });
        return rows;
    }

    private static boolean mixedHeads(List<ScoreNoteEvent> notes, List<Integer> row) {
        var first = notes.get(row.get(0));
        if (first.positionInMeasure() > .23f || notes.get(row.get(5)).positionInMeasure() < .83f) return false;
        double previous = 0;
        for (int i = 0; i < row.size(); i++) {
            var note = notes.get(row.get(i));
            double x = note.positionInMeasure();
            if (!Double.isFinite(x) || note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || note.visualSize() != ScoreNoteEvent.VisualSize.FULL || note.beamCount() > 2
                    || note.clefBottomDiatonic() != first.clefBottomDiatonic()
                    || note.clefBottomDiatonic() == ScoreNoteEvent.CLEF_UNKNOWN
                    || note.tupletDivisor() != 1 || note.tupletNormalNotes() != 1 || note.augmentationDots() != 0
                    || note.unbeamedDurationBeats() > 1 || note.leadingRestBeats() != 0 || note.followingRestBeats() != 0
                    || note.crossStaffBeam() || note.tiedFromPrevious() || note.boundaryTies() != 0
                    || (note.articulations() & NoteOrnament.GRACE) != 0
                    || i > 0 && (x - previous < .065 || x - previous > .24)) return false;
            previous = x;
        }
        return true;
    }

    static ScorePageInterpretation restoreMixedDupleRails(ScorePageInterpretation score, byte[] prepared, byte[] raw,
            int width, int height, int physicalPage) {
        if (width <= 0 || height <= 0 || prepared == null || raw == null
                || prepared.length != (long) width * height || raw.length != prepared.length
                || score.beamSource().noteOrigins().size() != score.notes().size()) return score;
        var beams = score.beamSource();
        List<ScoreNoteEvent> edited = null;
        var removed = new java.util.BitSet();
        for (var entry : mixedBars(score).entrySet()) {
            var notes = score.notes();
            var region = score.measures().get(entry.getKey());
            var row = entry.getValue();
            float gap = (region.bottom() - region.top()) * height / 19.5f;
            if (gap < 11 || gap > 29) continue;
            float[] x = new float[6], y = new float[6];
            for (int i = 0; i < row.size(); i++) {
                var note = notes.get(row.get(i));
                x[i] = (region.left() + (region.right() - region.left()) * note.positionInMeasure()) * width;
                y[i] = note.pageY() * height;
            }
            var opening = PairedGraceBeamInk.closedDownstemQuartet(prepared, raw, width, height,
                    java.util.Arrays.copyOf(x, 4), java.util.Arrays.copyOf(y, 4), gap);
            if (opening == null) continue;
            float[] tailX = {x[4], x[5]}, tailY = {y[4], y[5]};
            var preparedPair = PairedGraceBeamInk.closedDownstemPair(
                    prepared, width, height, tailX, tailY, gap, opening, x[3], 2);
            if (preparedPair == null) continue;
            var rawPair = PairedGraceBeamInk.closedDownstemPair(
                    raw, width, height, tailX, tailY, gap, opening, x[3], 1);
            if (rawPair == null) continue;
            var owners = withProvedMixedAnchors(beams, row, physicalPage);
            var repaired = ClosedArpeggioTriplets.replaceGroups(owners, row, SHORT_MIXED_RAILS, 0);
            if (repaired == owners) continue;
            beams = repaired;
            if (edited == null) edited = new ArrayList<>(notes);
            for (int i = 0; i < row.size(); i++)
                edited.set(row.get(i), notes.get(row.get(i)).withBeamAndStem(i < 4 ? 2 : 1, -1));
            for (int i = 0; i < notes.size(); i++) {
                var note = notes.get(i);
                if (note.measureIndex() != entry.getKey() || !unownedGraceAlias(note)
                        || beams.noteOrigins().get(i).isPresent() || score.clockContextSource().ownsNote(i)) continue;
                float aliasX = (region.left() + (region.right() - region.left()) * note.positionInMeasure()) * width;
                float aliasY = note.pageY() * height;
                if (PairedGraceBeamInk.ownsGraceAlias(prepared, width, aliasX, aliasY, gap, preparedPair)
                        && PairedGraceBeamInk.ownsGraceAlias(raw, width, aliasX, aliasY, gap, rawPair))
                    removed.set(i);
            }
        }
        if (edited == null) return score;
        var owners = java.util.stream.IntStream.range(0, edited.size())
                .filter(i -> !removed.get(i)).boxed().toList();
        return score.withBeamSource(beams).withNotes(owners.stream().map(edited::get).toList(), owners)
                .withClockContextSource(score.clockContextSource().withoutUnownedNotes(removed));
    }

    private static boolean unownedGraceAlias(ScoreNoteEvent note) {
        return note.staffIndex() == 0 && note.staffCount() == 2 && note.kind() == ScoreNoteEvent.Kind.PITCHED
                && note.visualSize() == ScoreNoteEvent.VisualSize.FULL && note.stemDirection() == 1
                && note.beamCount() == 1 && (note.articulations() & ~NoteOrnament.GRACE_SLASH) == NoteOrnament.GRACE
                && note.writtenAccidental() == ScoreNoteEvent.ACCIDENTAL_FROM_KEY
                && note.augmentationDots() == 0 && note.unbeamedDurationBeats() == 0
                && note.tupletDivisor() == 1 && note.tupletNormalNotes() == 1
                && !note.crossStaffBeam() && !note.tiedFromPrevious() && note.boundaryTies() == 0
                && note.leadingRestBeats() == 0 && note.followingRestBeats() == 0;
    }

    private static ScoreBeamSource withProvedMixedAnchors(ScoreBeamSource source, List<Integer> row, int page) {
        if (page < 0 || row.stream().anyMatch(i -> source.noteOrigins().get(i).isPresent())
                || !source.groups().isEmpty() || !source.detachedColumns().isEmpty()
                || source.noteOrigins().stream().anyMatch(java.util.Optional::isPresent)) return source;
        var owners = new ArrayList<>(source.noteOrigins());
        for (int i : row) owners.set(i, java.util.Optional.of(new ScoreBeamSource.Anchor(page, i)));
        return new ScoreBeamSource(List.of(), List.of(), owners);
    }

    static Map<ScoreNoteEvent, Double> mixedDupleOnsets(ScorePageInterpretation score) {
        var beams = score.beamSource();
        if (beams.noteOrigins().size() != score.notes().size() || beams.groups().isEmpty()) return Map.of();
        var groups = groupsByAnchor(beams);
        var result = new IdentityHashMap<ScoreNoteEvent, Double>();
        for (var row : mixedBars(score).values()) {
            if (!matchesShortGroup(beams, groups, row.subList(0, 4), DOUBLE_RAILS)
                    || !matchesShortGroup(beams, groups, row.subList(4, 6), List.of(1))) continue;
            boolean literal = true;
            for (int i = 0; i < row.size(); i++) {
                var note = score.notes().get(row.get(i));
                if (note.stemDirection() != -1 || note.beamCount() != (i < 4 ? 2 : 1)) literal = false;
            }
            if (literal) for (int i = 0; i < row.size(); i++)
                result.put(score.notes().get(row.get(i)), i < 4 ? i * .25 : 1 + (i - 4) * .5);
        }
        return result;
    }

    private static boolean matchesShortGroup(ScoreBeamSource beams,
            Map<ScoreBeamSource.Anchor, ScoreBeamSource.Group> groups, List<Integer> owners, List<Integer> rails) {
        var first = beams.noteOrigins().get(owners.get(0)).orElse(null);
        if (first == null) return false;
        var group = groups.get(first);
        if (group == null || group.tupletMark() != null || !group.hooks().isEmpty()
                || !group.bridges().equals(rails) || group.columns().size() != owners.size()) return false;
        for (int i = 0; i < owners.size(); i++) {
            var anchor = beams.noteOrigins().get(owners.get(i)).orElse(null);
            if (anchor == null || !group.columns().get(i).members().equals(List.of(anchor))) return false;
        }
        return true;
    }

    private static void addOnsets(ScorePageInterpretation score, List<Integer> owners,
            Map<ScoreNoteEvent, Double> result) {
        for (int i = 0; i < owners.size(); i++) result.put(score.notes().get(owners.get(i)), i * .25);
    }

    private static List<List<Integer>> crossedBars(ScorePageInterpretation score) {
        var notes = score.notes();
        var source = score.beamSource();
        var result = new ArrayList<List<Integer>>();
        if (source.noteOrigins().size() != notes.size()) return result;
        var candidates = new HashMap<Integer, List<Integer>>();
        for (var rest : score.rests()) {
            int bar = rest.measureIndex();
            if (centeredWholeRest(rest) && rest.staffIndex() == 1 && bar > 0 && bar < score.measures().size()
                    && score.measures().get(bar).cadenceQuarterBeats() == 0 && !contradictedByMeter(score, bar)
                    && score.rests().stream().noneMatch(other -> other != rest && other.measureIndex() == bar))
                candidates.put(bar, new ArrayList<>());
        }
        if (candidates.isEmpty()) return result;
        for (int i = 0; i < notes.size(); i++) {
            var owners = candidates.get(notes.get(i).measureIndex());
            if (owners != null) owners.add(i);
        }
        for (var owners : candidates.values()) {
            if (owners.size() != 8) continue;
            owners.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
            if (!regularSixteenths(notes, source, owners, true)) continue;
            boolean crossed = true;
            for (int i = 0; i < owners.size(); i++) {
                var note = notes.get(owners.get(i));
                if (i < 3 ? note.staffIndex() != 1 || note.stemDirection() != 1
                        : note.staffIndex() != 0 || note.stemDirection() > 0) crossed = false;
            }
            if (crossed) result.add(owners);
        }
        return result;
    }

    private static ScorePageInterpretation restoreCrossedQuartets(ScorePageInterpretation score,
            byte[] ink, int width, int height) {
        var source = score.beamSource();
        var bars = crossedBars(score);
        if (bars.isEmpty()) return score;
        var groups = groupsByAnchor(source);
        var updated = new ArrayList<>(score.notes());
        for (var owners : bars) {
            boolean complete = completeGroups(source, groups, owners);
            if (complete && owners.subList(0, 4).stream().allMatch(i -> updated.get(i).crossStaffBeam())
                    || hasConflictingGroups(source, groups, owners)) continue;
            int bar = updated.get(owners.get(0)).measureIndex();
            var region = score.measures().get(bar);
            var heads = owners.stream().map(i -> {
                var note = updated.get(i);
                return new ClosedSixteenthDyads.Head(i, note,
                        (region.left() + (region.right() - region.left()) * note.positionInMeasure()) * width,
                        note.pageY() * height);
            }).toList();
            float gap = noteStepGap(heads.subList(3, 8));
            if (gap == 0) continue;
            var first = quartetRails(ink, width, height, heads.subList(0, 4), gap, QuartetShafts.CROSSED);
            if (first == null) continue;
            var second = quartetRails(ink, width, height, heads.subList(4, 8), gap, QuartetShafts.DOWN);
            if (second == null || second.leftY() - first.rightY()
                    < Math.max(gap, (second.leftX() - first.rightX()) * .55f)) continue;
            int page = source.noteOrigins().get(owners.get(0)).orElseThrow().pageIndex();
            var rebuilt = complete ? source : ClosedSixteenthDyads.replaceMonophonicDoubleRails(source, page, heads);
            if (rebuilt == source && !complete) continue;
            source = rebuilt;
            for (int i : owners.subList(0, 4))
                updated.set(i, updated.get(i).withCrossStaffBeam().withFollowingRest(0));
        }
        return updated.equals(score.notes()) && source == score.beamSource() ? score : score.withBeamSource(source)
                .withNotes(updated, java.util.stream.IntStream.range(0, updated.size()).boxed().toList())
                .withClockContextSource(score.clockContextSource());
    }

    private static boolean contradictedByMeter(ScorePageInterpretation score, int measure) {
        ScoreMeterChange last = null;
        for (var meter : score.meterChanges()) {
            if (meter.measureIndex() <= measure) last = meter;
        }
        return last != null && last.numerator() * 4 != last.denominator() * 2;
    }

    private static Map<Lane, List<Integer>> lanes(ScorePageInterpretation score) {
        return lanes(score, false);
    }

    private static Map<Lane, List<Integer>> lanes(ScorePageInterpretation score, boolean restoreUpwardBass) {
        var rows = new HashMap<Lane, List<Integer>>();
        var notes = score.notes();
        var source = score.beamSource();
        if (source.noteOrigins().size() != notes.size()) return rows;
        for (int i = 0; i < notes.size(); i++) {
            var note = notes.get(i);
            int measure = note.measureIndex();
            if (measure <= 0 || measure >= score.measures().size() || note.staffCount() != 2
                    || note.staffIndex() < 0 || note.staffIndex() > 1
                    || restoreUpwardBass && note.staffIndex() != 1) continue;
            rows.computeIfAbsent(new Lane(measure, note.staffIndex()), unused -> new ArrayList<>()).add(i);
        }
        for (var rest : score.rests()) rows.remove(new Lane(rest.measureIndex(), rest.staffIndex()));
        for (var it = rows.entrySet().iterator(); it.hasNext(); ) {
            var row = it.next();
            var owners = row.getValue();
            if (owners.size() != 8 || score.measures().get(row.getKey().measure()).cadenceQuarterBeats() != 0) {
                it.remove();
                continue;
            }
            owners.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
            if (!regularSixteenths(notes, source, owners, false, false, restoreUpwardBass)) it.remove();
        }
        return rows;
    }

    private static boolean uniformLane(List<ScoreNoteEvent> notes, ScoreBeamSource source, List<Integer> owners) {
        return regularSixteenths(notes, source, owners, false);
    }

    private static boolean regularSixteenths(List<ScoreNoteEvent> notes, ScoreBeamSource source,
            List<Integer> owners, boolean crossed) {
        return regularSixteenths(notes, source, owners, crossed, false);
    }

    private static boolean regularSixteenths(List<ScoreNoteEvent> notes, ScoreBeamSource source,
            List<Integer> owners, boolean crossed, boolean allowFaintRail) {
        return regularSixteenths(notes, source, owners, crossed, allowFaintRail, false);
    }

    private static boolean regularSixteenths(List<ScoreNoteEvent> notes, ScoreBeamSource source,
            List<Integer> owners, boolean crossed, boolean allowFaintRail, boolean allowOvercountedRail) {
        float first = notes.get(owners.get(0)).positionInMeasure(), last = notes.get(owners.get(7)).positionInMeasure();
        if (first > .20f || last < .86f) return false;
        float pulse = (last - first) / 7, previous = first;
        int clef = notes.get(owners.get(0)).clefBottomDiatonic();
        for (int i = 0; i < owners.size(); i++) {
            int owner = owners.get(i);
            var note = notes.get(owner);
            float x = note.positionInMeasure();
            float maxStep = note.writtenAccidental() == ScoreNoteEvent.ACCIDENTAL_FROM_KEY ? 1.54f : 1.72f;
            if (source != null && source.noteOrigins().get(owner).isEmpty()
                    || note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || note.visualSize() != ScoreNoteEvent.VisualSize.FULL
                    || !crossed && note.clefBottomDiatonic() != clef
                    || note.clefBottomDiatonic() == ScoreNoteEvent.CLEF_UNKNOWN
                    || note.staffCount() != 2 || note.tupletDivisor() != 1
                    || note.beamCount() != 2 && (!allowFaintRail || note.beamCount() != 1)
                            && (!allowOvercountedRail || note.beamCount() != 3)
                    || allowFaintRail && note.stemDirection() > 0
                    || note.augmentationDots() != 0 || note.leadingRestBeats() != 0
                    || note.followingRestBeats() != 0 && !(crossed && i == 2 && note.followingRestBeats() == 4)
                    || !crossed && note.crossStaffBeam() || note.tiedFromPrevious() || note.boundaryTies() != 0
                    || (note.articulations() & NoteOrnament.GRACE) != 0
                    || i > 0 && (x - previous < pulse * .60f || x - previous > pulse * maxStep)) return false;
            previous = x;
        }
        return true;
    }

    private static Map<ScoreBeamSource.Anchor, ScoreBeamSource.Group> groupsByAnchor(ScoreBeamSource source) {
        var result = new HashMap<ScoreBeamSource.Anchor, ScoreBeamSource.Group>();
        for (var group : source.groups()) {
            for (var column : group.columns()) {
                for (var member : column.members()) result.put(member, group);
            }
        }
        return result;
    }

    private static boolean completeGroups(ScoreBeamSource source,
            Map<ScoreBeamSource.Anchor, ScoreBeamSource.Group> groups, List<Integer> owners) {
        for (int first = 0; first < 8; first += 4) {
            var group = groups.get(source.noteOrigins().get(owners.get(first)).orElseThrow());
            if (group == null || group.columns().size() != 4 || !group.bridges().equals(DOUBLE_RAILS)
                    || group.tupletMark() != null || !group.hooks().isEmpty()) return false;
            for (int i = 0; i < 4; i++) {
                var anchor = source.noteOrigins().get(owners.get(first + i)).orElseThrow();
                if (!group.columns().get(i).members().equals(List.of(anchor))) return false;
            }
        }
        return true;
    }

    private static boolean hasConflictingGroups(ScoreBeamSource source,
            Map<ScoreBeamSource.Anchor, ScoreBeamSource.Group> groups, List<Integer> owners) {
        for (int owner : owners) {
            var group = groups.get(source.noteOrigins().get(owner).orElseThrow());
            if (group != null && (group.tupletMark() != null || !group.hooks().isEmpty()
                    || group.bridges().stream().anyMatch(mask -> mask > 3))) return true;
        }
        return false;
    }

    private static boolean provesBothQuartets(byte[] ink, int width, int height,
            List<ClosedSixteenthDyads.Head> heads) {
        float gap = noteStepGap(heads);
        if (gap == 0) return false;
        var budget = new PrintedBeamShafts.Budget(180_000);
        PrintedBeamShafts.Shaft previous = null;
        for (int i = 0; i < heads.size(); i++) {
            var head = heads.get(i);
            var shafts = PrintedBeamShafts.at(ink, width, height, head.x(), head.y(), gap, budget);
            if (shafts.isEmpty()) shafts = ClosedOctaveTripletBars.contrastShaft(
                    ink, width, height, head.x(), head.y(), gap, budget);
            if (budget.refused() || shafts.size() != 1) return false;
            var shaft = shafts.get(0);
            int stem = head.note().stemDirection();
            if (stem != 0 && shaft.direction() != -stem) return false;
            if (previous != null) {
                boolean same = previous.direction() == shaft.direction();
                if (i == 4 ? same && !WrappedEighthTriplets.matchesBeamRails(ink, width, height, previous, shaft, gap, 0)
                        : !same || !WrappedEighthTriplets.matchesBeamRails(ink, width, height, previous, shaft, gap, 2))
                    return false;
            }
            previous = shaft;
        }
        return true;
    }

    private static boolean restsAcrossLane(ScorePageInterpretation score, Lane lane) {
        int otherStaff = 1 - lane.staff();
        if (score.notes().stream().anyMatch(n -> n.measureIndex() == lane.measure()
                && n.staffIndex() == otherStaff)) return false;
        var rests = score.rests().stream().filter(r -> r.measureIndex() == lane.measure()
                && r.staffIndex() == otherStaff).toList();
        if (rests.size() != 1) return false;
        return centeredWholeRest(rests.get(0));
    }

    private static boolean centeredWholeRest(ScoreRestEvent rest) {
        return rest.staffCount() == 2 && rest.kind() == ScoreRestEvent.Kind.LITERAL
                && rest.durationBeats() == 4 && rest.positionInMeasure() >= .37f
                && rest.positionInMeasure() <= .63f;
    }

    /** Low rails may put a shaft beyond the normal scan window or directly across a staff rule. */
    private static boolean provesLowDoubleRails(byte[] ink, int width, int height,
            List<ClosedSixteenthDyads.Head> heads) {
        float gap = noteStepGap(heads);
        if (gap == 0 || heads.stream().anyMatch(h -> h.note().stemDirection() > 0)) return false;
        var budget = new PrintedBeamShafts.Budget(180_000);
        var shafts = new ArrayList<PrintedBeamShafts.Shaft>(8);
        for (var head : heads) {
            var found = PrintedBeamShafts.at(ink, width, height, head.x(), head.y(), gap, budget);
            if (found.isEmpty()) found = ClosedOctaveTripletBars.contrastShaft(
                    ink, width, height, head.x(), head.y(), gap, budget);
            if (budget.refused() || found.size() > 1 || !found.isEmpty() && found.get(0).direction() != 1)
                return false;
            shafts.add(found.isEmpty() ? null : found.get(0));
        }

        for (int first = 0; first < 8; first += 4) {
            if (connectsQuartet(ink, width, height, gap, shafts, first)) continue;
            int corrected = -1;
            PrintedBeamShafts.Shaft replacement = null;
            for (int i = first; i < first + 4; i++) {
                var candidate = extendedLowShaft(ink, width, height, gap, heads.get(i), shafts, first, i);
                if (candidate == null) continue;
                var old = shafts.set(i, candidate);
                if (connectsQuartet(ink, width, height, gap, shafts, first)) {
                    if (replacement != null) return false;
                    corrected = i;
                    replacement = candidate;
                }
                shafts.set(i, old);
            }
            if (replacement == null) return false;
            shafts.set(corrected, replacement);
        }
        var left = shafts.get(3);
        var right = shafts.get(4);
        if (WrappedEighthTriplets.matchesBeamRails(ink, width, height, left, right, gap, 0)) return true;
        var bottoms = heads.stream().map(h -> h.y() + h.note().staffStep() * gap * .5f).sorted().toList();
        float staffBottom = (bottoms.get(3) + bottoms.get(4)) * .5f;
        return WrappedEighthTriplets.separatedOctaveQuartets(ink, width, height, left, right, gap, staffBottom);
    }

    private record Rail(int leftX, int leftY, int rightX, int rightY, int spacing) {}

    private enum QuartetShafts { UP, DOWN, CROSSED, CROSSING_UP }

    /** Two upper quartets each borrow their second head from the lower staff. */
    static float sourceMixedStaffQuartets(List<ScoreNoteEvent> notes, MeasureRegion bar,
            byte[] ink, int width, int height, boolean upper) {
        return sourceQuartets(notes, bar, ink, width, height,
                upper ? QuartetShafts.CROSSING_UP : QuartetShafts.DOWN,
                upper ? QuartetShafts.CROSSING_UP : QuartetShafts.DOWN, .45f, true, true);
    }

    static float sourceUpwardQuartets(List<ScoreNoteEvent> notes, MeasureRegion bar,
            byte[] source, int width, int height) {
        return sourceQuartets(notes, bar, source, width, height, QuartetShafts.UP, .30f);
    }

    static float sourceUpwardQuartetsBesideStaffRule(List<ScoreNoteEvent> notes, MeasureRegion bar,
            byte[] source, int width, int height) {
        return sourceQuartets(notes, bar, source, width, height, QuartetShafts.UP, QuartetShafts.UP,
                .30f, false, true);
    }

    static float sourceSteepUpwardQuartets(List<ScoreNoteEvent> notes, MeasureRegion bar,
            byte[] source, int width, int height) {
        return sourceQuartets(notes, bar, source, width, height, QuartetShafts.UP, .57f);
    }

    static float sourceSteepDownwardQuartets(List<ScoreNoteEvent> notes, MeasureRegion bar,
            byte[] source, int width, int height) {
        return sourceQuartets(notes, bar, source, width, height, QuartetShafts.DOWN, .67f);
    }

    static float sourceDownwardQuartets(List<ScoreNoteEvent> notes, MeasureRegion bar,
            byte[] source, int width, int height) {
        return sourceQuartets(notes, bar, source, width, height, QuartetShafts.DOWN, .46f);
    }

    static float sourceExactUpwardQuartets(List<ScoreNoteEvent> notes, MeasureRegion bar,
            byte[] source, int width, int height) {
        return sourceQuartets(notes, bar, source, width, height, QuartetShafts.UP, .30f, true);
    }

    static float sourceUpThenDownQuartets(List<ScoreNoteEvent> notes, MeasureRegion bar,
            byte[] source, int width, int height) {
        return sourceQuartets(notes, bar, source, width, height, QuartetShafts.UP, QuartetShafts.DOWN,
                .46f, true);
    }

    static float sourceDownThenUpQuartets(List<ScoreNoteEvent> notes, MeasureRegion bar,
            byte[] source, int width, int height) {
        return sourceQuartets(notes, bar, source, width, height, QuartetShafts.DOWN, QuartetShafts.UP,
                .46f, true);
    }

    private static float sourceQuartets(List<ScoreNoteEvent> notes, MeasureRegion bar,
            byte[] source, int width, int height, QuartetShafts shafts, float slopeLimit) {
        return sourceQuartets(notes, bar, source, width, height, shafts, slopeLimit, false);
    }

    private static float sourceQuartets(List<ScoreNoteEvent> notes, MeasureRegion bar,
            byte[] source, int width, int height, QuartetShafts shafts, float slopeLimit, boolean literalTwoRails) {
        return sourceQuartets(notes, bar, source, width, height, shafts, shafts, slopeLimit, literalTwoRails);
    }

    private static float sourceQuartets(List<ScoreNoteEvent> notes, MeasureRegion bar,
            byte[] source, int width, int height, QuartetShafts firstShafts, QuartetShafts lastShafts,
            float slopeLimit, boolean literalTwoRails) {
        return sourceQuartets(notes, bar, source, width, height, firstShafts, lastShafts,
                slopeLimit, literalTwoRails, false);
    }

    private static float sourceQuartets(List<ScoreNoteEvent> notes, MeasureRegion bar,
            byte[] source, int width, int height, QuartetShafts firstShafts, QuartetShafts lastShafts,
            float slopeLimit, boolean literalTwoRails, boolean ruleCanCrossSeam) {
        if (notes.size() != 8) return 0;
        var heads = new ArrayList<ClosedSixteenthDyads.Head>(8);
        for (int i = 0; i < notes.size(); i++) {
            var note = notes.get(i);
            float x = (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * width;
            heads.add(new ClosedSixteenthDyads.Head(i, note, x, note.pageY() * height));
        }
        float gap = noteStepGap(heads);
        if (gap == 0) return 0;
        var first = quartetRails(source, width, height, heads.subList(0, 4), gap, firstShafts, slopeLimit);
        if (first == null) return 0;
        var last = quartetRails(source, width, height, heads.subList(4, 8), gap, lastShafts, slopeLimit);
        if (last == null || last.leftX() - first.rightX() < .65f * gap) return 0;
        if (literalTwoRails && (extraUpwardRail(source, width, height, first, gap)
                || extraUpwardRail(source, width, height, last, gap))) return 0;
        // Refuse a continuous outer rail through the seam between the two groups.
        int inset = Math.round(gap * .20f);
        int firstOuter = first.rightY() + (firstShafts == QuartetShafts.DOWN ? first.spacing() - inset : inset);
        int lastOuter = last.leftY() + (lastShafts == QuartetShafts.DOWN ? last.spacing() - inset : inset);
        if (!BeamInkConnectivity.connected(source, width, height, first.rightX(), firstOuter,
                last.leftX(), lastOuter, gap)) return gap;
        if (!ruleCanCrossSeam) return 0;
        var left = seamShaft(first.rightX(), first.rightY(), heads.get(3));
        var right = seamShaft(last.leftX(), last.leftY(), heads.get(4));
        var bottoms = heads.stream().map(h -> h.y() + gap * h.note().staffStep() * .5f).sorted().toList();
        float staffBottom = (bottoms.get(3) + bottoms.get(4)) * .5f;
        return WrappedEighthTriplets.separatedOctaveQuartets(
                source, width, height, left, right, gap, staffBottom) ? gap : 0;
    }

    private static PrintedBeamShafts.Shaft seamShaft(int x, int rail, ClosedSixteenthDyads.Head h) {
        return new PrintedBeamShafts.Shaft(x, x, Math.round(h.y()), rail, -1,
                List.of(new PrintedBeamShafts.Column(x, rail)));
    }

    /** An attached third beam or hook cannot supply a sixteenth-note clock. */
    private static boolean extraUpwardRail(byte[] ink, int width, int height, Rail rail, float gap) {
        int halfThickness = Math.max(2, Math.round(.12f * gap));
        int extraTolerance = Math.max(1, Math.round(.12f * gap));
        int required = Math.round(.73f * gap);
        int spacing = rail.spacing();
        for (int side : new int[] {-1, 1}) {
            int columns = 0;
            for (int x = rail.leftX() + 2; x + 2 <= rail.rightX(); x++) {
                float u = (x - rail.leftX()) / (float) (rail.rightX() - rail.leftX());
                int first = Math.round(rail.leftY() + u * (rail.rightY() - rail.leftY()));
                int expected = first + (side < 0 ? -spacing : 2 * spacing);
                int seam = first + (side < 0 ? -spacing / 2 : 3 * spacing / 2);
                if (expected - extraTolerance - halfThickness < 0
                        || expected + extraTolerance + halfThickness >= height) return true;
                boolean thick = false;
                for (int y = expected - extraTolerance; y <= expected + extraTolerance; y++) {
                    int dark = 0;
                    for (int row = y - halfThickness; row <= y + halfThickness; row++)
                        dark = Math.max(dark, ink[row * width + x] & 255);
                    if (dark < 139 && (ink[seam * width + x] & 255) - dark >= 24) {
                        thick = true;
                        break;
                    }
                }
                columns = thick ? columns + 1 : 0;
                if (columns >= required) return true;
            }
        }
        return false;
    }

    /** Follow the bright seam between two rails, then require a literal shaft at each head. */
    private static Rail quartetRails(byte[] ink, int width, int height,
            List<ClosedSixteenthDyads.Head> heads, float gap, QuartetShafts shafts) {
        return quartetRails(ink, width, height, heads, gap, shafts, .30f);
    }

    private static Rail quartetRails(byte[] ink, int width, int height,
            List<ClosedSixteenthDyads.Head> heads, float gap, QuartetShafts shafts, float slopeLimit) {
        boolean reachesUp = shafts != QuartetShafts.DOWN;
        boolean uniformlyUp = shafts == QuartetShafts.UP || shafts == QuartetShafts.CROSSING_UP;
        var axes = new int[4];
        for (int i = 0; i < axes.length; i++) {
            var head = heads.get(i);
            if (!Float.isFinite(head.x() + head.y()) || head.y() < 0 || head.y() >= height) return null;
            axes[i] = Math.round(head.x() + (uniformlyUp || shafts == QuartetShafts.CROSSED && i < 3 ? .5f : -.5f) * gap);
        }
        int x0 = axes[0], x1 = axes[3], margin = Math.round(gap * .45f) + 2;
        if (x0 < margin || x1 >= width - margin || x1 - x0 < 4 * gap || x1 - x0 > 9 * gap) return null;
        for (int i = 1; i < axes.length; i++) if (axes[i] - axes[i - 1] < .75f * gap) return null;
        int pad = Math.round(gap * .8f);
        int low = Math.round(heads.get(0).y() + (uniformlyUp ? -5.7f : reachesUp ? -4.1f : 1.35f) * gap);
        int high = Math.round(heads.get(0).y() + (reachesUp ? -2.0f : 5.0f) * gap);
        int maxRise = Math.round((x1 - x0) * slopeLimit);
        for (int y = low; y <= high; y++) {
            if (y < pad || y + pad >= height || (ink[y * width + x0 + pad] & 255) >= 170) continue;
            for (int rise = -maxRise; rise <= maxRise; rise++) {
                // Bound the candidate slope itself, including both rail bands.
                if (y + Math.min(0, rise) < pad) continue;
                int maxRow = y + Math.max(0, rise);
                for (int separation = Math.round(.65f * gap); separation <= Math.round(.98f * gap); separation += 2) {
                    if (maxRow + separation + pad >= height
                            || !coversDoubleRail(ink, width, x0, x1, y, rise, separation, gap)) continue;
                    boolean connected = true;
                    for (int i = 0; i < axes.length; i++) {
                        int rail = y + Math.round(rise * (axes[i] - x0) / (float) (x1 - x0));
                        boolean up = uniformlyUp || shafts == QuartetShafts.CROSSED && i < 3;
                        if (up) rail += separation;
                        if (!joinsRail(ink, width, axes[i], Math.round(heads.get(i).y()),
                                rail, up ? -1 : 1, gap, shafts == QuartetShafts.CROSSING_UP && i == 1)) {
                            connected = false;
                            break;
                        }
                    }
                    if (connected) return new Rail(x0, y, x1, y + rise, separation);
                }
            }
        }
        return null;
    }

    private static boolean coversDoubleRail(byte[] ink, int width, int x0, int x1,
            int y, int rise, int separation, float gap) {
        int finished = 0, witnessed = 0, step = Math.max(3, Math.round(gap * .23f));
        int radius = Math.max(1, Math.round(gap * .11f));
        for (int x = x0 + step; x <= x1 - step; x += step) {
            int row = y + Math.round(rise * (x - x0) / (float) (x1 - x0));
            int center = row + separation / 2;
            int seam = Math.max(ink[(center - 1) * width + x] & 255,
                    Math.max(ink[center * width + x] & 255, ink[(center + 1) * width + x] & 255));
            int first = Math.max(ink[(row - radius) * width + x] & 255,
                    ink[(row + radius) * width + x] & 255);
            int second = Math.max(ink[(row + separation - radius) * width + x] & 255,
                    ink[(row + separation + radius) * width + x] & 255);
            int rails = Math.max(first, second);
            if (rails < 139 && seam - rails >= 24) witnessed++;
            finished++;
        }
        return witnessed >= finished * .78f;
    }

    private static boolean joinsRail(byte[] ink, int width, int axis, int head, int rail, int direction, float gap, boolean crossing) {
        int margin = Math.max(2, Math.round(.17f * gap));
        int span = (rail - head) * direction - 2 * margin;
        if (span < gap || span > (crossing ? 12 : 6) * gap) return false;
        int flank = Math.round(gap * .27f);
        for (int x = axis - margin; x <= axis + margin; x++) {
            int hits = 0, hole = 0;
            for (int offset = margin; offset < margin + span; offset++) {
                int row = (head + offset * direction) * width;
                int dark = Math.min(ink[row + x - 1] & 255,
                        Math.min(ink[row + x] & 255, ink[row + x + 1] & 255));
                int background = Math.max(ink[row + x - flank] & 255, ink[row + x + flank] & 255);
                if (dark < 170 || background - dark >= 12) {
                    hits++;
                    hole = 0;
                } else if (++hole > (crossing ? Math.max(2 * margin, Math.round(.45f * gap)) : 2 * margin)) break;
            }
            if (hits >= .80f * span) return true;
        }
        return false;
    }

    private static boolean connectsQuartet(byte[] ink, int width, int height, float gap,
            List<PrintedBeamShafts.Shaft> shafts, int first) {
        for (int i = first + 1; i < first + 4; i++) {
            var left = shafts.get(i - 1);
            var right = shafts.get(i);
            if (left == null || right == null
                    || !WrappedEighthTriplets.matchesBeamRails(ink, width, height, left, right, gap, 2)) return false;
        }
        return true;
    }

    private static PrintedBeamShafts.Shaft extendedLowShaft(byte[] ink, int width, int height, float gap,
            ClosedSixteenthDyads.Head head, List<PrintedBeamShafts.Shaft> shafts, int first, int target) {
        var others = new ArrayList<PrintedBeamShafts.Shaft>(3);
        for (int i = first; i < first + 4; i++)
            if (i != target && shafts.get(i) != null) others.add(shafts.get(i));
        if (others.size() != 3) return null;
        var left = others.get(0);
        var right = others.get(2);
        int x0 = (left.left() + left.right()) / 2, x1 = (right.left() + right.right()) / 2;
        if (x1 <= x0 || Math.abs(right.endY() - left.endY()) > .20f * (x1 - x0)) return null;
        float slope = (right.endY() - left.endY()) / (float) (x1 - x0);
        var middle = others.get(1);
        float middleX = (middle.left() + middle.right()) * .5f;
        if (Math.abs(middle.endY() - (left.endY() + (middleX - x0) * slope)) > gap * .22f) return null;
        var existing = shafts.get(target);
        int from = Math.round(head.x() - .80f * gap), to = Math.round(head.x() - .36f * gap);
        int top = Math.round(head.y() + .15f * gap);
        if (from < 1 || to >= width || top < 0 || top >= height) return null;
        for (int x = from; x < to; x++) {
            int bottom = Math.round(left.endY() + (x - x0) * slope);
            float length = bottom - head.y();
            if (bottom >= height || length < 2.8f * gap || length > 6f * gap
                    || existing != null && (x < existing.left() - 1 || x > existing.right()
                            || bottom - existing.endY() < gap * .55f)) continue;
            if (!continuousInk(ink, width, x, top, bottom)) continue;
            return new PrintedBeamShafts.Shaft(x, x + 1, top, bottom, 1,
                    List.of(new PrintedBeamShafts.Column(x, bottom),
                            new PrintedBeamShafts.Column(x + 1, bottom)));
        }
        return null;
    }

    private static boolean continuousInk(byte[] ink, int width, int x, int top, int bottom) {
        int weak = 0;
        for (int y = top; y <= bottom; y++) {
            int a = ink[y * width + x] & 255, b = ink[y * width + x + 1] & 255;
            if (Math.max(a, b) >= 183 && (Math.min(a, b) >= 176 || ++weak > 3)) return false;
        }
        return true;
    }

    private static float noteStepGap(List<ClosedSixteenthDyads.Head> heads) {
        var gaps = new ArrayList<Float>();
        for (int i = 1; i < heads.size(); i++) {
            var a = heads.get(i);
            for (int j = 0; j < i; j++) {
                var b = heads.get(j);
                int steps = a.note().staffStep() - b.note().staffStep();
                if (Math.abs(steps) < 2) continue;
                float estimate = 2 * (b.y() - a.y()) / steps;
                if (estimate > 12 && estimate < 24) gaps.add(estimate);
            }
        }
        if (gaps.size() < 4) return 0;
        gaps.sort(Float::compare);
        return (gaps.get((gaps.size() - 1) / 2) + gaps.get(gaps.size() / 2)) * .5f;
    }
}
