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

/** Independent written clock for a sixteenth-rest-led eighth and two descending sixteenth runs. */
final class RestLedMixedBeamRun {
    static final double SPAN = 2.25;
    private static final List<Integer> OPENING_RAILS = List.of(1, 3, 3);
    private static final List<Integer> ENDING_RAILS = List.of(3, 3);
    private static final int[] RAILS = {1, 2, 2, 0, 2, 2};

    private RestLedMixedBeamRun() {}

    private record Run(List<List<Integer>> columns, int rest) {
        List<Integer> notes() { return columns.stream().flatMap(List::stream).toList(); }
    }
    private record Beam(List<List<Integer>> columns, List<Integer> rails) {}

    static ScorePageInterpretation capture(ScorePageInterpretation score, byte[] prepared,
            byte[] original, int width, int height, int page) {
        if (prepared == null || original == null || page < 0 || width < 1 || height < 1
                || prepared.length != (long) width * height || original.length != prepared.length)
            return score;
        var leading = captureLeadingRest(score, prepared, original, width, height, page);
        var paired = capturePairAndTrio(leading, prepared, original, width, height, page);
        return OctavesBeforeDottedRest.capture(paired, prepared, original, width, height, page);
    }

    private static ScorePageInterpretation captureLeadingRest(ScorePageInterpretation score, byte[] prepared,
            byte[] original, int width, int height, int page) {
        var runs = runs(score, 1);
        var chordRuns = runs(score, .25);
        for (var entry : chordRuns.entrySet())
            if (entry.getValue().columns().get(5).size() == 2) runs.put(entry.getKey(), entry.getValue());
        if (runs.isEmpty()) return score;
        var source = score.beamSource();
        var groups = new ArrayList<>(source.groups());
        var origins = new ArrayList<>(source.noteOrigins());
        var used = new HashSet<ScoreBeamSource.Anchor>();
        var ids = new HashSet<String>();
        for (var g : groups) {
            ids.add(g.id());
            g.columns().forEach(c -> used.addAll(c.members()));
        }
        source.detachedColumns().forEach(c -> used.addAll(c.members()));
        origins.forEach(origin -> origin.ifPresent(used::add));
        var notes = new ArrayList<>(score.notes());
        var rests = new ArrayList<>(score.rests());
        var changedNotes = new HashSet<Integer>();
        var changedRests = new HashSet<Integer>();
        for (var entry : runs.entrySet()) {
            var r = entry.getValue();
            var bar = score.measures().get(entry.getKey());
            float gap = gap(notes, r.notes(), height);
            if (!Float.isFinite(gap) || r.notes().stream().anyMatch(i ->
                    origins.get(i).isPresent() || used.contains(new ScoreBeamSource.Anchor(page, i)))) continue;
            var first = r.columns().subList(0, 4);
            var last = r.columns().subList(4, 7);
            if (ids.contains(id(page, first)) || ids.contains(id(page, last))) continue;
            var rest = rests.get(r.rest());
            float rx = x(bar, rest.positionInMeasure(), width), ry = rest.pageY() * height;
            if (!RawBeamedTwoBulbRests.provesDetachedUndottedSixteenth(prepared, original, width, height,
                    rx, ry, rest.pageHeight() * height, gap)
                    || !provesRails(bar, notes, r.columns(), original, width, height, gap)
                    || prepared != original && !provesRails(bar, notes, r.columns(), prepared, width, height, gap))
                continue;
            groups.add(group(page, first, OPENING_RAILS, origins));
            groups.add(group(page, last, ENDING_RAILS, origins));
            int note = first.get(0).get(0);
            notes.set(note, notes.get(note).withLeadingRest(.25f));
            rests.set(r.rest(), new ScoreRestEvent(rest.measureIndex(), rest.positionInMeasure(),
                    rest.pageY(), rest.pageHeight(), rest.staffIndex(), rest.staffCount(), .25));
            changedNotes.add(note);
            changedRests.add(r.rest());
            if (last.get(2).size() == 2)
                recoverTiedLedgerOctaves(score.measures(), notes, entry.getKey(), last.get(2),
                        prepared, original, width, height, gap);
        }
        if (changedNotes.isEmpty()) return score;
        var context = score.clockContextSource().withoutNoteObservations(changedNotes);
        var retained = new ScoreClockContextSource(context.origin(), context.noteCount(), context.measureCount(),
                context.restCount(), context.partWords(), context.numbers(), context.meters(),
                context.printedValues(), context.glyphLedgers(), context.restValues().stream()
                        .filter(r -> !changedRests.contains(r.restIndex())).toList(),
                context.voiceGroups(), context.syncAnchors(), context.missing());
        return score.withNotes(notes, IntStream.range(0, notes.size()).boxed().toList())
                .withRests(rests).withBeamSource(new ScoreBeamSource(groups, source.detachedColumns(), origins))
                .withClockContextSource(retained);
    }

