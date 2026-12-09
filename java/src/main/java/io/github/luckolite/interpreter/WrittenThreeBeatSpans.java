// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;

/** Local playback spans proved by complete written lanes, without a printed meter decision. */
final class WrittenThreeBeatSpans {
    private static final float CHORD = .02f;
    private static final String FLAGGED_BASS_PREFIX = "flagged-bass-octave-rail:";
    private static final List<Integer> FLAGGED_BASS_RAIL = List.of(1, 1, 1, 1, 1);
    private static final String HELD_BASS_SUFFIX = ":paired-held-bass";

    private WrittenThreeBeatSpans() {}

    static void apply(ScorePageInterpretation score, byte[] gray, byte[] source,
            int width, int height, float[] spans) {
        if (!score.meterChanges().isEmpty() || gray == null || source == null
                || gray.length != (long) width * height
                || source.length != gray.length || spans.length != score.measures().size()) return;
        var recovered = new BitSet(spans.length);
        if (spans.length >= 2) applyCompleteRows(score, gray, source, width, height, spans, recovered);
        for (var relay : eighthRelays(score).entrySet()) {
            int bar = relay.getKey();
            if (spans[bar] != 4) continue;
            var regions = score.measures();
            var region = regions.get(bar);
            var columns = relay.getValue();
            if (columns.get(0).get(0).staffIndex() == 1) {
                int end = bar + 1;
                if (end < regions.size() && sameRow(region, regions.get(end))) end++;
                if (gray == source || !sameRow(regions.get(bar - 1), region)
                        || !literalBoundary(regions, bar - 1, end, gray, source, width, height)
                        || !literalBoundary(regions, bar, end, gray, source, width, height)) continue;
            }
            if (provesEighthRelay(columns, region, gray, width, height)
                    && (source == gray || provesEighthRelay(relay.getValue(), region, source, width, height)))
                recovered.set(bar);
        }
        applyCrossStaffTripletRows(score, spans, recovered);
        applyCounterStaffTripletSpans(score, gray, source, width, height, spans, recovered);
        for (int bar : restClosedTriplets(score).keySet())
            if (spans[bar] == 4) recovered.set(bar);
        for (int bar : crossedOctaveTripletClocks(score).keySet())
            if (spans[bar] == 4) recovered.set(bar);
        for (int bar : closedEighthBassCadences(score).keySet())
            if (spans[bar] == 4) recovered.set(bar);
        for (int bar : provedHeldChords(score).keySet())
            if (spans[bar] == 4) recovered.set(bar);
        for (int bar : provedFlaggedBassOctaves(score).keySet())
            if (spans[bar] == 4) recovered.set(bar);
        applyTerminalDottedHalf(score, gray, source, width, height, spans);
        for (int bar = recovered.nextSetBit(0); bar >= 0; bar = recovered.nextSetBit(bar + 1))
            spans[bar] = 3;
    }

    private static void applyCounterStaffTripletSpans(ScorePageInterpretation score, byte[] gray, byte[] source,
            int width, int height, float[] spans, BitSet recovered) {
        var regions = score.measures();
        var closed = RepeatedBeamedTriplets.closedCounterStaffMeasures(score);
        for (int bar = closed.nextSetBit(0); bar >= 0; bar = closed.nextSetBit(bar + 1)) {
            if (spans[bar] != 4 || recovered.get(bar)) continue;
            var region = regions.get(bar);
            boolean startsRow = bar == 0 || !sameRow(regions.get(bar - 1), region);
            boolean endsRow = bar + 1 == regions.size() || !sameRow(region, regions.get(bar + 1));
            if ((startsRow || literalBoundary(regions, bar - 1, bar + 1, gray, source, width, height))
                    && literalBoundary(regions, bar, endsRow ? bar + 1 : bar + 2, gray, source, width, height))
                recovered.set(bar);
        }
    }

    /** Three literal cross-staff triplets close on a shared pulse with their opposed lower voice. */
    private static void applyCrossStaffTripletRows(ScorePageInterpretation score, float[] spans,
            BitSet recovered) {
        if (spans.length < 2 || score.beamSource().groups().stream().noneMatch(group -> group.tupletMark() != null))
            return;
        var origins = score.beamSource().noteOrigins();
        if (origins.size() != score.notes().size()) return;
        var anchors = new java.util.HashMap<ScoreBeamSource.Anchor, ScoreNoteEvent>();
        var rows = new java.util.HashMap<Integer, List<ScoreNoteEvent>>();
        for (int i = 0; i < origins.size(); i++) {
            var note = score.notes().get(i);
            rows.computeIfAbsent(note.measureIndex(), ignored -> new ArrayList<>()).add(note);
            origins.get(i).ifPresent(anchor -> anchors.put(anchor, note));
        }
        var groups = new java.util.HashMap<Integer, List<List<ScoreNoteEvent>>>();
        for (var group : score.beamSource().groups()) {
            if (group.tupletMark() == null
                    || group.columns().stream().anyMatch(column -> column.members().size() != 1)) continue;
            var notes = group.columns().stream().map(column -> anchors.get(column.members().get(0))).toList();
            if (notes.stream().anyMatch(java.util.Objects::isNull)) continue;
            var lead = notes.get(0);
            int bar = lead.measureIndex();
            if (bar < 0 || bar >= spans.length || spans[bar] != 4 || lead.staffIndex() != 1
                    || lead.stemDirection() != 1 || notes.get(1).staffIndex() != 0 || notes.get(2).staffIndex() != 0
                    || notes.stream().anyMatch(note -> note.measureIndex() != bar || note.staffCount() != 2
                            || !note.crossStaffBeam() || note.tupletDivisor() != 3 || note.tupletNormalNotes() != 2
                            || note.beamCount() != 1 || note.augmentationDots() != 0
                            || note.leadingRestBeats() != 0 || note.followingRestBeats() != 0)) continue;
            groups.computeIfAbsent(bar, ignored -> new ArrayList<>()).add(notes);
        }
        var withRests = new BitSet();
        for (var rest : score.rests())
            if (rest.measureIndex() >= 0 && rest.measureIndex() < spans.length) withRests.set(rest.measureIndex());
        var proved = new BitSet();
        for (var entry : groups.entrySet()) {
            int bar = entry.getKey();
            var triplets = entry.getValue();
            var notes = rows.get(bar);
            if (triplets.size() != 3 || notes.size() != 12 || withRests.get(bar)) continue;
            triplets.sort(Comparator.comparingDouble(notesInGroup -> notesInGroup.get(0).positionInMeasure()));
            var first = triplets.get(0);
            var middle = triplets.get(1);
            var last = triplets.get(2);
            float start = first.get(0).positionInMeasure();
            float center = middle.get(0).positionInMeasure();
            float end = last.get(0).positionInMeasure();
            if (start > .20f || last.get(2).positionInMeasure() < .83f
                    || center - start < .20f || center - start > .45f || end - center < .20f || end - center > .45f)
                continue;
            if (triplets.stream().allMatch(triplet -> notes.stream().filter(note -> note.staffIndex() == 1
                    && note.stemDirection() == -1 && !note.crossStaffBeam() && note.tupletDivisor() == 1
                    && note.beamCount() == 1 && note.augmentationDots() == 0
                    && note.leadingRestBeats() == 0 && note.followingRestBeats() == 0
                    && Math.abs(note.positionInMeasure() - triplet.get(0).positionInMeasure()) <= CHORD).count() == 1))
                proved.set(bar);
        }
        for (int bar = proved.nextSetBit(0); bar >= 0; bar = proved.nextSetBit(bar + 1)) {
            if (!proved.get(bar + 1)) continue;
            var a = score.measures().get(bar);
            var b = score.measures().get(bar + 1);
            if (sameRow(a, b)) {
                recovered.set(bar);
                recovered.set(bar + 1);
            }
        }
    }

    private record RestClosedTriplets(List<List<ScoreNoteEvent>> groups, List<ScoreNoteEvent> bass) {}

    /** Two crossed triplets and the following upper triplet share the written bass rest's pulse. */
    static java.util.Map<ScoreNoteEvent, Double> restClosedTripletOnsets(ScorePageInterpretation score) {
        var onsets = new java.util.IdentityHashMap<ScoreNoteEvent, Double>();
        for (var row : restClosedTriplets(score).values()) {
            for (int pulse = 0; pulse < row.groups().size(); pulse++)
                for (int column = 0; column < 3; column++)
                    onsets.put(row.groups().get(pulse).get(column), pulse + column / 3d);
            for (int pulse = 0; pulse < row.bass().size(); pulse++)
                onsets.put(row.bass().get(pulse), (double) pulse);
        }
        for (var row : crossedOctaveTripletClocks(score).values()) {
            for (var note : row.opening()) onsets.put(note, 0d);
            for (int i = 0; i < row.triplet().size(); i++) onsets.put(row.triplet().get(i), 1d + (i / 2) / 3d);
            for (var note : row.closing()) onsets.put(note, 2d);
        }
        return onsets;
    }

    private record CrossedOctaveTripletClock(List<ScoreNoteEvent> opening, List<ScoreNoteEvent> triplet,
            List<ScoreNoteEvent> closing) {}