    private record LedgerOctave(int lower, int upper) {}

    private static void recoverTiedLedgerOctaves(List<MeasureRegion> measures, List<ScoreNoteEvent> notes,
            int measure, List<Integer> ending, byte[] gray, byte[] raw, int width, int height, float gap) {
        if (measure + 1 >= measures.size()) return;
        var tail = ledgerOctave(notes, ending, false);
        if (tail == null) return;
        var opening = new ArrayList<Integer>();
        for (int i = 0; i < notes.size(); i++) {
            var n = notes.get(i);
            if (n.measureIndex() == measure + 1 && n.staffCount() == 2 && n.staffIndex() == 0
                    && n.positionInMeasure() <= .13f) opening.add(i);
        }
        if (opening.size() != 2) return;
        var head = ledgerOctave(notes, opening, true);
        if (head == null) return;
        var endingLow = notes.get(tail.lower());
        var openingLow = notes.get(head.lower());
        if (endingLow.clefBottomDiatonic() != openingLow.clefBottomDiatonic()
                || Math.abs(endingLow.pageY() - openingLow.pageY()) * height > .35f * gap
                || !ledgerOctaveInk(measures.get(measure), notes, tail, gray, raw, width, height, gap)
                || !ledgerOctaveInk(measures.get(measure + 1), notes, head, gray, raw, width, height, gap)) return;
        notes.set(tail.upper(), notes.get(tail.upper()).withStaffStep(endingLow.staffStep() + 7));
        notes.set(head.upper(), notes.get(head.upper()).withStaffStep(openingLow.staffStep() + 7));
    }

    private static LedgerOctave ledgerOctave(List<ScoreNoteEvent> notes, List<Integer> column, boolean tied) {
        int a = column.get(0), b = column.get(1);
        int lower = notes.get(a).pageY() > notes.get(b).pageY() ? a : b;
        int upper = lower == a ? b : a;
        var low = notes.get(lower);
        var high = notes.get(upper);
        if (low.staffStep() != 8 || high.staffStep() != low.staffStep() + 8
                || Math.abs(low.positionInMeasure() - high.positionInMeasure()) > .013f
                || low.clefBottomDiatonic() != high.clefBottomDiatonic()
                || !ledgerOctaveOwner(low, tied) || !ledgerOctaveOwner(high, tied)) return null;
        return new LedgerOctave(lower, upper);
    }

    private static boolean ledgerOctaveOwner(ScoreNoteEvent note, boolean tied) {
        return note.kind() == ScoreNoteEvent.Kind.PITCHED && note.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && note.stemDirection() == -1 && note.beamCount() == 2 && note.tiedFromPrevious() == tied
                && note.boundaryTies() == 0 && !note.crossStaffBeam() && note.octaveShift() == 0
                && note.augmentationDots() == 0 && note.writtenAccidental() == ScoreNoteEvent.ACCIDENTAL_FROM_KEY
                && (note.articulations() & NoteOrnament.GRACE) == 0;
    }

    private static boolean ledgerOctaveInk(MeasureRegion bar, List<ScoreNoteEvent> notes, LedgerOctave pair,
            byte[] gray, byte[] raw, int width, int height, float gap) {
        var column = List.of(pair.lower(), pair.upper());
        var high = notes.get(pair.upper());
        float x = x(bar, high.positionInMeasure(), width), y = high.pageY() * height;
        float top = notes.get(pair.lower()).pageY() * height;
        return stemColumn(bar, notes, column, raw, width, height, gap) != null
                && LedgerSpacePhase.provesSpaceAboveThreeLedgers(raw, width, height, x, y, top, gap)
                && (raw == gray || stemColumn(bar, notes, column, gray, width, height, gap) != null
                    && LedgerSpacePhase.provesSpaceAboveThreeLedgers(gray, width, height, x, y, top, gap));
    }

    private static String id(int page, List<List<Integer>> owners) {
        return "printed-beam:" + page + ":" + owners.get(0).get(0);
    }

    private static ScoreBeamSource.Group group(int page, List<List<Integer>> owners, List<Integer> rails,
            List<Optional<ScoreBeamSource.Anchor>> origins) {
        var columns = new ArrayList<ScoreBeamSource.Column>(owners.size());
        for (var column : owners) {
            var anchors = new ArrayList<ScoreBeamSource.Anchor>(column.size());
            for (int i : column) {
                var anchor = new ScoreBeamSource.Anchor(page, i);
                origins.set(i, Optional.of(anchor));
                anchors.add(anchor);
            }
            columns.add(new ScoreBeamSource.Column(anchors));
        }
        return new ScoreBeamSource.Group(id(page, owners), columns, rails, List.of());
    }

    private static final List<Integer> PAIR_RAILS = List.of(3);
    private static final List<Integer> TRIO_RAILS = List.of(3, 3);
    private static final List<Integer> CLOSE_RAIL = List.of(1);
    private static final ScoreBeamSource.Hook CLOSE_HOOK =
            new ScoreBeamSource.Hook(1, 2, ScoreBeamSource.Direction.BACKWARD);
    private static final double[] PAIR_AND_TRIO_ONSETS = {.25, .5, .75, 1, 1.25, 1.5, 2};

    /** Two sixteenths, three sixteenths, then a hooked eighth-sixteenth ending. */
    private static Map<Integer, Run> pairAndTrioRuns(ScorePageInterpretation score) {
        var result = new HashMap<Integer, Run>();
        var rests = new HashMap<Integer, Integer>();
        for (int i = 0; i < score.rests().size(); i++) {
            var rest = score.rests().get(i);
            if (rest.staffIndex() != 0 || rest.staffCount() != 2) continue;
            boolean opening = rest.kind() == ScoreRestEvent.Kind.LITERAL
                    && rest.durationBeats() == .25 && rest.positionInMeasure() <= .075f;
            rests.merge(rest.measureIndex(), opening ? i : -1, (prior, other) -> -1);
        }
        var lanes = new HashMap<Integer, List<Integer>>();
        for (int i = 0; i < score.notes().size(); i++) {
            var note = score.notes().get(i);
            if (note.staffIndex() == 0 && note.staffCount() == 2
                    && rests.getOrDefault(note.measureIndex(), -1) >= 0)
                lanes.computeIfAbsent(note.measureIndex(), m -> new ArrayList<>(8)).add(i);
        }
        for (var entry : lanes.entrySet()) {
            int measure = entry.getKey();
            if (measure <= 0 || measure >= score.measures().size()) continue;
            var indices = entry.getValue();
            if (indices.size() != 8) continue;
            var notes = score.notes();
            indices.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
            var grace = notes.get(indices.get(3));
            if ((grace.articulations() & NoteOrnament.GRACE) == 0 || grace.beamCount() != 1) continue;
            indices.remove(3);
            var rest = score.rests().get(rests.get(measure));
            var first = notes.get(indices.get(0));
            if (first.leadingRestBeats() != .25f
                    || first.positionInMeasure() - rest.positionInMeasure() < .10f
                    || first.positionInMeasure() - rest.positionInMeasure() > .21f
                    || notes.get(indices.get(6)).positionInMeasure() < .84f) continue;
            boolean proved = true;
            for (int i = 0; i < indices.size(); i++) {
                var n = notes.get(indices.get(i));
                var before = notes.get(indices.get(Math.max(0, i - 1)));
                float advance = n.positionInMeasure() - before.positionInMeasure();
                if (n.kind() != ScoreNoteEvent.Kind.PITCHED || n.visualSize() != ScoreNoteEvent.VisualSize.FULL
                        || n.stemDirection() != -1 || n.crossStaffBeam() || n.boundaryTies() != 0
                        || n.clefBottomDiatonic() != first.clefBottomDiatonic()
                        || n.augmentationDots() != 0 || n.tupletDivisor() != 1 || n.tupletNormalNotes() != 1
                        || n.followingRestBeats() != 0 || i > 0 && n.leadingRestBeats() != 0
                        || n.beamCount() != (i == 5 ? 1 : 2)
                        || n.tiedFromPrevious() != (i == 2)
                        || i == 2 && before.staffStep() != n.staffStep()
                        || n.articulations() != 0 || i > 0 && (advance < .075f || advance > .225f)) {
                    proved = false;
                    break;
                }
            }
            if (proved) result.put(measure, new Run(indices.stream().map(List::of).toList(), rests.get(measure)));
        }
        return result;
    }