    /** A numbered crossed triplet of three octave dyads joins the two flanking quarter attacks. */
    private static java.util.Map<Integer, CrossedOctaveTripletClock> crossedOctaveTripletClocks(
            ScorePageInterpretation score) {
        var tripletRows = new java.util.HashMap<Integer, List<ScoreNoteEvent>>();
        for (var n : score.notes())
            if (n.crossStaffBeam() && n.staffCount() == 2 && n.tupletDivisor() == 3
                    && n.tupletNormalNotes() == 2 && n.beamCount() == 1)
                tripletRows.computeIfAbsent(n.measureIndex(), key -> new ArrayList<>(6)).add(n);
        var result = new java.util.HashMap<Integer, CrossedOctaveTripletClock>();
        for (var row : tripletRows.entrySet()) {
            int bar = row.getKey();
            if (bar < 0 || bar >= score.measures().size() || row.getValue().size() != 6) continue;
            var triplet = row.getValue();
            triplet.sort(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure));
            boolean dyads = true;
            for (int i = 0; i < triplet.size(); i += 2) {
                var first = triplet.get(i);
                var second = triplet.get(i + 1);
                int lane = i == 2 ? 0 : 1, direction = i == 2 ? -1 : 1;
                dyads &= first.staffIndex() == lane && second.staffIndex() == lane
                        && first.stemDirection() == direction && second.stemDirection() == direction
                        && Math.abs(first.staffStep() - second.staffStep()) == 7
                        && second.positionInMeasure() - first.positionInMeasure() <= .015f;
                if (i > 0) dyads &= first.positionInMeasure() - triplet.get(i - 1).positionInMeasure() >= .09f;
            }
            if (!dyads) continue;
            float first = triplet.get(0).positionInMeasure(), last = triplet.get(5).positionInMeasure();
            var opening = new ArrayList<ScoreNoteEvent>();
            var closing = new ArrayList<ScoreNoteEvent>();
            boolean extra = false;
            for (var other : score.notes()) {
                if (other.measureIndex() != bar || triplet.contains(other)) continue;
                if (other.positionInMeasure() < first - .085f && literal(other) == 1) opening.add(other);
                else if (other.positionInMeasure() > last + .055f && literal(other) == 1 && other.staffIndex() == 0)
                    closing.add(other);
                else extra = true;
            }
            if (extra || opening.size() < 5 || opening.size() > 6 || closing.size() != 2
                    || opening.stream().filter(n -> n.staffIndex() == 0).count() != 4
                    || opening.stream().anyMatch(n -> Math.abs(n.positionInMeasure() - opening.get(0).positionInMeasure()) > CHORD)
                    || Math.abs(closing.get(0).positionInMeasure() - closing.get(1).positionInMeasure()) > CHORD)
                continue;
            var rests = score.rests().stream().filter(rest -> rest.measureIndex() == bar).toList();
            if (rests.size() != 1) continue;
            var tail = rests.get(0);
            if (tail.staffIndex() == 1 && tail.staffCount() == 2 && tail.kind() == ScoreRestEvent.Kind.LITERAL
                    && tail.durationBeats() == 1 && Math.abs(tail.positionInMeasure() - closing.get(0).positionInMeasure()) <= .045f)
                result.put(bar, new CrossedOctaveTripletClock(opening, triplet, closing));
        }
        return result;
    }

    private static java.util.Map<Integer, RestClosedTriplets> restClosedTriplets(ScorePageInterpretation score) {
        var beam = score.beamSource();
        var origins = beam.noteOrigins();
        if (beam.groups().isEmpty() || origins.size() != score.notes().size() || score.rests().isEmpty())
            return java.util.Map.of();
        var rows = new java.util.HashMap<Integer, List<ScoreNoteEvent>>();
        var rests = new java.util.HashMap<Integer, List<ScoreRestEvent>>();
        for (var rest : score.rests())
            if (rest.measureIndex() >= 0 && rest.measureIndex() < score.measures().size())
                rests.computeIfAbsent(rest.measureIndex(), key -> new ArrayList<>()).add(rest);
        var anchors = new java.util.HashMap<ScoreBeamSource.Anchor, ScoreNoteEvent>();
        var ambiguous = new java.util.HashSet<ScoreBeamSource.Anchor>();
        for (int i = 0; i < origins.size(); i++) {
            var note = score.notes().get(i);
            if (!rests.containsKey(note.measureIndex())) continue;
            rows.computeIfAbsent(note.measureIndex(), key -> new ArrayList<>()).add(note);
            origins.get(i).ifPresent(anchor -> {
                if (anchors.putIfAbsent(anchor, note) != null) ambiguous.add(anchor);
            });
        }
        ambiguous.forEach(anchors::remove);
        var groups = new java.util.HashMap<Integer, List<List<ScoreNoteEvent>>>();
        for (var group : beam.groups()) {
            if (group.tupletMark() == null
                    || group.columns().stream().anyMatch(column -> column.members().size() != 1)) continue;
            var notes = group.columns().stream().map(column -> anchors.get(column.members().get(0))).toList();
            if (notes.stream().anyMatch(java.util.Objects::isNull)) continue;
            int bar = notes.get(0).measureIndex();
            if (notes.stream().anyMatch(note -> note.measureIndex() != bar
                    || !restClosedTripletEighth(note) || note.stemDirection() == 0
                    || note.tupletDivisor() != 3 || note.tupletNormalNotes() != 2)) continue;
            groups.computeIfAbsent(bar, key -> new ArrayList<>()).add(notes);
        }
        var result = new java.util.HashMap<Integer, RestClosedTriplets>();
        for (var entry : groups.entrySet()) {
            int bar = entry.getKey();
            var triplets = entry.getValue();
            var row = rows.get(bar);
            var marks = rests.get(bar);
            if (triplets.size() != 3 || row.size() != 11 || marks.size() != 1
                    || score.measures().get(bar).cadenceQuarterBeats() != 0) continue;
            var rest = marks.get(0);
            if (rest.staffCount() != 2 || rest.staffIndex() != 1 || rest.isFullMeasure()
                    || rest.durationBeats() != 1) continue;
            triplets.sort(Comparator.comparingDouble(group -> group.get(0).positionInMeasure()));
            var first = triplets.get(0).get(0);
            var second = triplets.get(1).get(0);
            var third = triplets.get(2).get(0);
            if (first.staffIndex() != 1 || second.staffIndex() != 1 || third.staffIndex() != 0
                    || first.stemDirection() != 1 || second.stemDirection() != 1
                    || !sharesUpperTripletStemDirection(triplets)
                    || first.positionInMeasure() > .19f || third.positionInMeasure() < .57f
                    || triplets.get(2).get(2).positionInMeasure() < .86f
                    || Math.abs(rest.positionInMeasure() - third.positionInMeasure()) > .035f) continue;
            float prior = -1;
            boolean ordered = true;
            for (var triplet : triplets) {
                for (int column = 0; column < 3; column++) {
                    var note = triplet.get(column);
                    if (column > 0 && note.staffIndex() != 0
                            || prior >= 0 && (note.positionInMeasure() - prior < .035f
                                || note.positionInMeasure() - prior > .17f)) ordered = false;
                    prior = note.positionInMeasure();
                }
            }
            if (!ordered) continue;
            var bass = row.stream().filter(note -> note.tupletDivisor() == 1)
                    .sorted(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure)).toList();
            if (bass.size() != 2 || !restClosedBassPartner(bass.get(0), first)
                    || !restClosedBassPartner(bass.get(1), second)) continue;
            result.put(bar, new RestClosedTriplets(triplets, bass));
        }
        return result;
    }

    private static boolean sharesUpperTripletStemDirection(List<List<ScoreNoteEvent>> triplets) {
        int direction = triplets.get(2).get(0).stemDirection();
        return triplets.stream().flatMap(List::stream)
                .allMatch(note -> note.staffIndex() == 1 || note.stemDirection() == direction);
    }

    private static boolean restClosedTripletEighth(ScoreNoteEvent note) {
        return note.kind() == ScoreNoteEvent.Kind.PITCHED && note.staffCount() == 2
                && note.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && note.beamCount() == 1 && note.augmentationDots() == 0
                && (note.articulations() & NoteOrnament.GRACE) == 0
                && note.leadingRestBeats() == 0
                && (note.followingRestBeats() == 0 || note.followingRestBeats() == 1);
    }

    private static boolean restClosedBassPartner(ScoreNoteEvent note, ScoreNoteEvent moving) {
        return restClosedTripletEighth(note) && note.staffIndex() == 1 && note.stemDirection() == -1
                && note.staffStep() < moving.staffStep()
                && Math.abs(note.positionInMeasure() - moving.positionInMeasure()) <= CHORD;
    }

    /** The two lower quarter rests frame three complementary pairs of printed eighth attacks. */
    static java.util.Map<ScoreNoteEvent, Double> eighthRelayOnsets(ScorePageInterpretation score) {
        var result = new java.util.IdentityHashMap<ScoreNoteEvent, Double>();
        for (var columns : eighthRelays(score).values())
            for (int i = 0; i < columns.size(); i++)
                for (var note : columns.get(i)) result.put(note, i * .5);
        return result;
    }

    private static java.util.Map<Integer, List<List<ScoreNoteEvent>>> eighthRelays(ScorePageInterpretation score) {
        var rests = new java.util.HashMap<Integer, List<ScoreRestEvent>>();
        for (var rest : score.rests())
            rests.computeIfAbsent(rest.measureIndex(), k -> new ArrayList<>()).add(rest);
        var rows = new java.util.HashMap<Integer, List<ScoreNoteEvent>>();
        for (var note : score.notes()) if (rests.containsKey(note.measureIndex()))
            rows.computeIfAbsent(note.measureIndex(), k -> new ArrayList<>()).add(note);
        var result = new java.util.HashMap<Integer, List<List<ScoreNoteEvent>>>();
        for (var entry : rows.entrySet()) {
            int bar = entry.getKey();
            var row = entry.getValue();
            if (bar <= 0 || bar >= score.measures().size() || score.measures().get(bar).cadenceQuarterBeats() != 0
                    || row.size() < 11 || row.size() > 12) continue;
            var silent = rests.get(bar);
            if (silent.stream().anyMatch(r -> r.kind() != ScoreRestEvent.Kind.LITERAL || r.staffCount() != 2))
                continue;
            boolean openingBass = silent.size() == 3 && row.size() == 12 && score.meterChanges().isEmpty();
            if (!openingBass && (silent.size() != 2
                    || silent.stream().anyMatch(r -> r.staffIndex() != 1 || r.durationBeats() != 1))) continue;
            row.sort(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure));
            var columns = eighthRelayColumns(row, openingBass);
            if (columns == null) continue;
            silent.sort(Comparator.comparingDouble(ScoreRestEvent::positionInMeasure));
            if (openingBass ? openingBassRelayRests(silent, columns)
                    : restAtRelayColumn(silent.get(0), columns.get(0), 1, 1)
                        && restAtRelayColumn(silent.get(1), columns.get(4), 1, 1))
                result.put(bar, columns);
        }
        return result;
    }

    private static boolean openingBassRelayRests(List<ScoreRestEvent> rests, List<List<ScoreNoteEvent>> columns) {
        return restAtRelayColumn(rests.get(0), columns.get(0), 0, .5f)
                && restAtRelayColumn(rests.get(1), columns.get(1), 1, .5f)
                && restAtRelayColumn(rests.get(2), columns.get(2), 1, 1);
    }

    private static boolean restAtRelayColumn(ScoreRestEvent rest, List<ScoreNoteEvent> column,
            int staff, float value) {
        return rest.staffIndex() == staff && rest.durationBeats() == value
                && Math.abs(rest.positionInMeasure() - column.get(0).positionInMeasure()) <= .055f;
    }

    private static List<List<ScoreNoteEvent>> eighthRelayColumns(List<ScoreNoteEvent> row, boolean openingBass) {
        var columns = new ArrayList<List<ScoreNoteEvent>>(6);
        for (var note : row) {
            if (note.staffCount() != 2 || note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || note.visualSize() != ScoreNoteEvent.VisualSize.FULL || note.beamCount() < 1
                    || note.beamCount() > 3 || note.unbeamedDurationBeats() != 0 || note.augmentationDots() != 0
                    || note.tupletDivisor() != 1 || note.tupletNormalNotes() != 1
                    || note.crossStaffBeam() || note.tiedFromPrevious() || note.boundaryTies() != 0
                    || (note.articulations() & NoteOrnament.GRACE) != 0
                    || !Float.isFinite(note.positionInMeasure() + note.pageY())) return null;
            if (columns.isEmpty() || note.positionInMeasure()
                    - columns.get(columns.size() - 1).get(0).positionInMeasure() > CHORD)
                columns.add(new ArrayList<>(2));
            columns.get(columns.size() - 1).add(note);
        }
        if (columns.size() != 6 || columns.get(0).get(0).positionInMeasure() > .24f
                || columns.get(5).get(0).positionInMeasure() < .82f) return null;
        if (openingBass && (columns.get(0).size() != 2
                || Math.abs(columns.get(0).get(0).staffStep() - columns.get(0).get(1).staffStep()) != 7
                || columns.get(0).get(0).clefBottomDiatonic() == columns.get(1).get(0).clefBottomDiatonic()))
            return null;
        double previous = 0;
        for (int i = 0; i < columns.size(); i++) {
            var column = columns.get(i);
            int staff = openingBass ? (i == 0 || i >= 4 ? 1 : 0) : (i / 2 == 1 ? 1 : 0);
            double x = column.get(0).positionInMeasure(), step = x - previous;
            float leading = openingBass ? (i == 1 ? .5f : 0) : (i == 2 ? 1 : 0);
            float following = openingBass ? (i == 0 ? 1.5f : 0) : (i == 3 ? 1 : 0);
            int clef = columns.get(i == 0 ? 0 : 1).get(0).clefBottomDiatonic();
            if ((i == 0 ? column.size() > 2 : column.size() != 2)
                    || openingBass && column.stream().anyMatch(n -> n.clefBottomDiatonic() != clef
                            || n.beamCount() != 1 || n.stemDirection() < 0)
                    || (i > 0 && (step < .085 || step > .28))
                    || column.stream().anyMatch(n -> n.staffIndex() != staff
                            || n.leadingRestBeats() != leading || n.followingRestBeats() != following)
                    || column.stream().noneMatch(n -> n.beamCount() == 1)) return null;
            previous = x;
        }
        return columns;
    }

    private static boolean provesEighthRelay(List<List<ScoreNoteEvent>> columns, MeasureRegion region,
            byte[] ink, int width, int height) {
        float gap = (region.bottom() - region.top()) * height / 18f;
        if (gap < 11 || gap > 27) return false;
        int[] bridges = columns.get(0).get(0).staffIndex() == 1 ? new int[] {1, 2, 4} : new int[] {0, 2, 4};
        for (int i : bridges)
            if (!singleDyadRail(columns.get(i), columns.get(i + 1), region, ink, width, height, gap)) return false;
        return true;
    }

    private static boolean singleDyadRail(List<ScoreNoteEvent> a, List<ScoreNoteEvent> b, MeasureRegion region,
            byte[] ink, int width, int height, float gap) {
        var aStem = a.stream().filter(n -> n.stemDirection() != 0).findFirst().orElse(null);
        var bStem = b.stream().filter(n -> n.stemDirection() != 0).findFirst().orElse(null);
        if (aStem == null || bStem == null || aStem.stemDirection() != bStem.stemDirection()) return false;
        int direction = aStem.stemDirection();
        if (a.stream().anyMatch(n -> n.stemDirection() == -direction)
                || b.stream().anyMatch(n -> n.stemDirection() == -direction)) return false;
        var left = a.stream().min(Comparator.comparingDouble(n -> direction * n.pageY())).orElseThrow();
        var right = b.stream().min(Comparator.comparingDouble(n -> direction * n.pageY())).orElseThrow();
        float span = (region.right() - region.left()) * width;
        int x0 = Math.round(region.left() * width + left.positionInMeasure() * span + direction * gap * .52f);
        int x1 = Math.round(region.left() * width + right.positionInMeasure() * span + direction * gap * .52f);
        int y0 = Math.round(left.pageY() * height), y1 = Math.round(right.pageY() * height);
        int reach = Math.round(gap * 4.45f), floor = Math.round(gap * 1.10f);
        int flank = Math.round(gap * .58f), maxSlope = Math.round((x1 - x0) * .39f);
        int clearance = Math.round(gap * 1.4f);
        if (x0 < flank || x1 >= width - flank || x1 - x0 < gap * 1.5f || x1 - x0 > gap * 3.8f
                || Math.min(y0, y1) < reach + clearance || Math.max(y0, y1) + reach + clearance >= height) return false;
        for (int length = floor; length <= reach; length++) {
            int y = y0 - direction * length;
            for (int delta = -maxSlope; delta <= maxSlope; delta++) {
                int second = (y1 - y - delta) * direction;
                if (second < floor || second > reach
                        || !singleRailCore(ink, width, x0, x1, y, delta, gap, flank)
                        || !dyadShaft(ink, width, x0, y0, y, gap)
                        || !dyadShaft(ink, width, x1, y1, y + delta, gap)) continue;
                return true;
            }
        }
        return false;
    }

    private static boolean singleRailCore(byte[] ink, int width, int x0, int x1, int y, int delta,
            float gap, int flank) {
        int pad = Math.round(gap * .25f), step = Math.max(3, Math.round(gap * .15f));
        int depth = Math.max(2, Math.round(gap * .10f)), misses = 0, count = 0;
        for (int x = x0 + pad; x <= x1 - pad; x += step) {
            int row = y + Math.round(delta * (x - x0) / (float) (x1 - x0));
            int core = Math.max(ink[(row - depth) * width + x] & 255, ink[(row + depth) * width + x] & 255);
            int side = Math.min(ink[(row - flank) * width + x] & 255, ink[(row + flank) * width + x] & 255);
            if (core >= 158 || side - core < 16) misses++;
            count++;
        }
        if (count < 6 || misses > count * .22f) return false;
        int secondNear = Math.round(gap * .64f), secondFar = Math.round(gap * 1.18f);
        for (int side : new int[] {-1, 1}) {
            for (int shift = secondNear; shift <= secondFar; shift += 2) {
                int offset = side * shift, parallel = 0;
                for (int x = x0 + pad; x <= x1 - pad; x += step) {
                    int row = y + offset + Math.round(delta * (x - x0) / (float) (x1 - x0));
                    if ((ink[(row - depth) * width + x] & 255) < 156
                            && (ink[(row + depth) * width + x] & 255) < 156) parallel++;
                }
                if (parallel >= count * .78) return false;
            }
        }
        return true;
    }

    private static boolean dyadShaft(byte[] ink, int width, int axis, int head, int beam, float gap) {
        int margin = Math.round(gap * .16f), flank = Math.round(gap * .21f);
        int from = Math.min(head, beam) + margin, to = Math.max(head, beam) - margin;
        for (int x = axis - margin; x <= axis + margin; x++) {
            int hit = 0;
            for (int y = from; y <= to; y++) {
                int at = y * width + x, tone = ink[at] & 255;
                if (tone < 190 && Math.max(ink[at - flank] & 255, ink[at + flank] & 255) - tone >= 12) hit++;
            }
            if (hit >= (to - from + 1) * .38f) return true;
        }
        return false;
    }

    private record RestLedEighthRun(List<List<ScoreNoteEvent>> columns,
            ScoreNoteEvent firstHalf, ScoreNoteEvent secondHalf, OpposedBassCadence opposed) {}

    /** Opposed quarter and half voices can have displaced or coincident decoded coordinates. */
    private record OpposedBassCadence(ScoreNoteEvent quarter, ScoreNoteEvent upperHalf,
            ScoreNoteEvent lowerHalf, ScoreNoteEvent closing, boolean coincident) {}

    /** Keep the two displaced hollow heads on the same beat underneath the second upper attack. */
    static java.util.Map<ScoreNoteEvent, Double> restLedEighthBassOnsets(ScorePageInterpretation score) {
        var openingRests = new java.util.HashMap<Integer, List<ScoreRestEvent>>();
        for (var rest : score.rests())
            openingRests.computeIfAbsent(rest.measureIndex(), k -> new ArrayList<>()).add(rest);
        var rows = new java.util.HashMap<Integer, List<ScoreNoteEvent>>();
        for (var note : score.notes()) {
            var rests = openingRests.get(note.measureIndex());
            if (rests != null && rests.size() == 1 && rests.get(0).staffIndex() == 0
                    && rests.get(0).durationBeats() == .5f)
                rows.computeIfAbsent(note.measureIndex(), k -> new ArrayList<>()).add(note);
        }
        var onsets = new java.util.IdentityHashMap<ScoreNoteEvent, Double>();
        var printedUpper = RestLedEighthChords.opposedBassProof(score);
        for (var row : rows.entrySet()) {
            var restLed = restLedEighthRun(row.getValue(), openingRests.get(row.getKey()), printedUpper);
            if (restLed == null) continue;
            onsets.put(restLed.firstHalf(), 1.0);
            onsets.put(restLed.secondHalf(), 1.0);
            var bass = lane(row.getValue(), 1);
            if (bass.size() != 6) continue;
            if (restLed.opposed() != null) {
                onsets.put(bass.get(0), 0.0);
                onsets.put(bass.get(1), 0.0);
                onsets.put(restLed.opposed().quarter(), 1.0);
                onsets.put(restLed.opposed().closing(), 2.0);
                continue;
            }
            if (hasDisplacedBassQuarter(bass, restLed.columns())) {
                onsets.put(bass.get(0), 0.0);
                onsets.put(bass.get(1), 0.0);
                onsets.put(bass.get(2), 1.0);
                onsets.put(bass.get(5), 2.0);
                continue;
            }
            var unison = bass.get(4);
            var closing = bass.get(5);
            float closingUpper = restLed.columns().get(3).get(0).positionInMeasure();
            if (literal(unison) == 1 && literal(closing) == 1
                    && unison.stemDirection() > 0 && closing.stemDirection() > 0
                    && unison.staffStep() == restLed.secondHalf().staffStep()
                    && unison.positionInMeasure() - restLed.secondHalf().positionInMeasure() <= .09f
                    && Math.abs(closing.positionInMeasure() - closingUpper) <= CHORD) {
                onsets.put(unison, 1.0);
                onsets.put(closing, 2.0);
            }
        }
        for (var cadence : provedFlaggedBassOctaves(score).values()) {
            for (int column = 0; column < cadence.upper().size(); column++)
                for (int owner : cadence.upper().get(column)) onsets.put(score.notes().get(owner), column * .5);
            for (int i = 0; i < cadence.bass().size(); i++)
                onsets.put(score.notes().get(cadence.bass().get(i)), i < 3 ? 0.0 : 2.0);
        }
        for (var chord : provedHeldChords(score).values()) {
            for (var note : chord.opening()) onsets.put(note, 0.0);
            for (var note : chord.halves()) onsets.put(note, 1.0);
        }
        for (var entry : closedEighthBassCadences(score).entrySet()) {
            var cadence = entry.getValue();
            var bass = lane(score.notes().stream().filter(n -> n.measureIndex() == entry.getKey()).toList(), 1);
            onsets.put(bass.get(0), 0.0);
            onsets.put(bass.get(1), 0.0);
            onsets.put(cadence.quarter(), 1.0);
            onsets.put(cadence.upperHalf(), 1.0);
            onsets.put(cadence.lowerHalf(), 1.0);
            onsets.put(cadence.closing(), 2.0);
        }
        return onsets;
    }

    private static java.util.Map<Integer, OpposedBassCadence> closedEighthBassCadences(ScorePageInterpretation score) {
        var groups = score.beamSource();
        if (groups.groups().stream().noneMatch(g -> RestLedEighthChords.closedRail(g)
                && RestLedEighthChords.hasOpposedBassProof(g))) return java.util.Map.of();
        var result = new java.util.HashMap<Integer, OpposedBassCadence>();
        for (var group : groups.resolve().groups()) {
            if (!RestLedEighthChords.hasOpposedBassProof(group.source())) continue;
            var columns = RestLedEighthChords.closedRailColumns(score, group);
            if (columns.isEmpty()) continue;
            int bar = columns.get(0).get(0).measureIndex();
            var cadence = closedEighthBassCadence(score.notes().stream()
                    .filter(n -> n.measureIndex() == bar).toList(), columns);
            if (cadence != null) result.put(bar, cadence);
        }
        return result;
    }

    private static OpposedBassCadence closedEighthBassCadence(List<ScoreNoteEvent> row,
            List<List<ScoreNoteEvent>> columns) {
        var bass = lane(row, 1);
        if (bass.size() != 6 || row.size() != 18) return null;
        var first = bass.get(0);
        var octave = bass.get(1);
        float opening = columns.get(0).get(0).positionInMeasure();
        if (literal(first) != 1 || literal(octave) != 1
                || Math.abs(first.staffStep() - octave.staffStep()) != 7
                || Math.abs(first.positionInMeasure() - opening) > CHORD
                || Math.abs(first.positionInMeasure() - octave.positionInMeasure()) > CHORD) return null;
        var cadence = opposedBassCadence(bass, columns, 4, .026f);
        if (cadence == null) return null;
        float beat = columns.get(2).get(0).positionInMeasure();
        return Math.abs(cadence.quarter().positionInMeasure() - beat) <= .09f
                && Math.abs(cadence.upperHalf().positionInMeasure() - beat) <= .045f
                && Math.abs(cadence.lowerHalf().positionInMeasure() - beat) <= .045f ? cadence : null;
    }

    private static RestLedEighthRun restLedEighthRun(List<ScoreNoteEvent> row, List<ScoreRestEvent> rests,
            java.util.Map<ScoreNoteEvent, Double> printedUpper) {
        if (rests.size() != 1) return null;
        var rest = rests.get(0);
        if (rest.staffIndex() != 0 || rest.staffCount() != 2 || rest.kind() != ScoreRestEvent.Kind.LITERAL
                || rest.durationBeats() != .5f || rest.positionInMeasure() > .18f) return null;

        var upper = lane(row, 0);
        var bass = lane(row, 1);
        if (upper.size() != 10 || bass.size() < 4 || bass.size() > 6) return null;
        var columns = new ArrayList<List<ScoreNoteEvent>>(5);
        float previous = rest.positionInMeasure();
        for (int i = 0; i < upper.size(); i += 2) {
            var first = upper.get(i);
            var second = upper.get(i + 1);
            float x = first.positionInMeasure(), step = x - previous;
            float leading = i == 0 ? .5f : 0;
            if (step < .10f || step > .25f || second.positionInMeasure() - x > CHORD
                    || Math.abs(first.staffStep() - second.staffStep()) < 3
                    || !upperEighth(first, leading) || !upperEighth(second, leading)) return null;
            columns.add(List.of(first, second));
            previous = x;
        }
        var opposed = upper.stream().allMatch(printedUpper::containsKey) ? opposedBassCadence(bass, columns, 3, CHORD) : null;
        if (previous < (opposed == null ? .86f : .845f)) return null;

        var opening = bass.get(0);
        var octave = bass.get(1);
        if (literal(opening) != 1 || literal(octave) != 1
                || Math.abs(opening.staffStep() - octave.staffStep()) != 7
                || Math.abs(opening.positionInMeasure() - rest.positionInMeasure()) > .055f
                || octave.positionInMeasure() - opening.positionInMeasure() > CHORD) return null;
        int firstSustain = hasDisplacedBassQuarter(bass, columns) ? 3 : 2;
        var firstHalf = opposed == null ? bass.get(firstSustain) : opposed.upperHalf();
        var secondHalf = opposed == null ? bass.get(firstSustain + 1) : opposed.lowerHalf();
        float secondAttack = upper.get(2).positionInMeasure();
        if (literal(firstHalf) != 2 || literal(secondHalf) != 2
                || firstHalf.positionInMeasure() < secondAttack - .075f
                || secondHalf.positionInMeasure() > secondAttack + .075f
                || Math.abs(firstHalf.staffStep() - secondHalf.staffStep()) > 2) return null;

        return new RestLedEighthRun(columns, firstHalf, secondHalf, opposed);
    }

    private static OpposedBassCadence opposedBassCadence(List<ScoreNoteEvent> bass,
            List<List<ScoreNoteEvent>> upper, int closingColumn, float halfAlignment) {
        if (bass.size() != 6) return null;
        var first = bass.get(2);
        var second = bass.get(3);
        var quarter = literal(first) == 1 ? first : second;
        var anotherHalf = quarter == first ? second : first;
        var third = bass.get(4);
        var upperHalf = anotherHalf.staffStep() > third.staffStep() ? anotherHalf : third;
        var lowerHalf = upperHalf == anotherHalf ? third : anotherHalf;
        var closing = bass.get(5);
        boolean coincident = Math.abs(quarter.positionInMeasure() - upperHalf.positionInMeasure()) <= .004f
                && Math.abs(quarter.pageY() - upperHalf.pageY()) <= .001f;
        if (literal(quarter) != 1 || literal(upperHalf) != 2 || literal(lowerHalf) != 2 || literal(closing) != 1
                || quarter.stemDirection() != 1 || lowerHalf.stemDirection() != -1 || closing.stemDirection() < 0
                || quarter.staffStep() != upperHalf.staffStep() || upperHalf.staffStep() - lowerHalf.staffStep() != 2
                || Math.abs(closing.positionInMeasure() - upper.get(closingColumn).get(0).positionInMeasure()) > CHORD)
            return null;
        if (coincident) {
            if (upperHalf.stemDirection() > 0 || lowerHalf.positionInMeasure() - upperHalf.positionInMeasure() > .05f)
                return null;
        } else if (upperHalf.stemDirection() > 0
                || Math.min(lowerHalf.positionInMeasure(), upperHalf.positionInMeasure()) - quarter.positionInMeasure() < .025f
                || Math.abs(upperHalf.positionInMeasure() - lowerHalf.positionInMeasure()) > halfAlignment) return null;
        return new OpposedBassCadence(quarter, upperHalf, lowerHalf, closing, coincident);
    }

    /** The onset of a separate quarter precedes the displaced written half-chord heads on the page. */
    private static boolean hasDisplacedBassQuarter(List<ScoreNoteEvent> bass, List<List<ScoreNoteEvent>> upper) {
        if (bass.size() != 6) return false;
        var moving = bass.get(2);
        var firstHalf = bass.get(3);
        var secondHalf = bass.get(4);
        var close = bass.get(5);
        if (literal(moving) != 1 || moving.stemDirection() != 1 || literal(close) != 1 || close.stemDirection() != 1
                || firstHalf.stemDirection() != -1 || secondHalf.stemDirection() != -1
                || literal(firstHalf) != 2 || literal(secondHalf) != 2
                || Math.abs(firstHalf.positionInMeasure() - secondHalf.positionInMeasure()) > CHORD
                || moving.staffStep() != Math.max(firstHalf.staffStep(), secondHalf.staffStep())
                || Math.abs(firstHalf.staffStep() - secondHalf.staffStep()) != 2
                || Math.abs(close.positionInMeasure() - upper.get(3).get(0).positionInMeasure()) > CHORD) return false;
        return true;
    }

    /** An opening eighth rest and a single run can close the upper lane above a quarter and a half. */
    private static boolean provesRestLedEighthRun(List<ScoreNoteEvent> row, MeasureRegion region,
            List<ScoreRestEvent> rests, ScorePageInterpretation score, byte[] gray, byte[] source, int width,
            int height, boolean terminal, java.util.Map<ScoreNoteEvent, Double> printedUpper) {
        var run = restLedEighthRun(row, rests, printedUpper);
        if (run == null || region.cadenceQuarterBeats() != 0) return false;
        var firstHalf = run.firstHalf();
        var secondHalf = run.secondHalf();
        var columns = run.columns();
        float gap = (region.bottom() - region.top()) * height / 18f;
        if (gap < 11 || gap > 27) return false;
        if (run.opposed() != null)
            return gray != source && provesOpposedBassCadence(run.opposed(), region, gray, source, width, height, gap)
                    && provesOpposedBassCadence(run.opposed(), region, source, gray, width, height, gap);
        if (terminal) return false;
        if (hasDisplacedBassQuarter(lane(row, 1), columns)) {
            var upperHalf = firstHalf.staffStep() > secondHalf.staffStep() ? firstHalf : secondHalf;
            var lowerHalf = upperHalf == firstHalf ? secondHalf : firstHalf;
            float halfX = (region.left() + (region.right() - region.left()) * lowerHalf.positionInMeasure()) * width;
            if (!pairedBassHollow(upperHalf, region, gray, width, height, gap)
                    || !pairedBassHollow(upperHalf, region, source, width, height, gap)
                    || !RestLedEighthChords.openBassHalfRim(gray, width, height, Math.round(halfX),
                            Math.round(lowerHalf.pageY() * height), gap)
                    || !RestLedEighthChords.openBassHalfRim(source, width, height, Math.round(halfX),
                            Math.round(lowerHalf.pageY() * height), gap))
                return false;
            var printedOnsets = RestLedEighthChords.onsets(score);
            return columns.stream().flatMap(List::stream).allMatch(printedOnsets::containsKey);
        } else if (!pairedBassHollow(firstHalf, region, gray, width, height, gap)
                || !pairedBassHollow(firstHalf, region, source, width, height, gap)
                || !pairedBassHollow(secondHalf, region, source, width, height, gap)) return false;
        for (int i = 1; i < columns.size(); i++) {
            if (!singleDyadRail(columns.get(i - 1), columns.get(i), region, gray, width, height, gap)
                    || source != gray
                    && !singleDyadRail(columns.get(i - 1), columns.get(i), region, source, width, height, gap))
                return false;
        }
        return true;
    }

    private record FlaggedBassOctave(List<List<Integer>> upper, List<Integer> bass,
            ScoreRestEvent eighth, ScoreRestEvent quarter) {}

    /** A beamed treble lane can close with an independently flagged bass chord and two literal rests. */
    static ScorePageInterpretation captureFlaggedBassOctaves(ScorePageInterpretation score,
            byte[] gray, byte[] raw, int width, int height, int page) {
        if (gray == raw || !score.meterChanges().isEmpty()) return score;
        var beams = score.beamSource();
        var notes = score.notes();
        var measures = score.measures();
        for (var entry : flaggedBassOctaves(score).entrySet()) {
            int bar = entry.getKey();
            if (bar == 0 || !sameRow(measures.get(bar - 1), measures.get(bar))) continue;
            int end = bar + 1;
            if (end < measures.size() && sameRow(measures.get(bar), measures.get(end))) end++;
            var cadence = entry.getValue();
            if (!literalBoundary(measures, bar - 1, end, gray, raw, width, height)
                    || !literalBoundary(measures, bar, end, gray, raw, width, height)
                    || !provesFlaggedBassOctave(cadence, notes, measures.get(bar), gray, raw, width, height))
                continue;
            var columns = cadence.upper().stream().map(c -> new ScoreBeamSource.Column(c.stream()
                    .map(i -> new ScoreBeamSource.Anchor(page, i)).toList())).toList();
            var group = new ScoreBeamSource.Group(FLAGGED_BASS_PREFIX + page + ":" + cadence.upper().get(0).get(0),
                    columns, FLAGGED_BASS_RAIL, List.of());
            var capture = ScoreBeamSource.capture(page, notes.size(), List.of(group), List.of());
            var direct = PrintedBeamSource.supplement(beams, capture, page);
            beams = direct == beams ? RestLedEighthChords.replaceFragments(beams, capture, cadence.upper(), page) : direct;
        }
        return beams == score.beamSource() ? score : score.withBeamSource(beams);
    }

    private static java.util.Map<Integer, FlaggedBassOctave> flaggedBassOctaves(ScorePageInterpretation score) {
        var rests = new java.util.HashMap<Integer, List<ScoreRestEvent>>();
        for (var rest : score.rests())
            rests.computeIfAbsent(rest.measureIndex(), unused -> new ArrayList<>(2)).add(rest);
        var result = new java.util.HashMap<Integer, FlaggedBassOctave>();
        for (var entry : rests.entrySet()) {
            var row = entry.getValue();
            int bar = entry.getKey();
            if (bar < 0 || bar >= score.measures().size() || row.size() != 2
                    || score.measures().get(bar).cadenceQuarterBeats() != 0
                    || row.stream().anyMatch(r -> r.kind() != ScoreRestEvent.Kind.LITERAL
                            || r.staffIndex() != 1 || r.staffCount() != 2)) continue;
            row.sort(Comparator.comparingDouble(ScoreRestEvent::positionInMeasure));
            if (row.get(0).durationBeats() != .5 || row.get(1).durationBeats() != 1) continue;
            var upper = new ArrayList<Integer>(12);
            var bass = new ArrayList<Integer>(5);
            var notes = score.notes();
            for (int i = 0; i < notes.size(); i++) {
                var n = notes.get(i);
                if (n.measureIndex() != bar) continue;
                if (n.staffIndex() == 0) upper.add(i);
                else if (n.staffIndex() == 1) bass.add(i);
            }
            if (upper.size() != 12 || bass.size() != 5) continue;
            upper.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
            bass.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
            var columns = upwardEighthColumns(notes, upper);
            if (columns.isEmpty()) continue;
            if (Math.abs(notes.get(upper.get(2)).positionInMeasure() - row.get(0).positionInMeasure()) > CHORD
                    || Math.abs(notes.get(upper.get(4)).positionInMeasure() - row.get(1).positionInMeasure()) > CHORD
                    || !alternatingBassOctave(notes, bass, notes.get(upper.get(0)).positionInMeasure(),
                            notes.get(upper.get(8)).positionInMeasure())) continue;
            result.put(bar, new FlaggedBassOctave(columns, bass, row.get(0), row.get(1)));
        }
        return result;
    }

    private static List<List<Integer>> upwardEighthColumns(List<ScoreNoteEvent> notes, List<Integer> upper) {
        float previous = 0;
        var columns = new ArrayList<List<Integer>>(6);
        for (int i = 0; i < upper.size(); i += 2) {
            int ai = upper.get(i), bi = upper.get(i + 1);
            var a = notes.get(ai);
            var b = notes.get(bi);
            float x = a.positionInMeasure();
            int interval = Math.abs(a.staffStep() - b.staffStep());
            if (x - previous < (i == 0 ? .04f : .09f) || x - previous > (i == 0 ? .21f : .24f)
                    || b.positionInMeasure() - x > .02f || interval < 3 || interval > 7
                    || a.stemDirection() < 0 || b.stemDirection() < 0
                    || a.stemDirection() == 0 && b.stemDirection() == 0
                    || !flaggedOctaveEighth(a) || !flaggedOctaveEighth(b) || a.tiedFromPrevious() || b.tiedFromPrevious()
                    || a.followingRestBeats() != 0 || b.followingRestBeats() != 0) return List.of();
            columns.add(ai < bi ? List.of(ai, bi) : List.of(bi, ai));
            previous = x;
        }
        return previous >= .86f && previous <= .98f ? columns : List.of();
    }

    private static boolean flaggedOctaveEighth(ScoreNoteEvent n) {
        return n.staffCount() == 2 && n.kind() == ScoreNoteEvent.Kind.PITCHED
                && n.visualSize() == ScoreNoteEvent.VisualSize.FULL && n.beamCount() == 1
                && n.unbeamedDurationBeats() == 0 && n.augmentationDots() == 0 && !n.crossStaffBeam()
                && n.tupletDivisor() == 1 && n.tupletNormalNotes() == 1 && n.leadingRestBeats() == 0
                && n.boundaryTies() == 0 && !ScoreNoteTiming.grace(n)
                && NoteOrnament.tremoloBeams(n.articulations()) == 0;
    }

    private static boolean alternatingBassOctave(List<ScoreNoteEvent> notes, List<Integer> bass,
            float opening, float closing) {
        for (int i = 0; i < 3; i++) {
            var n = notes.get(bass.get(i));
            if (!flaggedOctaveEighth(n) || n.stemDirection() != -1 || !n.tiedFromPrevious()
                    || Math.abs(n.positionInMeasure() - opening) > CHORD) return false;
        }
        var a = notes.get(bass.get(3));
        var b = notes.get(bass.get(4));
        return literal(a) == 1 && literal(b) == 1 && a.staffCount() == 2 && b.staffCount() == 2
                && a.stemDirection() == 1 && b.stemDirection() == 1
                && Math.abs(a.staffStep() - b.staffStep()) == 7
                && Math.abs(a.positionInMeasure() - closing) <= CHORD
                && Math.abs(b.positionInMeasure() - a.positionInMeasure()) <= CHORD;
    }

    private static boolean provesFlaggedBassOctave(FlaggedBassOctave cadence, List<ScoreNoteEvent> notes,
            MeasureRegion region, byte[] gray, byte[] raw, int width, int height) {
        var columns = cadence.upper().stream().map(c -> c.stream().map(notes::get).toList()).toList();
        float gap = RestLedEighthChords.closedRailGap(columns, height);
        if (!(gap >= 11 && gap <= 27)) return false;
        var opening = cadence.bass().subList(0, 3).stream().map(notes::get)
                .sorted(Comparator.comparingInt(ScoreNoteEvent::staffStep)).toList();
        var low = opening.get(0);
        var middle = opening.get(1);
        var upper = opening.get(2);
        if (!OmrScoreInterpreter.openingBassFlagAt(gray, raw, width, height, bassX(middle, region, width),
                low.pageY() * height, middle.pageY() * height, upper.pageY() * height, gap)) return false;
        float eighthX = (region.left() + (region.right() - region.left()) * cadence.eighth().positionInMeasure()) * width;
        if (!RestLedEighthChords.shiftedRestInk(raw, gray, width, height,
                eighthX, cadence.eighth().pageY() * height, gap)) return false;
        var closing = cadence.bass().subList(3, 5).stream().map(notes::get).toList();
        float x = (region.left() + (region.right() - region.left()) * cadence.quarter().positionInMeasure()) * width;
        float bottom = closing.get(0).pageY() * height + closing.get(0).staffStep() * gap * .5f;
        if (!pairedQuarterRest(gray, raw, width, height, x, bottom, cadence.quarter(), gap)) return false;
        for (var ink : new byte[][] {gray, raw}) {
            if (!PrintedCadenceDurations.quarterShaft(ink, width, height,
                    region.left() * width, (region.right() - region.left()) * width, gap, 1, closing)) return false;
            for (int i = 1; i < columns.size(); i++)
                if (!singleDyadRail(columns.get(i - 1), columns.get(i), region, ink, width, height, gap))
                    return false;
        }
        return true;
    }

    private static boolean pairedQuarterRest(byte[] gray, byte[] raw, int width, int height,
            float x, float bottom, ScoreRestEvent rest, float gap) {
        var rules = PrintedDirectionStaff.printedRules(gray, width, height, x, bottom, gap);
        if (rules == null || !PrintedQuarterRestBoundary.owns(gray, width, height, x,
                rules[0] - 4 * rules[1], rules[0], rules[1])) return false;
        int left = Math.round(x - .58f * gap), right = Math.round(x + .58f * gap);
        float first = (rest.pageY() - rest.pageHeight() * .5f) * height;
        float length = rest.pageHeight() * height;
        if (left < 0 || right >= width || first < 0 || first + length >= height) return false;
        for (int band = 0; band < 3; band++) {
            int seen = 0, matched = 0;
            for (int y = Math.round(first + band * length / 3);
                    y < Math.round(first + (band + 1) * length / 3); y++) {
                int rule = Math.round((rules[0] - y) / rules[1]);
                if (rule >= 0 && rule <= 4 && Math.abs(y - (rules[0] - rule * rules[1])) <= rules[1] * .13f)
                    continue;
                seen++;
                for (int col = left; col <= right; col++) {
                    int at = y * width + col;
                    if ((raw[at] & 255) >= 177 || (gray[at] & 255) >= 177) continue;
                    matched++;
                    break;
                }
            }
            if (seen < 4 || matched < seen * .65f) return false;
        }
        return true;
    }

    private static java.util.Map<Integer, FlaggedBassOctave> provedFlaggedBassOctaves(ScorePageInterpretation score) {
        var source = score.beamSource();
        if (source.groups().stream().noneMatch(g -> g.id().startsWith(FLAGGED_BASS_PREFIX)))
            return java.util.Map.of();
        var candidates = flaggedBassOctaves(score);
        var result = new java.util.HashMap<Integer, FlaggedBassOctave>();
        for (var group : source.resolve().groups()) {
            var g = group.source();
            if (!g.id().startsWith(FLAGGED_BASS_PREFIX) || !g.bridges().equals(FLAGGED_BASS_RAIL)
                    || g.tupletMark() != null || !g.hooks().isEmpty()
                    || group.columns().stream().anyMatch(c -> !c.usable() || c.owners().size() != 2)) continue;
            int first = group.columns().get(0).owners().get(0);
            int bar = score.notes().get(first).measureIndex();
            var cadence = candidates.get(bar);
            if (cadence != null && cadence.upper().equals(group.columns().stream()
                    .map(column -> column.owners().stream().sorted().toList()).toList())) result.put(bar, cadence);
        }
        return result;
    }

    private record HeldBassChord(List<ScoreNoteEvent> opening, List<ScoreNoteEvent> halves) {}

    private static HeldBassChord restLedHeldChord(List<ScoreNoteEvent> row, RestLedEighthRun run) {
        if (run == null) return null;
        var bass = lane(row, 1);
        if (bass.size() != 5 || bass.get(0).stemDirection() != 1 || bass.get(1).stemDirection() != 1)
            return null;
        var held = bass.subList(2, 5).stream().sorted(Comparator.comparingInt(ScoreNoteEvent::staffStep)).toList();
        float x = run.columns().get(1).get(0).positionInMeasure();
        if (held.get(1).staffStep() - held.get(0).staffStep() != 1
                || held.get(2).staffStep() - held.get(1).staffStep() < 3
                || held.get(2).staffStep() - held.get(1).staffStep() > 5
                || held.stream().anyMatch(n -> literal(n) != 2 || n.stemDirection() != -1
                        || n.kind() != ScoreNoteEvent.Kind.PITCHED || n.visualSize() != ScoreNoteEvent.VisualSize.FULL
                        || n.leadingRestBeats() != 0 || n.followingRestBeats() != 0 || n.tiedFromPrevious()
                        || n.crossStaffBeam() || n.tupletDivisor() != 1 || n.tupletNormalNotes() != 1
                        || Math.abs(n.positionInMeasure() - x) > .045f)) return null;
        return new HeldBassChord(bass.subList(0, 2), held);
    }

    private static java.util.Map<Integer, HeldBassChord> provedHeldChords(ScorePageInterpretation score) {
        if (score.beamSource().groups().stream().noneMatch(WrittenThreeBeatSpans::heldBassProof))
            return java.util.Map.of();
        var chords = new java.util.HashMap<Integer, HeldBassChord>();
        for (var entry : heldBassCandidates(score, RestLedEighthChords.onsets(score), true).entrySet())
            chords.put(entry.getKey(), entry.getValue().chord());
        return chords;
    }

    private record HeldBassCandidate(String group, HeldBassChord chord) {}

    private static java.util.Map<Integer, HeldBassCandidate> heldBassCandidates(ScorePageInterpretation score,
            java.util.Map<ScoreNoteEvent, Double> upper, boolean proved) {
        if (upper.isEmpty()) return java.util.Map.of();
        var result = new java.util.HashMap<Integer, HeldBassCandidate>();
        for (var group : score.beamSource().resolve().groups()) {
            var source = group.source();
            if (!RestLedEighthChords.restLedRail(source) || heldBassProof(source) != proved
                    || RestLedEighthChords.hasOpposedBassProof(source)
                    || group.columns().stream().anyMatch(c -> !c.usable() || c.owners().size() != 2)) continue;
            var bar = score.notes().get(group.columns().get(0).owners().get(0)).measureIndex();
            if (bar < 0 || bar >= score.measures().size()) continue;
            if (group.columns().stream().flatMap(c -> c.owners().stream())
                    .map(score.notes()::get).anyMatch(n -> n.measureIndex() != bar || !upper.containsKey(n)))
                continue;
            var row = score.notes().stream().filter(n -> n.measureIndex() == bar).toList();
            if (row.size() != 15) continue;
            var rests = score.rests().stream().filter(rest -> rest.measureIndex() == bar).toList();
            var chord = restLedHeldChord(row, restLedEighthRun(row, rests, upper));
            if (chord != null) result.put(bar, new HeldBassCandidate(source.id(), chord));
        }
        return result;
    }

    private static boolean heldBassProof(ScoreBeamSource.Group group) {
        return group.id().endsWith(HELD_BASS_SUFFIX);
    }

    private static ScorePageInterpretation captureHeldBassChord(ScorePageInterpretation score,
            java.util.Map<ScoreNoteEvent, Double> upper, byte[] gray, byte[] raw, int width, int height) {
        if (!score.meterChanges().isEmpty()) return score;
        var bars = score.measures();
        var proved = new java.util.HashSet<String>();
        for (var entry : heldBassCandidates(score, upper, false).entrySet()) {
            int bar = entry.getKey();
            var region = bars.get(bar);
            float gap = (region.bottom() - region.top()) * height / 18f;
            if (gap < 11 || gap > 27 || region.cadenceQuarterBeats() != 0) continue;
            boolean startsRow = bar == 0 || !sameRow(bars.get(bar - 1), region);
            int end = bar + 1;
            if (end < bars.size() && sameRow(region, bars.get(end))) end++;
            if (!startsRow && !literalBoundary(bars, bar - 1, end, gray, raw, width, height)
                    || !literalBoundary(bars, bar, end, gray, raw, width, height)) continue;
            var chord = entry.getValue().chord();
            var original = heldBassShaft(chord, region, raw, width, height, gap);
            var prepared = heldBassShaft(chord, region, gray, width, height, gap);
            if (original != null && prepared != null && Math.abs(original.x() - prepared.x()) <= gap * .14f
                    && Math.abs(original.endY() - prepared.endY()) <= gap * .25f)
                proved.add(entry.getValue().group());
        }
        if (proved.isEmpty()) return score;
        var current = score.beamSource();
        var groups = current.groups().stream().map(g -> proved.contains(g.id()) ? new ScoreBeamSource.Group(
                g.id() + HELD_BASS_SUFFIX, g.columns(), g.bridges(), g.hooks(), g.tupletMark()) : g).toList();
        return score.withBeamSource(new ScoreBeamSource(groups, current.detachedColumns(), current.noteOrigins()));
    }

    private static PairedTremoloInk.Stem heldBassShaft(HeldBassChord chord, MeasureRegion region,
            byte[] ink, int width, int height, float gap) {
        var low = chord.halves().get(0);
        var middle = chord.halves().get(1);
        var high = chord.halves().get(2);
        float middleY = middle.pageY() * height, highY = high.pageY() * height;
        float lowY = low.pageY() * height;
        float middleX = bassX(middle, region, width), highX = bassX(high, region, width);
        if (lowY - middleY < gap * .30f || lowY - middleY > gap * .70f
                || middleY - highY < gap * 1.25f || middleY - highY > gap * 2.7f) return null;
        var stem = PairedTremoloInk.stem(ink, width, height, middleX, middleY, gap, -1, 195);
        var upper = PairedTremoloInk.stem(ink, width, height, highX, highY, gap, -1, 195);
        if (stem == null || upper == null || Math.abs(stem.x() - upper.x()) > gap * .13f
                || Math.abs(stem.endY() - upper.endY()) > gap * .24f
                || stem.endY() - lowY < gap * 2.3f || stem.endY() - lowY > gap * 4.45f
                || !PrintedCadenceDurations.hollowPocket(ink, width, height, middleX, middleY, gap)
                || !PrintedCadenceDurations.hollowPocket(ink, width, height, highX, highY, gap)
                || !PrintedCadenceDurations.hollowPocket(ink, width, height, stem.x() - gap * .43f, lowY, gap))
            return null;
        return stem;
    }

    /** Attach paired lower-lane evidence to the already proved upper rail. */
    static ScorePageInterpretation captureOpposedBass(ScorePageInterpretation score, byte[] gray, byte[] raw,
            int width, int height) {
        if (gray == raw) return score;
        var upper = RestLedEighthChords.onsets(score);
        score = captureHeldBassChord(score, upper, gray, raw, width, height);
        var beams = score.beamSource();
        if (upper.isEmpty() && beams.groups().stream().noneMatch(RestLedEighthChords::closedRail)) return score;
        var bars = score.measures();
        var proved = new java.util.HashSet<String>();
        for (var group : beams.resolve().groups()) {
            var edge = group.source();
            boolean closed = RestLedEighthChords.closedRail(edge);
            if ((!closed && !RestLedEighthChords.restLedRail(edge)) || RestLedEighthChords.hasOpposedBassProof(edge)
                    || !group.columns().get(0).usable() || closed && !score.meterChanges().isEmpty()) continue;
            int bar = score.notes().get(group.columns().get(0).owners().get(0)).measureIndex();
            if (bar < 1 || bar >= bars.size() || !sameRow(bars.get(bar - 1), bars.get(bar))) continue;
            var region = bars.get(bar);
            int end = bar + 1;
            if (end < bars.size() && sameRow(region, bars.get(end))) end++;
            var row = score.notes().stream().filter(n -> n.measureIndex() == bar).toList();
            OpposedBassCadence cadence;
            float gap = (region.bottom() - region.top()) * height / 18f;
            if (closed) {
                var columns = RestLedEighthChords.closedRailColumns(score, group);
                if (columns.isEmpty()) continue;
                cadence = closedEighthBassCadence(row, columns);
                gap = RestLedEighthChords.closedRailGap(columns, height);
            } else {
                var run = restLedEighthRun(row,
                        score.rests().stream().filter(rest -> rest.measureIndex() == bar).toList(), upper);
                cadence = run == null ? null : run.opposed();
            }
            if (cadence == null || gap < 11 || gap > 27 || region.cadenceQuarterBeats() != 0
                    || !literalBoundary(bars, bar - 1, end, gray, raw, width, height)
                    || !literalBoundary(bars, bar, end, gray, raw, width, height)
                    || !provesOpposedBassCadence(cadence, region, gray, raw, width, height, gap)
                    || !provesOpposedBassCadence(cadence, region, raw, gray, width, height, gap)) continue;
            proved.add(edge.id());
        }
        if (proved.isEmpty()) return score;
        var groups = beams.groups().stream()
                .map(group -> proved.contains(group.id()) ? RestLedEighthChords.withOpposedBassProof(group) : group)
                .toList();
        return score.withBeamSource(new ScoreBeamSource(groups, beams.detachedColumns(), beams.noteOrigins()));
    }

    /** Prove the displaced hollow pocket, its shared downstem and the two filled attacks. */
    private static boolean provesOpposedBassCadence(OpposedBassCadence cadence, MeasureRegion region,
            byte[] ink, byte[] other, int width, int height, float gap) {
        float quarterX = bassX(cadence.quarter(), region, width);
        float quarterY = cadence.quarter().pageY() * height;
        boolean coincident = cadence.coincident();
        float upperX = coincident ? bassX(cadence.lowerHalf(), region, width)
                : bassX(cadence.upperHalf(), region, width);
        float upperY = cadence.upperHalf().pageY() * height;
        float lowerX = bassX(cadence.lowerHalf(), region, width);
        float lowerY = cadence.lowerHalf().pageY() * height;
        float closeX = bassX(cadence.closing(), region, width);
        float closeY = cadence.closing().pageY() * height;
        float offset = lowerX - quarterX;
        if (quarterX < 2 * gap || Math.max(upperX, lowerX) + 2 * gap >= width || closeX + 2 * gap >= width
                || Math.min(quarterY, closeY) < 3 * gap || lowerY + 3.5f * gap >= height
                || offset < gap * (coincident ? .28f : .80f) || offset > gap * (coincident ? .90f : 1.55f)
                || !FilledSparseBeamHead.completeInterior(
                        ink, width, height, quarterX - (coincident ? .48f * gap : 0), quarterY, gap)
                || !FilledSparseBeamHead.completeInterior(ink, width, height, closeX, closeY, gap)
                || !PrintedCadenceDurations.hollowPocket(ink, width, height, upperX, upperY, gap)
                || !cadenceUpShaft(ink, width, quarterX + (coincident ? 0 : .4f * gap), quarterY, gap)
                || !cadenceUpShaft(ink, width, closeX + .4f * gap, closeY, gap)) return false;
        var down = PairedTremoloInk.stem(ink, width, height, lowerX, lowerY, gap, -1, 195);
        float shaft = coincident ? quarterX : lowerX - .55f * gap;
        if (down == null || Math.abs(down.x() - shaft) > gap * .18f)
            return coincident && cadence.upperHalf().stemDirection() == 0
                    && lowerBassHollow(ink, width, height, lowerX, lowerY, gap, true)
                    && faintCoincidentBassDownstem(ink, width, lowerX, lowerY, gap);
        float length = down.endY() - lowerY;
        if (length < 2.5f * gap || length > 3.65f * gap) return false;
        if (length <= 3.35f * gap && lowerBassHollow(ink, width, height, lowerX, lowerY, gap, coincident))
            return true;
        // A displaced half can touch the bottom rule with its shaft while both images
        // still agree on a paper center between the two open diagonal rims.
        return !coincident && WrittenTwoBeatSpans.pairedOpenHalfAt(
                ink, other, width, height, lowerX, lowerY, gap);
    }

    /** A coincident source head may leave its displaced downstem unlabelled. */
    static boolean faintCoincidentBassDownstem(byte[] ink, int width, float x, float y, float gap) {
        int center = Math.round(x - .53f * gap), radius = Math.round(.15f * gap);
        int flank = Math.round(.29f * gap);
        int first = Math.round(y + 3.30f * gap), last = Math.round(y + 3.47f * gap);
        if (center - radius - flank < 0 || center + radius + flank >= width || last >= ink.length / width)
            return false;
        for (int axis = center - radius; axis <= center + radius; axis++) {
            if (!ShadedLedgerRule.shaftBetween(ink, width, axis, y + .48f * gap, y + 2.59f * gap, gap, .55f))
                continue;
            boolean clear = true;
            for (int row = first; row <= last; row++) {
                int at = row * width + axis;
                int core = Math.min(ink[at] & 255, Math.min(ink[at - 1] & 255, ink[at + 1] & 255));
                if (core + 13 <= Math.min(ink[at - flank] & 255, ink[at + flank] & 255)) {
                    clear = false;
                    break;
                }
            }
            if (clear) return true;
        }
        return false;
    }

    /** A staff rule can open the lower half pocket in the prepared plane. */
    private static boolean lowerBassHollow(byte[] ink, int width, int height, float x, float y, float gap,
            boolean coincident) {
        if (PrintedCadenceDurations.hollowPocket(ink, width, height, x, y, gap)) return true;
        if (coincident) return false;
        int center = Math.round(x), line = Math.round(y), radius = Math.round(gap * .10f);
        for (int dx = -radius; dx <= radius; dx++)
            for (int dy = -radius; dy <= radius; dy++)
                if (RestLedEighthChords.openBassHalfRim(ink, width, height, center + dx, line + dy, gap))
                    return true;
        return false;
    }

    private static float bassX(ScoreNoteEvent n, MeasureRegion region, int width) {
        return (region.left() + (region.right() - region.left()) * n.positionInMeasure()) * width;
    }

    private static boolean cadenceUpShaft(byte[] ink, int width, float x, float y, float gap) {
        int center = Math.round(x), radius = Math.round(gap * .15f);
        for (int at = center - radius; at <= center + radius; at++)
            if (ShadedLedgerRule.shaftBetween(ink, width, at, y - 2.54f * gap, y - .65f * gap, gap, .48f))
                return true;
        return false;
    }

    private static boolean upperEighth(ScoreNoteEvent note, float leading) {
        return note.staffCount() == 2 && note.kind() == ScoreNoteEvent.Kind.PITCHED
                && note.visualSize() == ScoreNoteEvent.VisualSize.FULL && note.beamCount() == 1
                && note.tupletDivisor() == 1 && note.tupletNormalNotes() == 1 && note.augmentationDots() == 0
                && NoteOrnament.tremoloBeams(note.articulations()) == 0
                && note.stemDirection() <= 0 && !note.crossStaffBeam() && !note.tiedFromPrevious()
                && note.boundaryTies() == 0 && (note.articulations() & NoteOrnament.GRACE) == 0
                && note.leadingRestBeats() == leading && note.followingRestBeats() == 0;
    }

    private static boolean pairedBassHollow(ScoreNoteEvent n, MeasureRegion region, byte[] ink,
            int width, int height, float gap) {
        float x = (region.left() + (region.right() - region.left()) * n.positionInMeasure()) * width;
        return PrintedCadenceDurations.hollowPocket(ink, width, height, x, n.pageY() * height, gap);
    }

    private static void applyCompleteRows(ScorePageInterpretation score, byte[] gray, byte[] source,
            int width, int height, float[] spans, BitSet recovered) {

        List<List<ScoreNoteEvent>> bars = new ArrayList<>(spans.length);
        boolean[][] rests = new boolean[spans.length][2];
        for (int i = 0; i < spans.length; i++) bars.add(new ArrayList<>());
        for (var note : score.notes())
            if (note.measureIndex() >= 0 && note.measureIndex() < bars.size())
                bars.get(note.measureIndex()).add(note);
        for (var rest : score.rests())
            if (rest.kind() == ScoreRestEvent.Kind.LITERAL && rest.staffCount() == 2
                    && rest.staffIndex() >= 0 && rest.staffIndex() < 2
                    && rest.measureIndex() >= 0 && rest.measureIndex() < spans.length)
                rests[rest.measureIndex()][rest.staffIndex()] = true;

        var regions = score.measures();
        var printedUpper = RestLedEighthChords.opposedBassProof(score);
        for (int start = 0; start < spans.length; ) {
            int end = start + 1;
            while (end < spans.length && sameRow(regions.get(end - 1), regions.get(end))) end++;
            if (end - start >= 2)
                applyOpposedBassVoices(regions, bars, rests, spans, recovered, start, end,
                        gray, source, width, height);
            if (end - start >= 4 && (qualifies(regions, bars, rests, spans, start, end,
                    gray, source, width, height)
                    || mixedWrittenRow(regions, bars, score.rests(), spans, start, end,
                            gray, source, width, height))
                    || end - start >= 3 && dottedPulseRow(regions, bars, score.rests(), spans,
                            start, end, gray, source, width, height))
                Arrays.fill(spans, start, end, 3);
            else if (end - start >= 3) {
                for (int bar = start + 1; bar < end; bar++) {
                    if (spans[bar] != 4 || !rests[bar][0] || rests[bar][1] || recovered.get(bar)) continue;
                    int index = bar;
                    var literalRests = score.rests().stream().filter(r -> r.measureIndex() == index).toList();
                    if (provesRestLedEighthRun(bars.get(bar), regions.get(bar), literalRests, score, gray, source,
                            width, height, bar + 1 == end, printedUpper)
                            && literalBoundary(regions, bar - 1, end, gray, source, width, height)
                            && literalBoundary(regions, bar, end, gray, source, width, height)) recovered.set(bar);
                }
                applyPairedLiteralRuns(regions, bars, score.rests(), spans, recovered, start, end, gray, source, width, height);
                applyShortPairedRuns(regions, bars, score.rests(), score.playbackDirections(),
                        spans, recovered, start, end, gray, source, width, height);
            }
            start = end;
        }
    }

    /**
     * A filled eighth and a displaced same-pitch dotted half may start together.
     * Two adjoining bars must each prove their independent three-beat lanes on the page.
     */
    private static void applyOpposedBassVoices(List<MeasureRegion> regions, List<List<ScoreNoteEvent>> bars,
            boolean[][] rests, float[] spans, BitSet recovered, int start, int end,
            byte[] gray, byte[] source, int width, int height) {
        boolean previous = false, previousQuarter = false;
        for (int bar = start; bar < end; bar++) {
            var region = regions.get(bar);
            boolean eligible = spans[bar] == 4 && !rests[bar][1];
            var shape = eligible && !rests[bar][0] ? opposedBassBar(bars.get(bar)) : null;
            var quarterShape = eligible ? opposedQuarterBass(bars.get(bar)) : null;
            var halfChord = eligible && !rests[bar][0] ? splitHalfChordBar(bars.get(bar)) : null;
            var dottedDyadBass = eligible && !rests[bar][0] ? dottedDyadBassBar(bars.get(bar)) : null;
            boolean boundaries = (shape != null || quarterShape != null || halfChord != null || dottedDyadBass != null)
                    && (bar == start || literalBoundary(regions, bar - 1, end, gray, source, width, height))
                    && literalBoundary(regions, bar, end, gray, source, width, height);
            boolean current = boundaries && shape != null
                    && provedOpposedBass(shape, region, gray, source, width, height);
            boolean currentQuarter = boundaries && quarterShape != null
                    && provedOpposedQuarterBass(quarterShape, region, gray, source, width, height);
            if (current && previous || currentQuarter && previousQuarter) recovered.set(bar - 1, bar + 1);
            if (boundaries && halfChord != null && provedSplitHalfChord(halfChord, region, gray, source, width, height))
                recovered.set(bar);
            if (boundaries && dottedDyadBass != null
                    && provedDottedDyadBass(dottedDyadBass, bars.get(bar), region, gray, source, width, height))
                recovered.set(bar);
            previous = current;
            previousQuarter = currentQuarter;
        }
    }

    record DottedDyadBassBar(List<ScoreNoteEvent> opening, ScoreNoteEvent moving,
            List<ScoreNoteEvent> sustain, ScoreNoteEvent closing) {
        double onset(ScoreNoteEvent target) {
            if (opening.contains(target)) return 0;
            if (moving.equals(target) || sustain.contains(target)) return 1;
            return closing.equals(target) ? 2 : Double.NaN;
        }
    }

    /** A dotted dyad and an opposed sustained bass voice can close a shorter bar. */
    static DottedDyadBassBar dottedDyadBassBar(List<ScoreNoteEvent> notes) {
        var upper = lane(notes, 0);
        var bass = lane(notes, 1);
        if (upper.size() != 8 || bass.size() < 5 || bass.size() > 7
                || notes.stream().anyMatch(n -> n.staffCount() != 2
                        || n.kind() != ScoreNoteEvent.Kind.PITCHED
                        || n.visualSize() != ScoreNoteEvent.VisualSize.FULL
                        || n.crossStaffBeam() || n.tupletDivisor() != 1 || n.tupletNormalNotes() != 1
                        || ScoreNoteTiming.grace(n) || NoteOrnament.tremoloBeams(n.articulations()) != 0
                        || n.leadingRestBeats() != 0 || n.followingRestBeats() != 0))
            return null;

        var first = upper.get(0);
        var dotted = upper.get(2);
        var shortValue = upper.get(4);
        var last = upper.get(6);
        int upperStem = first.stemDirection();
        if (upperStem == 0 || first.positionInMeasure() > .24f || last.positionInMeasure() < .68f
                || dotted.positionInMeasure() - first.positionInMeasure() < .18f
                || shortValue.positionInMeasure() - dotted.positionInMeasure() < .12f
                || last.positionInMeasure() - shortValue.positionInMeasure() < .085f) return null;
        for (int i = 0; i < 8; i += 2) {
            var a = upper.get(i);
            var b = upper.get(i + 1);
            double duration = i == 2 ? .75 : i == 4 ? .25 : 1;
            if (!columnsTogether(upper, i, i + 1)
                    || mixedWrittenDuration(a) != duration || mixedWrittenDuration(b) != duration
                    || !joiningDottedStems(a, b, upperStem, i == 2 || i == 4)
                    || Math.abs(a.staffStep() - b.staffStep()) < 3) return null;
        }
        for (int i = 0; i < 2; i++) {
            int pitch = upper.get(i).diatonicPitchIdentity();
            if (upper.subList(2, 4).stream().noneMatch(n -> n.diatonicPitchIdentity() == pitch)
                    || upper.subList(4, 6).stream().noneMatch(n -> n.diatonicPitchIdentity() == pitch))
                return null;
        }

        var opening = new ArrayList<ScoreNoteEvent>();
        var middle = new ArrayList<ScoreNoteEvent>();
        var sustain = new ArrayList<ScoreNoteEvent>();
        var closing = new ArrayList<ScoreNoteEvent>();
        int bassStem = bass.get(0).stemDirection();
        if (bassStem == 0) return null;
        for (var note : bass) {
            float x = note.positionInMeasure();
            if (literal(note) == 2 && Math.abs(x - dotted.positionInMeasure()) <= .045f
                    && note.stemDirection() != bassStem) {
                sustain.add(note);
                continue;
            }
            if (literal(note) != 1 || note.stemDirection() != bassStem) return null;
            if (Math.abs(x - first.positionInMeasure()) <= .04f) opening.add(note);
            else if (Math.abs(x - dotted.positionInMeasure()) <= .105f) middle.add(note);
            else if (Math.abs(x - last.positionInMeasure()) <= .04f) closing.add(note);
            else return null;
        }
        if (opening.isEmpty() || opening.size() > 2 || middle.size() != 1
                || sustain.size() != 2 || closing.size() != 1
                || sustain.stream().noneMatch(n -> n.stemDirection() == -bassStem)) return null;
        return new DottedDyadBassBar(opening, middle.get(0), sustain, closing.get(0));
    }

    private static boolean joiningDottedStems(ScoreNoteEvent a, ScoreNoteEvent b, int stem, boolean beamed) {
        if (a.stemDirection() == stem && b.stemDirection() == stem) return true;
        return beamed && (a.stemDirection() == stem && b.stemDirection() == 0
                || a.stemDirection() == 0 && b.stemDirection() == stem);
    }

    private static boolean provedDottedDyadBass(DottedDyadBassBar bar, List<ScoreNoteEvent> notes,
            MeasureRegion region, byte[] gray, byte[] source, int width, int height) {
        float gap = (region.bottom() - region.top()) * height / 18f;
        float left = region.left() * width;
        float span = (region.right() - region.left()) * width;
        if (gap < 10 || gap > 27) return false;
        if (lane(notes, 0).subList(2, 4).stream().noneMatch(
                n -> physicalDuration(n, region, gray, source, width, height, true))) return false;
        for (var n : bar.sustain())
            if (!splitHalfHead(n, region, gray, source, width, height, gap)) return false;
        var upper = lane(notes, 0);
        for (int i : new int[] {2, 4}) {
            var a = upper.get(i);
            var b = upper.get(i + 1);
            if ((a.stemDirection() == 0 || b.stemDirection() == 0)
                    && !provedJoiningDottedStem(a, b, upper.get(0).stemDirection(),
                            region, gray, source, width, height, gap)) return false;
        }
        if (!quietAfterDottedDyad(upper.get(7), region, gray, source, width, height, gap)
                || !quietAfterDottedDyad(bar.closing(), region, gray, source, width, height, gap))
            return false;
        var moving = bar.moving();
        int bassStem = moving.stemDirection();
        int axis = Math.round(left + span * moving.positionInMeasure() + bassStem * gap * .52f);
        int head = Math.round(moving.pageY() * height);
        int tip = head - bassStem * Math.round(gap * 2.2f);
        var dotted = upper.get(2);
        if (Math.abs(moving.positionInMeasure() - dotted.positionInMeasure()) > .075f) {
            float dottedAxis = left + span * dotted.positionInMeasure() + upper.get(0).stemDirection() * gap * .52f;
            if (upper.get(0).stemDirection() == bassStem || Math.abs(axis - dottedAxis) > gap * .30f) return false;
        }
        int margin = (int) Math.ceil(gap * .5f);
        return axis >= margin && axis < width - margin && tip >= 0 && tip < height
                && dyadShaft(gray, width, axis, head, tip, gap)
                && dyadShaft(source, width, axis, head, tip, gap);
    }

    private static boolean provedJoiningDottedStem(ScoreNoteEvent a, ScoreNoteEvent b, int stem,
            MeasureRegion region, byte[] gray, byte[] source, int width, int height, float gap) {
        float center = (a.positionInMeasure() + b.positionInMeasure()) * .5f;
        int axis = Math.round((region.left() + (region.right() - region.left()) * center) * width
                + stem * gap * .52f);
        int margin = Math.round(gap * .39f);
        int first = Math.round(a.pageY() * height), last = Math.round(b.pageY() * height);
        return axis >= margin && axis < width - margin && first >= 0 && first < height
                && last >= 0 && last < height && Math.abs(last - first) >= gap
                && dyadShaft(gray, width, axis, first, last, gap)
                && dyadShaft(source, width, axis, first, last, gap);
    }

    private static boolean quietAfterDottedDyad(ScoreNoteEvent last, MeasureRegion region,
            byte[] gray, byte[] source, int width, int height, float gap) {
        float right = region.right() * width;
        float x = (region.left() + last.positionInMeasure() * (region.right() - region.left())) * width;
        float bottom = last.pageY() * height + last.staffStep() * gap * .5f;
        if (right - x < gap * 2.03f) return false;
        for (byte[] ink : new byte[][] {gray, source}) {
            var rails = PrintedDirectionStaff.printedRules(ink, width, height, x + gap * 1.75f, bottom, gap);
            if (rails == null && right - x < gap * 2.25f)
                rails = PrintedDirectionStaff.printedRules(ink, width, height, x + gap * 1.42f, bottom, gap);
            if (rails == null || rails[0] >= height || rails[0] - 4 * rails[1] < 0) return false;
            var staff = new PlayingTechniqueDetector.Staff(rails[0] - 4 * rails[1], rails[0], rails[1], 0, 1);
            if (!PrintedCadenceDurations.emptyOutsideChord(ink, width, staff, x, right, x, x, false))
                return false;
        }
        return true;
    }

    /**
     * A filled quarter and its later octave half share an upright voice. A displaced
     * dotted half of the opening pitch starts the separate downstem voice.
     */
    record OpposedQuarterBass(ScoreNoteEvent quarter, ScoreNoteEvent sustain, ScoreNoteEvent octave) {
        double onset(ScoreNoteEvent target) {
            if (quarter.equals(target) || sustain.equals(target)) return 0;
            return octave.equals(target) ? 1 : Double.NaN;
        }
    }

    static OpposedQuarterBass opposedQuarterBass(List<ScoreNoteEvent> notes) {
        var bass = lane(notes, 1);
        if (bass.size() != 3 || bass.stream().anyMatch(n -> n.staffCount() != 2
                || n.kind() != ScoreNoteEvent.Kind.PITCHED || n.visualSize() != ScoreNoteEvent.VisualSize.FULL
                || n.crossStaffBeam() || n.tupletDivisor() != 1 || n.tiedFromPrevious()
                || (n.articulations() & NoteOrnament.GRACE) != 0)) return null;
        var quarter = bass.get(0);
        var sustain = bass.get(1);
        var octave = bass.get(2);
        if (literal(quarter) != 1 || literal(sustain) != 3 || literal(octave) != 2
                || quarter.stemDirection() != 1 || sustain.stemDirection() != -1
                || octave.stemDirection() != 1 || quarter.staffStep() > -4
                || quarter.diatonicPitchIdentity() != sustain.diatonicPitchIdentity()
                || octave.diatonicPitchIdentity() - quarter.diatonicPitchIdentity() != 7
                || quarter.positionInMeasure() > .26f || octave.positionInMeasure() < .50f
                || octave.positionInMeasure() - sustain.positionInMeasure() < .26f)
            return null;
        return new OpposedQuarterBass(quarter, sustain, octave);
    }

    private static boolean provedOpposedQuarterBass(OpposedQuarterBass bar, MeasureRegion region,
            byte[] gray, byte[] source, int width, int height) {
        float gap = (bar.quarter().pageY() - bar.octave().pageY()) * height * (2f / 7);
        float left = region.left() * width, span = (region.right() - region.left()) * width;
        float displacement = (bar.sustain().positionInMeasure() - bar.quarter().positionInMeasure()) * span;
        float x = left + bar.sustain().positionInMeasure() * span;
        float y = bar.sustain().pageY() * height;
        if (!(gap >= 10 && gap <= 26) || displacement < gap || displacement > gap * 2.3f
                || Math.abs(bar.quarter().pageY() * height - y) > gap * .14f
                || !quarterAndHalfShafts(bar, gray, width, height, left, span, gap)
                || !quarterAndHalfShafts(bar, source, width, height, left, span, gap)
                || !WrittenTwoBeatSpans.pairedOpenHalf(bar.octave(), region, gray, source, width, height, gap)
                || !PrintedCadenceDurations.hollowPocket(gray, width, height, x, y, gap)
                || !PrintedCadenceDurations.hollowPocket(source, width, height, x, y, gap)) return false;
        // The low ledger pitch places its dot in the adjoining space underneath the head.
        return pairedBassDot(gray, source, width, height, x, y + gap * .45f, gap);
    }

    private static boolean quarterAndHalfShafts(OpposedQuarterBass bar, byte[] gray,
            int width, int height, float left, float span, float gap) {
        float x = left + bar.quarter().positionInMeasure() * span;
        float y = bar.quarter().pageY() * height;
        return FilledSparseBeamHead.completeInterior(gray, width, height, x, y, gap)
                && PrintedCadenceDurations.quarterShaft(gray, width, height, left, span, gap, 1,
                        List.of(bar.quarter()))
                && PrintedCadenceDurations.quarterShaft(gray, width, height, left, span, gap, -1,
                        List.of(bar.sustain()));
    }

    /**
     * The upper half-note dyad and the lower undotted half
     * are independent of the filled notes on the other stem direction.
     */
    record SplitHalfChordBar(List<ScoreNoteEvent> upper, List<ScoreNoteEvent> bass) {
        double onset(ScoreNoteEvent note) {
            int i = upper.indexOf(note);
            if (i >= 0) return i < 3 ? 0 : i == 3 ? 1 : 2;
            i = bass.indexOf(note);
            if (i < 0) return Double.NaN;
            if (i == 0) return 0;
            if (i < 3) return .5;
            return i < 5 ? 1 : 2;
        }
    }

    static SplitHalfChordBar splitHalfChordBar(List<ScoreNoteEvent> notes) {
        if (notes.size() != 12 || notes.stream().anyMatch(n -> n.staffCount() != 2
                || n.kind() != ScoreNoteEvent.Kind.PITCHED || n.visualSize() != ScoreNoteEvent.VisualSize.FULL
                || n.crossStaffBeam() || n.tupletDivisor() != 1 || (n.articulations() & NoteOrnament.GRACE) != 0))
            return null;
        var upper = lane(notes, 0);
        var bass = lane(notes, 1);
        if (upper.size() != 6 || bass.size() != 6) return null;
        if (!splitUpperHalfChord(upper) || !splitLowerHalfChord(bass)) return null;
        if (Math.abs(bass.get(0).positionInMeasure() - upper.get(0).positionInMeasure()) > .06f
                || Math.abs(bass.get(0).positionInMeasure() - upper.get(1).positionInMeasure()) > .05f
                || Math.abs(bass.get(3).positionInMeasure() - upper.get(3).positionInMeasure()) > .06f
                || Math.abs(bass.get(5).positionInMeasure() - upper.get(4).positionInMeasure()) > .06f)
            return null;
        return new SplitHalfChordBar(upper, bass);
    }

    private static boolean splitUpperHalfChord(List<ScoreNoteEvent> notes) {
        for (int i = 0; i < notes.size(); i++) {
            var n = notes.get(i);
            boolean half = i == 1 || i == 2;
            if (literal(n) != (half ? 2 : 1)
                    || (i < 4 && n.stemDirection() != (half ? 1 : -1))) return false;
        }
        return notes.get(0).positionInMeasure() < .23f
                && columnsTogether(notes, 1, 2) && columnsTogether(notes, 4, 5)
                && notes.get(1).positionInMeasure() - notes.get(0).positionInMeasure() < .085f
                && notes.get(3).positionInMeasure() - notes.get(2).positionInMeasure() > .18f
                && notes.get(4).positionInMeasure() - notes.get(3).positionInMeasure() > .18f
                && (notes.get(4).stemDirection() == -1 || notes.get(5).stemDirection() == -1)
                && Math.abs(notes.get(2).staffStep() - notes.get(1).staffStep()) >= 4
                && Math.abs(notes.get(5).staffStep() - notes.get(4).staffStep()) >= 3;
    }

    private static boolean splitLowerHalfChord(List<ScoreNoteEvent> notes) {
        for (var eighth : notes.subList(0, 3))
            if (literal(eighth) != .5 || eighth.stemDirection() != 1) return false;
        for (var middle : notes.subList(3, 5)) {
            double value = literal(middle);
            if (value != 1 && value != 2 || middle.stemDirection() != (value == 1 ? 1 : -1))
                return false;
        }
        var last = notes.get(5);
        if (literal(last) != 1 || last.stemDirection() != 1) return false;
        return notes.get(0).staffStep() < Math.min(notes.get(1).staffStep(), notes.get(2).staffStep()) - 3
                && columnsTogether(notes, 1, 2) && columnsTogether(notes, 3, 4)
                && literal(notes.get(3)) != literal(notes.get(4))
                && notes.get(1).positionInMeasure() - notes.get(0).positionInMeasure() > .12f
                && notes.get(3).positionInMeasure() - notes.get(2).positionInMeasure() > .10f
                && notes.get(5).positionInMeasure() - notes.get(4).positionInMeasure() > .18f
                && sameBassChordPitches(notes);
    }

    private static boolean sameBassChordPitches(List<ScoreNoteEvent> notes) {
        int first = notes.get(1).staffStep(), second = notes.get(2).staffStep();
        int third = notes.get(3).staffStep(), fourth = notes.get(4).staffStep();
        return Math.min(first, second) == Math.min(third, fourth)
                && Math.max(first, second) == Math.max(third, fourth);
    }

    private static boolean columnsTogether(List<ScoreNoteEvent> notes, int a, int b) {
        return notes.get(b).positionInMeasure() - notes.get(a).positionInMeasure() <= CHORD;
    }

    private static boolean provedSplitHalfChord(SplitHalfChordBar bar, MeasureRegion region,
            byte[] gray, byte[] source, int width, int height) {
        var upper = bar.upper();
        var bass = bar.bass();
        var second = bass.get(1).pageY() < bass.get(2).pageY() ? bass.get(1) : bass.get(2);
        var other = second == bass.get(1) ? bass.get(2) : bass.get(1);
        float steps = Math.abs(second.staffStep() - other.staffStep());
        float gap = 2 * Math.abs(second.pageY() - other.pageY()) * height / steps;
        var bassHalf = literal(bass.get(3)) == 2 ? bass.get(3) : bass.get(4);
        if (!(gap >= 10 && gap <= 26)
                || !WrittenTwoBeatSpans.attachedEighthPair(bass.get(0), second,
                        region, gray, source, width, height, gap)
                || !splitHalfHead(upper.get(1), region, gray, source, width, height, gap)
                || !splitHalfHead(upper.get(2), region, gray, source, width, height, gap)
                || !splitHalfHead(bassHalf, region, gray, source, width, height, gap))
            return false;
        float left = region.left() * width, span = (region.right() - region.left()) * width;
        return opposedHalfShafts(upper, bassHalf, gray, width, height, left, span, gap)
                && opposedHalfShafts(upper, bassHalf, source, width, height, left, span, gap);
    }

    private static boolean splitHalfHead(ScoreNoteEvent note, MeasureRegion region,
            byte[] gray, byte[] source, int width, int height, float gap) {
        float x = (region.left() + note.positionInMeasure() * (region.right() - region.left())) * width;
        float y = note.pageY() * height;
        return WrittenTwoBeatSpans.pairedOpenHalf(note, region, gray, source, width, height, gap)
                || PrintedCadenceDurations.hollowPocket(gray, width, height, x, y, gap)
                        && PrintedCadenceDurations.hollowPocket(source, width, height, x, y, gap);
    }

    private static boolean opposedHalfShafts(List<ScoreNoteEvent> upper, ScoreNoteEvent bassHalf,
            byte[] gray, int width, int height, float left, float span, float gap) {
        return PrintedCadenceDurations.quarterShaft(gray, width, height, left, span, gap, 1,
                        upper.subList(1, 3))
                && PrintedCadenceDurations.quarterShaft(gray, width, height, left, span, gap, -1,
                        List.of(upper.get(0)))
                && PrintedCadenceDurations.quarterShaft(gray, width, height, left, span, gap, -1,
                        List.of(bassHalf));
    }

    private static boolean provedOpposedBass(OpposedBassBar bar, MeasureRegion region,
            byte[] gray, byte[] source, int width, int height) {
        var low = bar.quarters().get(0);
        var high = bar.quarters().get(1);
        float gap = 2 * Math.abs(high.pageY() - low.pageY()) * height
                / Math.abs(high.staffStep() - low.staffStep());
        if (!(gap >= 9 && gap <= 29)
                || !WrittenTwoBeatSpans.attachedEighthPair(
                        bar.first(), bar.second(), region, gray, source, width, height, gap)
                || !(physicalDuration(bar.half(), region, gray, source, width, height, false)
                        || WrittenTwoBeatSpans.pairedOpenHalf(bar.half(), region, gray, source, width, height, gap))
                || !(physicalDuration(bar.sustain(), region, gray, source, width, height, false)
                        || WrittenTwoBeatSpans.pairedOpenHalf(bar.sustain(), region, gray, source, width, height, gap)))
            return false;
        float x = (region.left() + bar.sustain().positionInMeasure() * (region.right() - region.left())) * width;
        float y = bar.sustain().pageY() * height;
        return pairedBassDot(gray, source, width, height, x, y, gap);
    }

    private static boolean pairedBassDot(byte[] gray, byte[] source, int width, int height,
            float x, float y, float gap) {
        var dot = isolatedBassDot(gray, width, height, x, y, gap);
        var original = gray == source ? dot : isolatedBassDot(source, width, height, x, y, gap);
        return dot != null && original != null && Math.abs(dot.x() - original.x()) <= gap * .18f
                && Math.abs(dot.y() - original.y()) <= gap * .18f;
    }

    private static WrappedTripletDotInk.Center isolatedBassDot(byte[] gray, int width, int height,
            float x, float y, float gap) {
        int left = Math.round(x + gap * .61f), right = Math.round(x + gap * 2.1f);
        int top = Math.round(y - gap * .85f), bottom = Math.round(y + gap * .85f);
        if (left < 0 || right >= width || top < 0 || bottom >= height) return null;
        var ink = RawNumeralComponents.captureLongWindow(gray, width, height, left, top, right, bottom);
        WrappedTripletDotInk.Center dot = null;
        for (var component : ink.components()) {
            int w = component.right - component.left + 1, h = component.bottom - component.top + 1;
            int cx = (component.left + component.right) / 2, cy = (component.top + component.bottom) / 2;
            if (component.left <= left || component.right >= right || component.top <= top
                    || component.bottom >= bottom || w < gap * .24f || w > gap * .58f
                    || h < gap * .24f || h > gap * .58f || w < h * .65f || h < w * .65f
                    || component.size() < w * h * .63f || cx - x < gap || cx - x > gap * 1.60f
                    || Math.abs(cy - y) > gap * .30f) continue;
            if (dot != null) return null;
            dot = new WrappedTripletDotInk.Center(cx, cy);
        }
        return dot;
    }

    record OpposedBassBar(List<ScoreNoteEvent> quarters, ScoreNoteEvent first,
            ScoreNoteEvent second, ScoreNoteEvent half, ScoreNoteEvent sustain) {
        double onset(ScoreNoteEvent target) {
            int quarter = quarters.indexOf(target);
            if (quarter >= 0) return quarter / 2;
            if (first.equals(target) || sustain.equals(target)) return 0;
            if (second.equals(target)) return .5;
            return half.equals(target) ? 1 : Double.NaN;
        }
    }

    static OpposedBassBar opposedBassBar(List<ScoreNoteEvent> notes) {
        if (notes.size() != 10 || notes.stream().anyMatch(n -> n.staffCount() != 2
                || n.kind() != ScoreNoteEvent.Kind.PITCHED || n.visualSize() != ScoreNoteEvent.VisualSize.FULL
                || n.crossStaffBeam() || n.stemDirection() == 0 || n.tupletDivisor() != 1
                || n.leadingRestBeats() != 0 || n.followingRestBeats() != 0
                || (n.articulations() & NoteOrnament.GRACE) != 0
                || NoteOrnament.tremoloBeams(n.articulations()) != 0)) return null;
        var upper = lane(notes, 0);
        var bass = lane(notes, 1);
        if (upper.size() != 6 || bass.size() != 4) return null;
        for (int i = 0; i < upper.size(); i += 2) {
            var a = upper.get(i);
            var b = upper.get(i + 1);
            int interval = Math.abs(b.staffStep() - a.staffStep());
            if (literal(a) != 1 || literal(b) != 1 || a.stemDirection() != b.stemDirection()
                    || b.positionInMeasure() - a.positionInMeasure() > CHORD || interval < 2 || interval > 8)
                return null;
            if (i > 0) {
                float distance = a.positionInMeasure() - upper.get(i - 2).positionInMeasure();
                if (distance < .19f || distance > .48f) return null;
            }
        }
        var first = bass.get(0);
        var sustain = bass.get(1);
        var second = bass.get(2);
        var half = bass.get(3);
        if (literal(first) != .5 || literal(second) != .5 || literal(half) != 2 || literal(sustain) != 3
                || first.stemDirection() != second.stemDirection()
                || first.stemDirection() != half.stemDirection() || first.stemDirection() == sustain.stemDirection()
                || first.diatonicPitchIdentity() != sustain.diatonicPitchIdentity()
                || second.diatonicPitchIdentity() != half.diatonicPitchIdentity()
                || sustain.positionInMeasure() - first.positionInMeasure() > .17f
                || half.positionInMeasure() - second.positionInMeasure() < .06f
                || second.positionInMeasure() - sustain.positionInMeasure() < .06f
                || upper.get(0).positionInMeasure() > .22f
                || Math.abs(first.positionInMeasure() - upper.get(0).positionInMeasure()) > .038f
                || Math.abs(half.positionInMeasure() - upper.get(2).positionInMeasure()) > .038f
                || upper.get(4).positionInMeasure() < .66f) return null;
        return new OpposedBassBar(upper, first, second, half, sustain);
    }

    /** Two printed dotted-quarter bass beats corroborate complete compound subdivisions above. */
    private static boolean dottedPulseRow(List<MeasureRegion> regions, List<List<ScoreNoteEvent>> bars,
            List<ScoreRestEvent> rests, float[] spans, int start, int end, byte[] gray, byte[] source,
            int width, int height) {
        int matchingUpper = 0;
        for (int i = start; i < end; i++) {
            final int measure = i;
            if (spans[i] != 4 || bars.get(i).stream().anyMatch(note -> note.staffCount() != 2
                    || note.staffIndex() < 0 || note.staffIndex() > 1 || note.crossStaffBeam()
                    || note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || note.visualSize() != ScoreNoteEvent.VisualSize.FULL || note.tupletDivisor() != 1
                    || (note.articulations() & NoteOrnament.GRACE) != 0)) return false;
            var region = regions.get(i);
            var lower = lane(bars.get(i), 1);
            if (lower.size() < 2) return false;
            var barRests = rests.stream().filter(rest -> rest.measureIndex() == measure).toList();
            if (barRests.stream().anyMatch(rest -> rest.staffIndex() != 0
                    || rest.kind() != ScoreRestEvent.Kind.LITERAL)) return false;
            float first = lower.get(0).positionInMeasure();
            int split = 1;
            while (split < lower.size() && lower.get(split).positionInMeasure() - first <= .035f) split++;
            if (first > .20f || split == lower.size()) return false;
            float second = lower.get(split).positionInMeasure(), beatDistance = second - first;
            if (beatDistance < .36f || beatDistance > .58f
                    || lower.get(lower.size() - 1).positionInMeasure() - second > .036f) return false;
            if (!opticalDottedPulse(lower.subList(0, split), region, gray, source, width, height)
                    || !opticalDottedPulse(lower.subList(split, lower.size()), region, gray, source, width, height))
                return false;

            var up = lane(bars.get(i), 0);
            double[] pulses = upperCompoundPulses(up, barRests, second - .045f);
            if (pulses != null && pulses[0] == 1.5 && pulses[1] == 1.5) matchingUpper++;
            if (pulses != null && pulses[0] + pulses[1] > 3) return false;
            float cut = i + 1 < end ? (region.right() + regions.get(i + 1).left()) * .5f : region.right();
            if (!separator(region, cut, gray, source, width, height)
                    && (i + 1 < end || !separator(region, cut + .012f, gray, source, width, height)))
                return false;
        }
        return matchingUpper >= Math.max(2, (end - start + 1) / 2);
    }

    private static boolean opticalDottedPulse(List<ScoreNoteEvent> notes, MeasureRegion bar,
            byte[] gray, byte[] source, int width, int height) {
        boolean printed = false;
        for (var note : notes) {
            if (mixedWrittenDuration(note) != 1.5) return false;
            if (!printed) printed = physicalDuration(note, bar, gray, source, width, height, true);
        }
        return printed;
    }

    private static double[] upperCompoundPulses(List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests,
            float split) {
        if (notes.size() < 4) return null;
        double[] totals = new double[2];
        for (int i = 0; i < notes.size(); ) {
            float onset = notes.get(i).positionInMeasure();
            double rhythm = Double.POSITIVE_INFINITY;
            do {
                var note = notes.get(i++);
                double duration = mixedWrittenDuration(note);
                if ((duration == .25 || duration == .5) && note.stemDirection() != 0)
                    rhythm = Math.min(rhythm, duration);
            } while (i < notes.size() && notes.get(i).positionInMeasure() - onset <= .035f);
            if (!Double.isFinite(rhythm)) return null;
            totals[onset < split ? 0 : 1] += rhythm;
        }
        for (var rest : rests) {
            if (rest.durationBeats() != .25 && rest.durationBeats() != .5) return null;
            totals[rest.positionInMeasure() < split ? 0 : 1] += rest.durationBeats();
        }
        return totals;
    }

    private record LiteralColumn(float position, double onset, double duration, boolean rest) {}

    /** Repeated independently complete lanes can prove a subrun within a varied printed system. */
    private static void applyPairedLiteralRuns(List<MeasureRegion> regions, List<List<ScoreNoteEvent>> bars,
            List<ScoreRestEvent> rests, float[] spans, BitSet recovered, int start, int end,
            byte[] gray, byte[] source, int width, int height) {
        int first = start;
        for (int bar = start; bar <= end; bar++) {
            if (bar < end && spans[bar] == 4
                    && provesPairedLiteralBar(regions.get(bar), bars.get(bar), rests, bar, gray, source, width, height)
                    && literalBoundary(regions, bar, end, gray, source, width, height)) continue;
            if (bar - first >= 3 && (first == start
                    || literalBoundary(regions, first - 1, end, gray, source, width, height)))
                recovered.set(first, bar);
            first = bar + 1;
        }
    }

    private static boolean literalBoundary(List<MeasureRegion> regions, int bar, int end,
            byte[] gray, byte[] source, int width, int height) {
        var region = regions.get(bar);
        float cut = bar + 1 < end ? (region.right() + regions.get(bar + 1).left()) * .5f : region.right();
        return separator(region, cut, gray, source, width, height)
                || bar + 1 == end && separator(region, cut + .012f, gray, source, width, height);
    }

    private static boolean provesPairedLiteralBar(MeasureRegion region, List<ScoreNoteEvent> notes,
            List<ScoreRestEvent> rests, int bar, byte[] gray, byte[] source, int width, int height) {
        if (!notes.stream().allMatch(n -> n.staffCount() == 2
                && n.staffIndex() >= 0 && n.staffIndex() < 2 && !n.crossStaffBeam()
                && n.kind() == ScoreNoteEvent.Kind.PITCHED && n.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && n.tupletDivisor() == 1 && (n.articulations() & NoteOrnament.GRACE) == 0
                && NoteOrnament.tremoloBeams(n.articulations()) == 0)) return false;
        var printedRests = rests.stream().filter(n -> n.measureIndex() == bar).toList();
        if (printedRests.stream().anyMatch(r -> r.staffCount() != 2
                || r.staffIndex() < 0 || r.staffIndex() > 1 || r.kind() != ScoreRestEvent.Kind.LITERAL
                || r.durationBeats() != .25 && r.durationBeats() != .5 && r.durationBeats() != 1)) return false;
        var upper = literalLane(lane(notes, 0), printedRests, 0, false);
        var lower = literalLane(lane(notes, 1), printedRests, 1, false);
        if (upper == null || lower == null) return false;
        float gap = (region.bottom() - region.top()) * height / 20;
        float barWidth = (region.right() - region.left()) * width;
        if (Math.max(upper.get(0).position(), lower.get(0).position()) * barWidth > gap * 5)
            return false;

        int aligned = 0, complementaryRests = 0;
        for (var above : upper) {
            for (var below : lower) {
                if (above.onset() != below.onset()) continue;
                if (Math.abs(above.position() - below.position()) * barWidth > gap * .85f) return false;
                aligned++;
                if (above.rest() != below.rest()) complementaryRests++;
            }
        }
        var moving = upper.size() >= lower.size() ? upper : lower;
        if (!closesNearDivider(moving)) return false;
        if (aligned >= 2) {
            boolean longValue = upper.stream().anyMatch(column -> column.duration() >= 1.5)
                    || lower.stream().anyMatch(column -> column.duration() >= 1.5);
            return longValue ? opticalSustain(notes, 0, region, gray, source, width, height)
                    || opticalSustain(notes, 1, region, gray, source, width, height) : complementaryRests >= 2;
        }
        // A single opening chord has no later shared attack. Its own dotted hollow heads
        // must account for all three beats independently of the opposite moving staff.
        return upper.size() == 1 && lower.size() >= 2
                        && opticalSustain(notes, 0, region, gray, source, width, height)
                || lower.size() == 1 && upper.size() >= 2
                        && opticalSustain(notes, 1, region, gray, source, width, height);
    }

    private enum ShortBarProof { NONE, CLOCK_ONLY, ATTACHED_BEAM }

    /** Two independently complete pitch lanes plus repeated physical beams can certify a short run. */
    private static void applyShortPairedRuns(List<MeasureRegion> regions, List<List<ScoreNoteEvent>> bars,
            List<ScoreRestEvent> rests, List<ScorePlaybackDirection> directions,
            float[] spans, BitSet recovered, int start, int end,
            byte[] gray, byte[] source, int width, int height) {
        int first = start, beamBars = 0;
        for (int bar = start; bar <= end; bar++) {
            var proof = bar < end && spans[bar] == 4 && !recovered.get(bar)
                    ? shortPairedBar(regions.get(bar), bars.get(bar), rests, bar, directions, bar == end - 1,
                            gray, source, width, height)
                    : ShortBarProof.NONE;
            if (proof != ShortBarProof.NONE && literalBoundary(regions, bar, end, gray, source, width, height)) {
                if (proof == ShortBarProof.ATTACHED_BEAM) beamBars++;
                continue;
            }
            if (bar - first >= 3 && beamBars >= 2 && (first == start
                    || literalBoundary(regions, first - 1, end, gray, source, width, height)))
                recovered.set(first, bar);
            first = bar + 1;
            beamBars = 0;
        }
    }

    /** Distinguishes a corroborating beam from geometric agreement alone. */
    private static ShortBarProof shortPairedBar(MeasureRegion region, List<ScoreNoteEvent> notes,
            List<ScoreRestEvent> rests, int bar, List<ScorePlaybackDirection> directions, boolean rowEnd,
            byte[] gray, byte[] source, int width, int height) {
        if (!notes.stream().allMatch(n -> n.staffCount() == 2
                && n.staffIndex() >= 0 && n.staffIndex() < 2 && !n.crossStaffBeam()
                && n.kind() == ScoreNoteEvent.Kind.PITCHED && n.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && n.tupletDivisor() == n.tupletNormalNotes() && n.stemDirection() != 0
                && n.leadingRestBeats() == 0
                && (n.articulations() & NoteOrnament.GRACE) == 0
                && NoteOrnament.tremoloBeams(n.articulations()) == 0)) return ShortBarProof.NONE;
        var printedRests = rests.stream().filter(n -> n.measureIndex() == bar).toList();
        if (printedRests.size() > 1 || printedRests.stream().anyMatch(r -> r.staffCount() != 2
                || r.staffIndex() < 0 || r.staffIndex() > 1 || r.kind() != ScoreRestEvent.Kind.LITERAL
                || r.durationBeats() != .5 && r.durationBeats() != 1)) return ShortBarProof.NONE;
        var upperNotes = lane(notes, 0);
        var lowerNotes = lane(notes, 1);
        var upper = literalLane(upperNotes, printedRests, 0, true);
        var lower = literalLane(lowerNotes, printedRests, 1, true);
        if (upper == null || lower == null || upper.size() < 4 || lower.size() < 4) return ShortBarProof.NONE;
        float gap = (region.bottom() - region.top()) * height / 21;
        float barWidth = (region.right() - region.left()) * width;
        if (gap < 6 || gap > 28 || Math.max(upper.get(0).position(), lower.get(0).position()) > .20f)
            return ShortBarProof.NONE;
        boolean closes = closesNearDivider(upper) && closesNearDivider(lower);
        // A verified outgoing repeat adds engraving space beyond the last sounding column.
        if (!closes && !(rowEnd && closesNearDivider(upper, 2.15) && closesNearDivider(lower, 2.15)
                && directions.stream().anyMatch(direction -> direction.measureBoundary() == bar + 1
                        && direction.kind() == ScorePlaybackDirection.Kind.REPEAT_END
                        && direction.details().evidence().stream().anyMatch(e -> e.staffCount() == 2
                                && e.sourceId().startsWith("printed-repeat:")
                                && Math.abs(e.visualX() - region.right()) * width <= gap * .6f)))) return ShortBarProof.NONE;
        int aligned = 0;
        for (var a : upper) {
            for (var b : lower) {
                float distance = (a.position() - b.position()) * barWidth;
                if (a.onset() == b.onset()) {
                    if (Math.abs(distance) > .85f * gap) return ShortBarProof.NONE;
                    aligned++;
                } else if (Math.abs(distance) < .45f * gap
                        || (a.onset() - b.onset()) * distance < 0) return ShortBarProof.NONE;
            }
        }
        if (aligned < 4 || crossesEndOfClock(upperNotes, upper) || crossesEndOfClock(lowerNotes, lower))
            return ShortBarProof.NONE;
        return attachedShortBeam(upperNotes, region, gray, source, width, height, gap)
                || attachedShortBeam(lowerNotes, region, gray, source, width, height, gap) ? ShortBarProof.ATTACHED_BEAM : ShortBarProof.CLOCK_ONLY;
    }

    private static boolean crossesEndOfClock(List<ScoreNoteEvent> notes, List<LiteralColumn> columns) {
        for (var column : columns) {
            if (column.rest()) continue;
            for (var note : notes)
                if (Math.abs(note.positionInMeasure() - column.position()) <= CHORD
                        && column.onset() + mixedWrittenDuration(note) > 3) return true;
        }
        return false;
    }

    private static boolean attachedShortBeam(List<ScoreNoteEvent> notes, MeasureRegion region,
            byte[] gray, byte[] source, int width, int height, float gap) {
        for (int i = 0; i < notes.size(); ) {
            int first = i++;
            while (i < notes.size()
                    && notes.get(i).positionInMeasure() - notes.get(first).positionInMeasure() <= CHORD) i++;
            if (i == notes.size()) return false;
            int end = i + 1;
            while (end < notes.size()
                    && notes.get(end).positionInMeasure() - notes.get(i).positionInMeasure() <= CHORD) end++;
            for (int a = first; a < i; a++)
                for (int b = i; b < end; b++)
                    if (notes.get(a).beamCount() == 1 && notes.get(b).beamCount() == 1
                            && WrittenTwoBeatSpans.attachedEighthPair(notes.get(a), notes.get(b), region,
                                    gray, source, width, height, gap)) return true;
        }
        return false;
    }

    private static boolean opticalSustain(List<ScoreNoteEvent> notes, int staff, MeasureRegion region,
            byte[] gray, byte[] source, int width, int height) {
        float position = -1;
        boolean confirmed = false;
        for (var note : lane(notes, staff)) {
            double duration = mixedWrittenDuration(note);
            if (duration < 1.5) continue;
            if (note.positionInMeasure() - position > CHORD) {
                if (position >= 0 && !confirmed) return false;
                position = note.positionInMeasure();
                confirmed = false;
            }
            if (!confirmed)
                confirmed = duration == 1.5 ? physicalDuration(note, region, gray, source, width, height, true)
                        : physicalDuration(note, region, gray, source, width, height, false)
                                && (duration == 2 || physicalDuration(note, region, gray, source, width, height, true));
        }
        return confirmed;
    }

    private static List<LiteralColumn> literalLane(List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests, int staff, boolean shortVoices) {
        if (notes.isEmpty()) return null;
        var positions = new ArrayList<LiteralColumn>();
        for (int i = 0; i < notes.size(); ) {
            var first = notes.get(i);
            double duration = mixedWrittenDuration(first);
            if (!Double.isFinite(duration)) return null;
            float position = first.positionInMeasure();
            do {
                var note = notes.get(i++);
                double value = mixedWrittenDuration(note);
                if (shortVoices) {
                    // Opposed stems can use different values at one attack.
                    if (value != .5 && value != 1) return null;
                    duration = Math.min(duration, value);
                } else if (value != duration) return null;
            } while (i < notes.size() && notes.get(i).positionInMeasure() - position <= CHORD);
            positions.add(new LiteralColumn(position, 0, duration, false));
        }
        for (var rest : rests)
            if (rest.staffIndex() == staff)
                positions.add(new LiteralColumn(rest.positionInMeasure(), 0, rest.durationBeats(), true));
        positions.sort(Comparator.comparingDouble(LiteralColumn::position));
        double onset = 0;
        float previous = -1;
        for (int i = 0; i < positions.size(); i++) {
            var column = positions.get(i);
            if (column.position() - previous <= CHORD) return null;
            positions.set(i, new LiteralColumn(column.position(), onset, column.duration(), column.rest()));
            onset += column.duration();
            previous = column.position();
        }
        return onset == 3 ? positions : null;
    }

    private static boolean closesNearDivider(List<LiteralColumn> columns) {
        return closesNearDivider(columns, 1.30);
    }

    private static boolean closesNearDivider(List<LiteralColumn> columns, double maxMargin) {
        if (columns.size() < 2) return false;
        var spacings = new double[columns.size() - 1];
        for (int i = 0; i < spacings.length; i++) {
            var column = columns.get(i);
            spacings[i] = (columns.get(i + 1).position() - column.position()) / column.duration();
        }
        Arrays.sort(spacings);
        var last = columns.get(columns.size() - 1);
        double remaining = (1 - last.position()) / (last.duration() * spacings[spacings.length / 2]);
        return remaining >= .40 && remaining <= maxMargin;
    }


    private enum MixedClosure { NONE, HALF_AND_QUARTER, SHORT_DOTTED }

    /** A complete row can combine long attacks, short rests and independent chord voices. */
    private static boolean mixedWrittenRow(List<MeasureRegion> regions, List<List<ScoreNoteEvent>> bars,
            List<ScoreRestEvent> rests, float[] spans, int start, int end, byte[] gray, byte[] source,
            int width, int height) {
        boolean upperLong = false, lowerLong = false;
        int pairedMixed = 0;
        boolean writtenRest = false;
        for (int b = start; b < end; b++) {
            final int barIndex = b;
            var region = regions.get(b);
            if (spans[b] != 4 || bars.get(b).stream().anyMatch(n -> n.staffCount() != 2
                    || n.staffIndex() < 0 || n.staffIndex() > 1 || n.crossStaffBeam()
                    || n.kind() != ScoreNoteEvent.Kind.PITCHED
                    || n.visualSize() != ScoreNoteEvent.VisualSize.FULL || n.tupletDivisor() != 1
                    || (n.articulations() & NoteOrnament.GRACE) != 0
                    || NoteOrnament.tremoloBeams(n.articulations()) != 0)) return false;
            var barRests = rests.stream().filter(r -> r.measureIndex() == barIndex).toList();
            if (barRests.stream().anyMatch(r -> r.kind() != ScoreRestEvent.Kind.LITERAL
                    || r.staffCount() != 2 || r.staffIndex() < 0 || r.staffIndex() > 1
                    || r.durationBeats() != .25)) return false;
            var proof = new MixedClosure[2];
            for (int staff = 0; staff < 2; staff++) {
                final int staffIndex = staff;
                var staffRests = barRests.stream().filter(r -> r.staffIndex() == staffIndex).toList();
                proof[staff] = mixedWrittenLane(lane(bars.get(b), staff), staffRests, region,
                        gray, source, width, height);
                writtenRest |= proof[staff] == MixedClosure.SHORT_DOTTED && !staffRests.isEmpty();
            }
            if (proof[0] == MixedClosure.NONE && proof[1] == MixedClosure.NONE) return false;
            upperLong |= proof[0] == MixedClosure.HALF_AND_QUARTER;
            lowerLong |= proof[1] == MixedClosure.HALF_AND_QUARTER;
            if (proof[0] == MixedClosure.SHORT_DOTTED && proof[1] == MixedClosure.SHORT_DOTTED)
                pairedMixed++;
            float cut = b + 1 < end ? (region.right() + regions.get(b + 1).left()) * .5f
                    : region.right();
            if (!separator(region, cut, gray, source, width, height)
                    && (b + 1 < end || !separator(region, cut + .012f, gray, source, width, height)))
                return false;
        }
        return upperLong && lowerLong && pairedMixed >= 2 && writtenRest;
    }

    private static MixedClosure mixedWrittenLane(List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests,
            MeasureRegion bar, byte[] gray, byte[] source, int width, int height) {
        if (notes.size() < 2 || notes.get(0).positionInMeasure() > .22f
                || rests.size() > 1 || notes.stream().anyMatch(n -> n.leadingRestBeats() != 0))
            return MixedClosure.NONE;
        var columns = new ArrayList<List<ScoreNoteEvent>>(4);
        for (int i = 0; i < notes.size(); ) {
            int start = i++;
            while (i < notes.size() && notes.get(i).positionInMeasure()
                    - notes.get(start).positionInMeasure() <= CHORD) i++;
            columns.add(notes.subList(start, i));
            if (columns.size() > 4) return MixedClosure.NONE;
        }
        if (columns.size() == 2 && rests.isEmpty()) {
            double first = shortestWritten(columns.get(0)), second = shortestWritten(columns.get(1));
            if ((first == 1 && second == 2 || first == 2 && second == 1)
                    && columns.get(0).stream().allMatch(n -> mixedWrittenDuration(n) == first)
                    && columns.get(1).stream().allMatch(n -> mixedWrittenDuration(n) == second)
                    && columns.get(1).get(0).positionInMeasure() >= .26f
                    && (first == 2 ? columns.get(0) : columns.get(1)).stream().anyMatch(
                            n -> physicalDuration(n, bar, gray, source, width, height, false)))
                return MixedClosure.HALF_AND_QUARTER;
        }
        if (columns.size() != 4 || columns.get(3).get(0).positionInMeasure() < .65f) return MixedClosure.NONE;
        double first = shortestWritten(columns.get(0)), second = shortestWritten(columns.get(1));
        boolean hasRest = rests.size() == 1;
        if (first + second + (hasRest ? .25 : 0) != 1
                || first < .5 || first > .75 || second < .25 || second > .5
                || shortestWritten(columns.get(3)) != .5) return MixedClosure.NONE;
        if (hasRest && (rests.get(0).positionInMeasure() <= columns.get(0).get(0).positionInMeasure()
                || rests.get(0).positionInMeasure() >= columns.get(1).get(0).positionInMeasure()))
            return MixedClosure.NONE;
        for (var note : columns.get(2)) {
            if (mixedWrittenDuration(note) == 1.5
                    && physicalDuration(note, bar, gray, source, width, height, true)) return MixedClosure.SHORT_DOTTED;
        }
        return MixedClosure.NONE;
    }

    private static double shortestWritten(List<ScoreNoteEvent> notes) {
        double shortest = Double.POSITIVE_INFINITY;
        for (var note : notes) shortest = Math.min(shortest, mixedWrittenDuration(note));
        return shortest;
    }

    private static double mixedWrittenDuration(ScoreNoteEvent note) {
        if (note.augmentationDots() > 1 || note.beamCount() > 2) return Double.NaN;
        double base = note.beamCount() == 0 ? note.unbeamedDurationBeats()
                : note.beamCount() == 1 ? .5 : .25;
        return base <= 0 || base > 2 ? Double.NaN : base * (note.augmentationDots() == 1 ? 1.5 : 1);
    }

    private static boolean physicalDuration(ScoreNoteEvent note, MeasureRegion bar,
            byte[] gray, byte[] source, int width, int height, boolean dotted) {
        if (note.stemDirection() == 0) return false;
        float gap = (bar.bottom() - bar.top()) * height / 20;
        float x = (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * width;
        float y = note.pageY() * height;
        if (gap < 10 || gap > 27) return false;
        if (!dotted) return PrintedCadenceDurations.hollowPocket(gray, width, height, x, y, gap)
                && PrintedCadenceDurations.hollowPocket(source, width, height, x, y, gap);
        var a = WrappedTripletDotInk.singleAugmentationCore(gray, width, height, x, y, bar.right() * width, gap);
        var b = WrappedTripletDotInk.singleAugmentationCore(source, width, height, x, y, bar.right() * width, gap);
        return a != null && b != null && Math.abs(a.x() - b.x()) <= gap * .18f
                && Math.abs(a.y() - b.y()) <= gap * .18f;
    }

    /** A final, fermata-marked attack may write fewer beats than the surrounding meter. */
    private static void applyTerminalDottedHalf(ScorePageInterpretation score, byte[] gray, byte[] source,
            int width, int height, float[] spans) {
        int last = spans.length - 1;
        if (last < 1 || spans[last] != 4 || spans[last - 1] != 4) return;
        var bar = score.measures().get(last);
        var previous = score.measures().get(last - 1);
        if (!sameRow(previous, bar) || score.rests().stream().anyMatch(r -> r.measureIndex() == last))
            return;
        var notes = score.notes().stream().filter(n -> n.measureIndex() == last).toList();
        if (notes.stream().anyMatch(n -> n.staffCount() != 2 || n.staffIndex() < 0 || n.staffIndex() > 1
                || n.kind() != ScoreNoteEvent.Kind.PITCHED || n.visualSize() != ScoreNoteEvent.VisualSize.FULL
                || n.crossStaffBeam() || n.tiedFromPrevious() || n.stemDirection() == 0
                || n.tupletDivisor() != 1 || (n.articulations() & NoteOrnament.GRACE) != 0
                || n.beamCount() != 0 || n.unbeamedDurationBeats() != 2 || literal(n) != 3))
            return;
        var upper = lane(notes, 0);
        var lower = lane(notes, 1);
        if (upper.size() < 2 || lower.size() < 2) return;
        float gap = (bar.bottom() - bar.top()) * height / 20;
        float barWidth = (bar.right() - bar.left()) * width;
        float first = Math.min(upper.get(0).positionInMeasure(), lower.get(0).positionInMeasure());
        float finalHead = Math.max(upper.get(upper.size() - 1).positionInMeasure(),
                lower.get(lower.size() - 1).positionInMeasure());
        if (gap < 6 || gap > 30 || (finalHead - first) * barWidth > gap * .33f
                || first * barWidth < gap * 1.55f || (1 - finalHead) * barWidth < gap * 2)
            return;
        boolean fermata = score.expressiveEvents().stream().anyMatch(e -> e.staffIndex() == 0
                && ScoreFermataDetector.owns(e)
                && ScoreFermataDetector.targetIndices(score, e).stream()
                        .anyMatch(i -> score.notes().get(i).measureIndex() == last));
        if (!fermata) return;
        float leftRule = (previous.right() + bar.left()) * .5f;
        if (!separator(bar, leftRule, gray, source, width, height)) return;
        if (!terminalLane(upper, bar, gray, source, width, height, gap, first, true)
                || !terminalLane(lower, bar, gray, source, width, height, gap, first, false)) return;
        spans[last] = 3;
    }

    private static boolean terminalLane(List<ScoreNoteEvent> lane, MeasureRegion bar, byte[] gray,
            byte[] source, int width, int height, float gap, float first, boolean requireOpeningSilence) {
        for (var note : lane) {
            float x = (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * width;
            float y = note.pageY() * height;
            float bottom = y + note.staffStep() * gap * .5f;
            float right = bar.right() * width;
            var a = PrintedDirectionStaff.printedRules(gray, width, height, x + 2 * gap, bottom, gap);
            var b = PrintedDirectionStaff.printedRules(source, width, height, x + 2 * gap, bottom, gap);
            if (a == null || b == null || Math.abs(a[0] - b[0]) > gap * .2f
                    || Math.abs(a[1] - b[1]) > gap * .08f
                    || !PrintedCadenceDurations.hollowPocket(gray, width, height, x, y, a[1])
                    || !PrintedCadenceDurations.hollowPocket(source, width, height, x, y, b[1])) continue;
            var effectiveDot = WrappedTripletDotInk.dottedHalfCore(gray, width, height, x, y, right, a[1]);
            var originalDot = WrappedTripletDotInk.dottedHalfCore(source, width, height, x, y, right, b[1]);
            if (effectiveDot == null || originalDot == null
                    || Math.abs(effectiveDot.x() - originalDot.x()) > gap * .18f
                    || Math.abs(effectiveDot.y() - originalDot.y()) > gap * .18f) continue;
            if (!PrintedBarlineStyles.terminalRule(gray, width, height, right, a)
                    || !PrintedBarlineStyles.terminalRule(source, width, height, right, b)) return false;
            if (!requireOpeningSilence) return true;
            float attack = (bar.left() + first * (bar.right() - bar.left())) * width;
            return clearOpening(gray, width, height, bar.left() * width, attack, a)
                    && clearOpening(source, width, height, bar.left() * width, attack, b);
        }
        return false;
    }

    private static boolean clearOpening(byte[] gray, int width, int height,
            float left, float attack, float[] rails) {
        float bottom = rails[0], gap = rails[1];
        int start = Math.max(0, Math.round(left + gap * .18f));
        int end = Math.min(width - 1, Math.round(attack - gap * .85f));
        if (end - start < gap * .65f) return false;
        int top = Math.max(0, Math.round(bottom - gap * 4.6f));
        int last = Math.min(height - 1, Math.round(bottom + gap * .6f));
        int inkRun = Math.max(3, Math.round(gap * .23f));
        for (int x = start; x <= end; x++) {
            int run = 0;
            for (int y = top; y <= last; y++) {
                float line = (bottom - y) / gap;
                if (line >= -.16f && line <= 4.16f && Math.abs(line - Math.round(line)) <= .16f
                        || (gray[y * width + x] & 255) >= 175) run = 0;
                else if (++run >= inkRun) return false;
            }
        }
        return true;
    }

    private static boolean qualifies(List<MeasureRegion> regions, List<List<ScoreNoteEvent>> bars,
            boolean[][] rests, float[] spans, int start, int end,
            byte[] gray, byte[] source, int width, int height) {
        boolean pairedSustain = false;
        for (int i = start; i < end; i++) {
            if (spans[i] != 4 || bars.get(i).stream().anyMatch(n -> n.staffCount() != 2
                    || n.crossStaffBeam() || n.kind() != ScoreNoteEvent.Kind.PITCHED
                    || n.visualSize() != ScoreNoteEvent.VisualSize.FULL
                    || n.tupletDivisor() != 1 || (n.articulations() & NoteOrnament.GRACE) != 0))
                return false;
            var notes = bars.get(i);
            var bar = regions.get(i);
            var upper = lane(notes, 0);
            var lower = lane(notes, 1);
            boolean closesUpper = !rests[i][0] && closes(upper);
            boolean closesLower = !rests[i][1] && closes(lower);
            if (!closesUpper && !closesLower && !(i == end - 1
                    && !rests[i][0] && !rests[i][1]
                    && terminalChord(upper, lower, bar, regions.get(i - 1), width, height))) return false;
            if (closesUpper && closesLower && !pairedSustain)
                pairedSustain = supportsSustain(lower, bar, gray, source, width, height)
                        || supportsSustain(upper, bar, gray, source, width, height);
        }
        if (!pairedSustain) return false;

        for (int i = start; i < end - 1; i++) {
            var left = regions.get(i);
            var right = regions.get(i + 1);
            float cut = (left.right() + right.left()) * .5f;
            if (!separator(left, cut, gray, source, width, height)) return false;
        }
        var last = regions.get(end - 1);
        return separator(last, last.right(), gray, source, width, height)
                || separator(last, last.right() + .012f, gray, source, width, height);
    }

    static boolean sameRow(MeasureRegion one, MeasureRegion two) {
        float height = Math.min(one.bottom() - one.top(), two.bottom() - two.top());
        return two.left() > one.right() && two.left() - one.right() < .03f
                && Math.abs(two.top() - one.top()) <= height * .15f
                && Math.abs(two.bottom() - one.bottom()) <= height * .15f;
    }

    static boolean separator(MeasureRegion region, float cut, byte[] gray, byte[] source,
            int width, int height) {
        return cut < 1 && PrintedMeasureBoundaryEvidence.printedBarline(region, cut, gray, width, height)
                && PrintedMeasureBoundaryEvidence.printedBarline(region, cut, source, width, height);
    }

    private static List<ScoreNoteEvent> lane(List<ScoreNoteEvent> notes, int staff) {
        return notes.stream().filter(n -> n.staffIndex() == staff)
                .sorted(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure)).toList();
    }

    private static boolean closes(List<ScoreNoteEvent> notes) {
        if (notes.size() < 3 || notes.get(0).positionInMeasure() > .22f
                || notes.get(notes.size() - 1).positionInMeasure() < .64f) return false;
        double beats = 0;
        int attacks = 0;
        for (int i = 0; i < notes.size(); ) {
            float position = notes.get(i).positionInMeasure();
            double advance = Double.POSITIVE_INFINITY;
            do {
                double value = literal(notes.get(i++));
                if (!Double.isFinite(value)) return false;
                advance = Math.min(advance, value);
            } while (i < notes.size() && notes.get(i).positionInMeasure() - position <= CHORD);
            beats += advance;
            attacks++;
        }
        return attacks >= 3 && beats == 3;
    }

    private static double literal(ScoreNoteEvent note) {
        if (note.leadingRestBeats() != 0 || note.followingRestBeats() != 0
                || NoteOrnament.tremoloBeams(note.articulations()) != 0) return Double.NaN;
        if (note.beamCount() == 1 && note.augmentationDots() == 0) return .5;
        if (note.beamCount() != 0 || note.augmentationDots() > 1
                || (note.unbeamedDurationBeats() != 1 && note.unbeamedDurationBeats() != 2))
            return Double.NaN;
        return note.unbeamedDurationBeats() * (note.augmentationDots() == 0 ? 1 : 1.5);
    }

    private static boolean terminalChord(List<ScoreNoteEvent> upper, List<ScoreNoteEvent> lower,
            MeasureRegion bar, MeasureRegion previous, int width, int height) {
        float span = bar.right() - bar.left();
        if (upper.size() < 2 || lower.size() < 2 || span > (previous.right() - previous.left()) * .6f)
            return false;
        float tolerance = (bar.bottom() - bar.top()) * height * .017f / (width * span);
        return hollowChord(upper, tolerance) && hollowChord(lower, tolerance)
                && Math.abs(upper.get(0).positionInMeasure() - lower.get(0).positionInMeasure()) <= tolerance;
    }

    private static boolean hollowChord(List<ScoreNoteEvent> notes, float tolerance) {
        float position = notes.get(0).positionInMeasure();
        return notes.stream().allMatch(note -> note.positionInMeasure() - position <= tolerance
                    && literal(note) >= 2)
                && notes.stream().anyMatch(note -> literal(note) == 3);
    }

    private static boolean supportsSustain(List<ScoreNoteEvent> lane, MeasureRegion bar,
            byte[] gray, byte[] source, int width, int height) {
        float opening = lane.get(0).positionInMeasure();
        float expectedGap = (bar.bottom() - bar.top()) * height / 20;
        if (expectedGap < 10 || expectedGap > 27) return false;
        for (var note : lane) {
            if (note.positionInMeasure() - opening > CHORD) break;
            if (literal(note) != 3 || note.stemDirection() == 0
                    || lane.stream().noneMatch(other -> Math.abs(other.positionInMeasure()
                            - note.positionInMeasure()) <= CHORD && literal(other) <= 1
                            && other.stemDirection() == -note.stemDirection())) continue;

            float x = (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * width;
            float y = note.pageY() * height;
            float expectedBottom = y + note.staffStep() * expectedGap * .5f;
            float sample = x + 2 * expectedGap;
            var a = PrintedDirectionStaff.printedRules(gray, width, height, sample, expectedBottom, expectedGap);
            var b = PrintedDirectionStaff.printedRules(source, width, height, sample, expectedBottom, expectedGap);
            if (a == null || b == null || Math.abs(a[0] - b[0]) > expectedGap * .2f
                    || Math.abs(a[1] - b[1]) > expectedGap * .08f
                    || !PrintedCadenceDurations.hollowPocket(gray, width, height, x, y, a[1])
                    || !PrintedCadenceDurations.hollowPocket(source, width, height, x, y, b[1])) continue;
            float close = bar.right() * width;
            var dot = WrappedTripletDotInk.dottedHalfCore(gray, width, height, x, y, close, a[1]);
            var original = WrappedTripletDotInk.dottedHalfCore(source, width, height, x, y, close, b[1]);
            if (dot != null && original != null && Math.abs(dot.x() - original.x()) <= a[1] * .18f
                    && Math.abs(dot.y() - original.y()) <= a[1] * .18f) return true;
        }
        return false;
    }
}