    private static ScorePageInterpretation capturePairAndTrio(ScorePageInterpretation score,
            byte[] prepared, byte[] original, int width, int height, int page) {
        var runs = pairAndTrioRuns(score);
        if (runs.isEmpty()) return score;
        var source = score.beamSource();
        var groups = new ArrayList<>(source.groups());
        var origins = new ArrayList<>(source.noteOrigins());
        for (var entry : runs.entrySet()) {
            var run = entry.getValue();
            if (run.notes().stream().anyMatch(i -> origins.get(i).isPresent())) continue;
            var bar = score.measures().get(entry.getKey());
            var first = score.notes().get(run.columns().get(0).get(0));
            var second = score.notes().get(run.columns().get(1).get(0));
            float gap = (first.pageY() - second.pageY()) * height * 2
                    / (second.staffStep() - first.staffStep());
            if (!(gap >= 12 && gap <= 24)
                    || !RawBeamedTwoBulbRests.provesRetainedBarlineSixteenth(
                            score.rests().get(run.rest()), bar, first, prepared, original, width, height, gap))
                continue;
            if (!provesPairAndTrioRails(bar, score.notes(), run, original, width, height, gap)
                    || original != prepared
                            && !provesPairAndTrioRails(bar, score.notes(), run, prepared, width, height, gap))
                continue;
            var columns = run.columns();
            groups.add(group(page, columns.subList(0, 2), PAIR_RAILS, origins));
            groups.add(group(page, columns.subList(2, 5), TRIO_RAILS, origins));
            var closing = group(page, columns.subList(5, 7), CLOSE_RAIL, origins);
            groups.add(new ScoreBeamSource.Group(
                    closing.id(), closing.columns(), CLOSE_RAIL, List.of(CLOSE_HOOK)));
        }
        return groups.size() == source.groups().size() ? score
                : score.withBeamSource(new ScoreBeamSource(groups, source.detachedColumns(), origins));
    }

    private static boolean provesPairAndTrioRails(MeasureRegion bar, List<ScoreNoteEvent> notes,
            Run run, byte[] ink, int width, int height, float gap) {
        var stems = new PairedTremoloInk.Stem[7];
        for (int i = 0; i < stems.length; i++) {
            var n = notes.get(run.columns().get(i).get(0));
            stems[i] = stem(bar, n, ink, width, height, gap);
            if (stems[i] == null && (i == 2 || i == 3))
                stems[i] = PairedTremoloInk.stem(ink, width, height,
                        x(bar, n.positionInMeasure(), width), n.pageY() * height, gap, -1, 205);
            if (stems[i] == null) return false;
        }
        for (int i : new int[] {0, 2, 3})
            if (!OpposedSixteenthVoice.doubleRails(ink, width, height, gap, -1,
                    stems, i, i + 1, 2f, .67f, 150)) return false;
        for (int i : new int[] {1, 4})
            if (OpposedOpeningChordVoices.rail(ink, width, height, stems[i], stems[i + 1], gap, -1, 1)
                    || OpposedSixteenthVoice.doubleRails(ink, width, height, gap, -1,
                            stems, i, i + 1, 2f, .67f, 150)) return false;
        return OpposedOpeningChordVoices.rail(ink, width, height, stems[5], stems[6], gap, -1, 1)
                && !OpposedOpeningChordVoices.rail(ink, width, height, stems[5], stems[6], gap, -1, 2)
                && shortBackwardHook(ink, width, height, stems[6], gap);
    }

    private static boolean shortBackwardHook(byte[] ink, int width, int height,
            PairedTremoloInk.Stem stem, float gap) {
        int end = stem.endY(), x = stem.x();
        int top = Math.round(end - 1.75f * gap), bottom = Math.round(end - .69f * gap);
        if (top < 0 || bottom >= height || x - gap < 0 || x + gap >= width) return false;
        for (int y = top; y + .36f * gap <= bottom; y++) {
            boolean thick = true;
            for (int col = Math.round(x - .64f * gap); col <= Math.round(x - .35f * gap) && thick; col++)
                for (int row = y; row <= y + Math.round(.36f * gap); row++)
                    if ((ink[row * width + col] & 255) >= 145) { thick = false; break; }
            if (!thick) continue;
            int right = Math.round(x + .37f * gap), dark = 0;
            for (int row = y; row <= y + Math.round(.36f * gap); row++)
                if ((ink[row * width + right] & 255) < 145) dark++;
            if (dark <= .17f * gap) return true;
        }
        return false;
    }

    private static Map<ScoreNoteEvent, Double> pairAndTrioOnsets(ScorePageInterpretation score) {
        var runs = pairAndTrioRuns(score);
        if (runs.isEmpty()) return Map.of();
        var pairs = new HashSet<List<List<Integer>>>();
        var middles = new HashSet<List<List<Integer>>>();
        var endings = new HashSet<List<List<Integer>>>();
        for (var group : score.beamSource().resolve().groups()) {
            var src = group.source();
            if (src.tupletMark() != null || group.columns().stream().anyMatch(c -> !c.usable())) continue;
            var columns = group.columns().stream().map(c -> c.owners().stream().sorted().toList()).toList();
            if (src.hooks().isEmpty() && src.bridges().equals(PAIR_RAILS)) pairs.add(columns);
            if (src.hooks().isEmpty() && src.bridges().equals(TRIO_RAILS)) middles.add(columns);
            if (src.hooks().equals(List.of(CLOSE_HOOK)) && src.bridges().equals(CLOSE_RAIL)) endings.add(columns);
        }
        var onsets = new IdentityHashMap<ScoreNoteEvent, Double>();
        for (var run : runs.values()) {
            var columns = run.columns();
            if (!pairs.contains(columns.subList(0, 2)) || !middles.contains(columns.subList(2, 5))
                    || !endings.contains(columns.subList(5, 7))) continue;
            for (int i = 0; i < columns.size(); i++)
                onsets.put(score.notes().get(columns.get(i).get(0)), PAIR_AND_TRIO_ONSETS[i]);
        }
        return onsets;
    }





    static Map<ScoreNoteEvent, Double> onsets(ScorePageInterpretation score) {
        if (score.beamSource().groups().isEmpty()) return Map.of();
        var runs = runs(score, .25);
        var trailing = OctavesBeforeDottedRest.onsets(score);

        var beams = new HashSet<Beam>();
        for (var g : score.beamSource().resolve().groups()) {
            if (!g.source().hooks().isEmpty() || g.source().tupletMark() != null
                    || !g.source().bridges().equals(OPENING_RAILS) && !g.source().bridges().equals(ENDING_RAILS))
                continue;
            if (g.columns().stream().anyMatch(c -> !c.usable())) continue;
            beams.add(new Beam(g.columns().stream().map(c -> c.owners().stream().sorted().toList()).toList(),
                    g.source().bridges()));
        }
        var result = new IdentityHashMap<ScoreNoteEvent, Double>();
        for (var run : runs.values()) {
            var columns = run.columns();
            if (!beams.contains(new Beam(columns.subList(0, 4), OPENING_RAILS))
                    || !beams.contains(new Beam(columns.subList(4, 7), ENDING_RAILS))) continue;
            for (int i = 0; i < columns.size(); i++) {
                double onset = i == 0 ? .25 : .75 + (i - 1) * .25;
                for (int owner : columns.get(i)) result.put(score.notes().get(owner), onset);
            }
        }
        result.putAll(trailing);
        result.putAll(pairAndTrioOnsets(score));
        return result;
    }

    /** A complete bass lane corroborates the literal rest and seven beamed attacks through the close. */
    static java.util.Set<Integer> closedChordMeasures(ScorePageInterpretation score) {
        var upper = onsets(score);
        if (upper.isEmpty()) return java.util.Set.of();
        var lower = RepeatedTripleRailBass.onsets(score);
        if (lower.isEmpty()) return java.util.Set.of();
        int firstMeter = score.meterChanges().stream().mapToInt(ScoreMeterChange::measureIndex)
                .min().orElse(score.measures().size());
        var closed = new HashSet<Integer>();
        for (var entry : runs(score, .25).entrySet()) {
            int measure = entry.getKey();
            var run = entry.getValue();
            if (measure == 0 || measure >= Math.min(firstMeter, score.measures().size() - 1)
                    || run.columns().get(5).size() != 2
                    || run.notes().stream().anyMatch(i -> !upper.containsKey(score.notes().get(i)))) continue;
            if (hasClosedBass(score, lower, measure)) closed.add(measure);
        }
        for (var entry : upper.entrySet()) {
            int measure = entry.getKey().measureIndex();
            // The trailing-rest clock alone owns an attack at zero; its literal rest closes the upper voice.
            if (entry.getValue() == 0 && measure > 0 && measure < Math.min(firstMeter, score.measures().size() - 1)
                    && !closed.contains(measure) && hasClosedBass(score, lower, measure)) closed.add(measure);
        }
        for (var entry : pairAndTrioRuns(score).entrySet()) {
            int measure = entry.getKey();
            if (measure >= Math.min(firstMeter, score.measures().size() - 1)) continue;
            if (entry.getValue().notes().stream().allMatch(i -> upper.containsKey(score.notes().get(i)))
                    && hasClosedBass(score, lower, measure)) closed.add(measure);
        }
        return java.util.Set.copyOf(closed);
    }

    private static boolean hasClosedBass(ScorePageInterpretation score, Map<ScoreNoteEvent, Double> lower, int measure) {
        return lower.keySet().stream().filter(n -> n.measureIndex() == measure).count() == 18
                && score.notes().stream().noneMatch(n -> n.measureIndex() == measure
                        && (n.staffCount() != 2 || n.crossStaffBeam()
                            || n.staffIndex() == 1 && !lower.containsKey(n)));
    }

    private static Map<Integer, Run> runs(ScorePageInterpretation score, double restLength) {
        var rests = new HashMap<Integer, Integer>();
        for (int i = 0; i < score.rests().size(); i++) {
            var rest = score.rests().get(i);
            if (rest.staffCount() != 2 || rest.staffIndex() != 0) continue;
            boolean opening = rest.kind() == ScoreRestEvent.Kind.LITERAL && rest.durationBeats() == restLength
                    && rest.positionInMeasure() >= .02f && rest.positionInMeasure() <= .115f;
            rests.merge(rest.measureIndex(), opening ? i : -1, (existing, next) -> -1);
        }
        var upper = new HashMap<Integer, List<Integer>>();
        for (int i = 0; i < score.notes().size(); i++) {
            var n = score.notes().get(i);
            if (n.staffCount() == 2 && n.staffIndex() == 0 && rests.getOrDefault(n.measureIndex(), -1) >= 0)
                upper.computeIfAbsent(n.measureIndex(), m -> new ArrayList<>(7)).add(i);
        }
        var result = new HashMap<Integer, Run>();
        for (var e : upper.entrySet()) {
            int measure = e.getKey();
            var notes = e.getValue();
            if (notes.size() < 7 || notes.size() > 10 || measure < 0 || measure >= score.measures().size()
                    || measure == 0 && score.openingPickup()) continue;
            notes.sort(Comparator.comparingDouble(i -> score.notes().get(i).positionInMeasure()));
            var columns = columns(score.notes(), notes);
            var rest = score.rests().get(rests.get(measure));
            if (!columns.isEmpty() && ordinary(score.notes(), columns, rest))
                result.put(measure, new Run(columns, rests.get(measure)));
        }
        return result;
    }

    private static List<List<Integer>> columns(List<ScoreNoteEvent> notes, List<Integer> owners) {
        var groups = new ArrayList<List<Integer>>();
        float position = -1;
        ScoreNoteEvent grace = null;
        for (int owner : owners) {
            var note = notes.get(owner);
            if ((note.articulations() & NoteOrnament.GRACE) != 0) {
                if (grace != null || note.stemDirection() != 1 || note.beamCount() != 1) return List.of();
                grace = note;
                continue;
            }
            if (note.positionInMeasure() - position > .013f) {
                groups.add(new ArrayList<>());
                position = note.positionInMeasure();
            }
            groups.get(groups.size() - 1).add(owner);
        }
        if (groups.size() != 7) return List.of();
        if (grace != null && (grace.positionInMeasure() <= notes.get(groups.get(1).get(0)).positionInMeasure()
                || grace.positionInMeasure() >= notes.get(groups.get(2).get(0)).positionInMeasure())) return List.of();
        int endingSize = groups.get(5).size();
        if (endingSize < 1 || endingSize > 2 || groups.get(6).size() != endingSize
                || groups.subList(0, 5).stream().anyMatch(group -> group.size() != 1)) return List.of();
        for (var group : groups) group.sort(Integer::compareTo);
        return groups;
    }

    private static boolean ordinary(List<ScoreNoteEvent> notes, List<List<Integer>> columns, ScoreRestEvent rest) {
        var first = notes.get(columns.get(0).get(0));
        float position = first.positionInMeasure();
        if (Math.abs(first.leadingRestBeats() - rest.durationBeats()) > 1e-6
                || position - rest.positionInMeasure() < .07f || position - rest.positionInMeasure() > .17f)
            return false;
        for (int i = 0; i < columns.size(); i++) {
            for (int owner : columns.get(i)) {
                var n = notes.get(owner);
                if (n.kind() != ScoreNoteEvent.Kind.PITCHED || n.visualSize() != ScoreNoteEvent.VisualSize.FULL
                        || n.clefBottomDiatonic() != first.clefBottomDiatonic() || n.stemDirection() != -1
                        || n.beamCount() != (i == 0 ? 1 : 2) || n.boundaryTies() != 0
                        || n.tiedFromPrevious() && (i == 0 || !samePitch(notes, columns.get(i - 1), n.staffStep()))
                        || n.augmentationDots() != 0 || n.followingRestBeats() != 0
                        || i > 0 && n.leadingRestBeats() != 0 || n.crossStaffBeam()
                        || n.tupletDivisor() != 1 || n.tupletNormalNotes() != 1
                        || (n.articulations() & NoteOrnament.GRACE) != 0
                        || NoteOrnament.tremoloBeams(n.articulations()) != 0) return false;
            }
            var n = notes.get(columns.get(i).get(0));
            float advance = n.positionInMeasure() - position;
            if (i == 1 && (advance < .16f || advance > .29f)
                    || i > 1 && (advance < .055f || advance > .16f)) return false;
            position = n.positionInMeasure();
        }
        return position >= .84f && position <= .98f;
    }

    private static boolean samePitch(List<ScoreNoteEvent> notes, List<Integer> column, int step) {
        return column.stream().anyMatch(i -> notes.get(i).staffStep() == step);
    }

    static float x(MeasureRegion bar, float position, int width) {
        return (bar.left() + position * (bar.right() - bar.left())) * width;
    }

    static float gap(List<ScoreNoteEvent> notes, List<Integer> owners, int height) {
        var widths = new ArrayList<Float>();
        for (int i : owners) for (int j : owners) {
            var high = notes.get(i);
            var low = notes.get(j);
            int steps = high.staffStep() - low.staffStep();
            if (steps < 3) continue;
            float estimate = (low.pageY() - high.pageY()) * height * 2 / steps;
            if (estimate >= 12 && estimate <= 25) widths.add(estimate);
        }
        widths.sort(Float::compare);
        return widths.size() < 3 ? Float.NaN : widths.get(widths.size() / 2);
    }

    private static boolean provesRails(MeasureRegion bar, List<ScoreNoteEvent> notes, List<List<Integer>> columns,
            byte[] gray, int width, int height, float gap) {
        PairedTremoloInk.Stem beforePrevious = null, previous = null;
        for (int i = 0; i < columns.size(); i++) {
            var stem = stemColumn(bar, notes, columns.get(i), gray, width, height, gap);
            if (stem == null) return false;
            if (previous != null) {
                int rails = RAILS[i - 1];
                if (rails > 0 && !OpposedOpeningChordVoices.rail(gray, width, height, previous, stem, gap, -1, rails)) {
                    if (i != 3 || columns.get(5).size() != 2) return false;
                    stem = shortenedTerminal(beforePrevious, previous, stem, gap);
                    if (stem == null || !OpposedOpeningChordVoices.rail(gray, width, height, previous, stem, gap, -1, rails))
                        return false;
                }
                if (rails == 0 && (OpposedOpeningChordVoices.rail(gray, width, height, previous, stem, gap, -1, 1)
                        || OpposedOpeningChordVoices.rail(gray, width, height, previous, stem, gap, -1, 2)
                        || BeamInkConnectivity.connected(gray, width, height, previous.x(), previous.endY(),
                                stem.x(), stem.endY(), gap))) return false;
            }
            beforePrevious = previous;
            previous = stem;
        }
        return true;
    }

    static PairedTremoloInk.Stem stemColumn(MeasureRegion bar, List<ScoreNoteEvent> notes, List<Integer> column,
            byte[] gray, int width, int height, float gap) {
        var first = notes.get(column.get(0));
        if (column.size() == 1) return stem(bar, first, gray, width, height, gap);
        var second = notes.get(column.get(1));
        var lower = first.pageY() > second.pageY() ? first : second;
        var upper = lower == first ? second : first;
        var down = stem(bar, lower, gray, width, height, gap);
        var reaching = stem(bar, upper, gray, width, height, gap);
        int interval = upper.staffStep() - lower.staffStep();
        if (down == null || reaching == null || interval < 6 || interval > 8
                || Math.abs(down.x() - reaching.x()) > .24f * gap
                || reaching.endY() - down.headY() < .83f * gap
                || (down.headY() - reaching.headY()) < 3.15f * gap
                || (down.headY() - reaching.headY()) > 4f * gap) return null;
        return down;
    }

    private static PairedTremoloInk.Stem stem(MeasureRegion bar, ScoreNoteEvent note, byte[] gray,
            int width, int height, float gap) {
        return PairedTremoloInk.stem(gray, width, height, x(bar, note.positionInMeasure(), width),
                note.pageY() * height, gap, -1, 165);
    }

    private static PairedTremoloInk.Stem shortenedTerminal(PairedTremoloInk.Stem a,
            PairedTremoloInk.Stem b, PairedTremoloInk.Stem terminal, float gap) {
        if (a == null || b.x() <= a.x() || terminal.x() <= b.x()) return null;
        float slope = (b.endY() - a.endY()) / (float) (b.x() - a.x());
        int end = Math.round(b.endY() + slope * (terminal.x() - b.x()));
        float excess = terminal.endY() - end;
        // The shaft still reaches the projected cap. The two independent profiles must reach it too.
        return excess >= .18f * gap && excess <= 1.1f * gap && end - terminal.headY() >= 2.6f * gap
                ? new PairedTremoloInk.Stem(terminal.x(), terminal.headY(), end) : null;
    }
}
