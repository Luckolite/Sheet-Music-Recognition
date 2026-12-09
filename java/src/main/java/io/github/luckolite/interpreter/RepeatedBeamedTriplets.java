// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

/** Shortened triplet marking in a repeated four-bar passage of independently beamed triplets. */
final class RepeatedBeamedTriplets {
    private static final int ATTACKS = 12;

    private RepeatedBeamedTriplets() {}

    static ScorePageInterpretation apply(
            ScorePageInterpretation score, byte[] labels, byte[] gray, int width, int height,
            ScoreMeterChange inherited) {
        score = CrossStaffBeamDetector.restoreLongCrossedEighths(score, labels, gray, width, height);
        score = CrossStaffBeamDetector.restoreOpposedThreeAttackGroups(score, labels, gray, width, height);
        score = restoreCounterStaffRatios(score);
        score = restoreBassAnchoredTriplets(score, labels, gray, width, height, inherited);
        score = ShortSixteenthMeasure.restoreBeamGroups(score, gray, width, height);
        score = AlternatingRestLedTriplets.apply(score, gray, width, height);
        var notes = score.notes();
        var bars = score.measures();
        if (bars.size() < 4 || notes.size() < ATTACKS * 4 || width < 1 || height < 1
                || gray == null || gray.length != (long) width * height) return score;
        var ordered = new ArrayList<List<Integer>>(bars.size());
        for (int m = 0; m < bars.size(); m++) ordered.add(new ArrayList<>());
        for (int i = 0; i < notes.size(); i++) ordered.get(notes.get(i).measureIndex()).add(i);
        var sortedByX = Comparator.comparingDouble((Integer i) -> notes.get(i).positionInMeasure());
        var withRest = new BitSet();
        for (var rest : score.rests()) withRest.set(rest.measureIndex());
        int[] marks = new int[bars.size()];
        Arrays.fill(marks, -1);
        int nextMeter = 0;
        var meter = inherited;
        for (int m = 0; m < bars.size(); m++) {
            while (nextMeter < score.meterChanges().size()
                    && score.meterChanges().get(nextMeter).measureIndex() <= m)
                meter = score.meterChanges().get(nextMeter++);
            var indices = ordered.get(m);
            if (indices.size() != ATTACKS || withRest.get(m) || bars.get(m).cadenceQuarterBeats() != 0
                    || meter != null && meter.numerator() != meter.denominator()) continue;
            indices.sort(sortedByX);
            marks[m] = printedGroups(notes, indices);
        }

        List<ScoreNoteEvent> result = notes;
        for (int first = 0; first + 3 < bars.size(); first++) {
            int reprise = first + 2, last = first + 3;
            if (marks[first] < 0 || marks[first + 1] < 0 || marks[reprise] < 0 || marks[last] < 0
                    || (marks[first] & marks[reprise]) == 0
                    || Integer.bitCount(marks[first] | marks[reprise]) < 3
                    || !sameWrittenPitches(notes, ordered.get(first), ordered.get(reprise))
                    || !sameWrittenPitches(notes, ordered.get(first + 1), ordered.get(last))
                    || sameWrittenPitches(notes, ordered.get(first), ordered.get(first + 1))) continue;
            int start = first;
            if (score.meterChanges().stream().anyMatch(m -> m.measureIndex() > start && m.measureIndex() <= last)
                    || score.keyChanges().stream().anyMatch(k -> k.measureIndex() > start && k.measureIndex() <= last))
                continue;
            boolean beams = true;
            for (int m = first; m <= last && beams; m++)
                beams = independentBeams(notes, ordered.get(m), bars, m, labels, gray, width, height);
            if (!beams) continue;
            if (result == notes) result = new ArrayList<>(notes);
            for (int m = first; m <= last; m++)
                for (int i : ordered.get(m)) result.set(i, notes.get(i).withTupletRatio(3, 2));
            first = last;
        }
        return result == notes ? score
                : score.withNotes(result, IntStream.range(0, notes.size()).boxed().toList())
                        .withClockContextSource(score.clockContextSource());
    }

    /** Four independent bass beams fill four beats only as 3:2 groups. */
    static ScorePageInterpretation restoreClosedBassTriplets(ScorePageInterpretation score,
            ScoreMeterChange inherited, byte[] labels, byte[] gray, byte[] raw, int width, int height) {
        if (raw == null || gray == null || gray == raw || labels == null || width < 1 || height < 1
                || gray.length != (long) width * height || raw.length != gray.length
                || labels.length != gray.length) return score;
        var notes = score.notes();
        var bars = score.measures();
        var beams = score.beamSource();
        if (notes.size() < ATTACKS || beams.noteOrigins().size() != notes.size()) return score;
        var bassByBar = new ArrayList<List<Integer>>(bars.size());
        var upperByBar = new ArrayList<List<ScoreNoteEvent>>(bars.size());
        for (int i = 0; i < bars.size(); i++) {
            bassByBar.add(new ArrayList<>());
            upperByBar.add(new ArrayList<>());
        }
        for (int i = 0; i < notes.size(); i++) {
            var note = notes.get(i);
            if (note.staffCount() != 2 || note.measureIndex() < 0 || note.measureIndex() >= bars.size()) continue;
            if (note.staffIndex() == 1) bassByBar.get(note.measureIndex()).add(i);
            else upperByBar.get(note.measureIndex()).add(note);
        }
        var bassRests = new BitSet();
        for (var rest : score.rests())
            if (rest.staffIndex() == 1 && rest.staffCount() == 2) bassRests.set(rest.measureIndex());
        var meter = inherited;
        int nextMeter = 0;
        List<ScoreNoteEvent> changed = null;
        List<PlayingTechniqueDetector.Staff> staffs = null;
        for (int m = 0; m < bars.size(); m++) {
            while (nextMeter < score.meterChanges().size()
                    && score.meterChanges().get(nextMeter).measureIndex() <= m)
                meter = score.meterChanges().get(nextMeter++);
            var row = bassByBar.get(m);
            var bar = bars.get(m);
            if (row.size() != ATTACKS || bassRests.get(m) || bar.cadenceQuarterBeats() != 0
                    || m == 0 && score.openingPickup()
                    || meter != null && (meter.numerator() != 4 || meter.denominator() != 4)
                    || row.stream().anyMatch(i -> !ordinaryBassEighth(notes.get(i)))) continue;
            row.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
            if (row.subList(1, row.size()).stream().anyMatch(i -> notes.get(i).tiedFromPrevious())) continue;
            if (staffs == null) staffs = OmrScoreInterpreter.techniqueStaffs(labels, gray, width, height, bars);
            float hint = notes.get(row.get(ATTACKS / 2)).pageY() * height;
            var staff = staffs.stream().filter(s -> s.count() == 2 && s.index() == 1
                            && (s.top() + s.bottom()) * .5f / height >= bar.top()
                            && (s.top() + s.bottom()) * .5f / height <= bar.bottom())
                    .min(Comparator.comparingDouble(s -> Math.abs(s.top() - hint))).orElse(null);
            if (staff == null || !pairedBassTripletBar(notes, row, upperByBar.get(m),
                    bar, staff.gap(), gray, raw, width, height)) continue;
            var rail = List.of(1, 1);
            var projected = ClosedArpeggioTriplets.replaceGroups(beams, row, List.of(rail, rail, rail, rail), 4);
            if (projected == beams) continue;
            beams = projected;
            if (changed == null) changed = new ArrayList<>(notes);
            for (int i : row) changed.set(i, notes.get(i).withTupletRatio(3, 2));
        }
        var closed = changed == null ? score : score.withBeamSource(beams)
                .withNotes(changed, IntStream.range(0, notes.size()).boxed().toList())
                .withClockContextSource(score.clockContextSource());
        closed = restoreMixedBassTriplets(closed, inherited, labels, gray, raw, width, height);
        closed = restoreExchangedEighthTriplets(closed, inherited, gray, raw, width, height);
        closed = restoreClosedUpperTriplets(closed, inherited, labels, gray, raw, width, height);
        closed = restoreRestLedUpperTriplets(closed, inherited, labels, gray, raw, width, height);
        closed = restoreCounterStaffEndpoints(closed, inherited, labels, gray, raw, width, height);
        return restoreBassAnchoredTriplets(closed, labels, raw, width, height, inherited, gray);
    }

    /** A shared opening quarter rest leaves three independent triplets under three melody quarters. */
    private static ScorePageInterpretation restoreRestLedUpperTriplets(ScorePageInterpretation score,
            ScoreMeterChange meter, byte[] labels, byte[] gray, byte[] raw, int width, int height) {
        var notes = score.notes();
        var bars = score.measures();
        var beams = score.beamSource();
        if (notes.size() < 16 || beams.noteOrigins().size() != notes.size()) return score;
        var rows = new ArrayList<List<Integer>>(bars.size());
        for (int m = 0; m < bars.size(); m++) rows.add(new ArrayList<>());
        for (int i = 0; i < notes.size(); i++) rows.get(notes.get(i).measureIndex()).add(i);
        List<PlayingTechniqueDetector.Staff> staffs = null;
        List<ScoreNoteEvent> updated = null;
        var rests = new ArrayList<>(score.rests());
        var removed = new BitSet();
        var timed = new java.util.HashSet<Integer>();
        var context = score.clockContextSource();
        int nextMeter = 0;
        for (int m = 0; m < bars.size(); m++) {
            while (nextMeter < score.meterChanges().size()
                    && score.meterChanges().get(nextMeter).measureIndex() <= m)
                meter = score.meterChanges().get(nextMeter++);
            var row = rows.get(m);
            var bar = bars.get(m);
            if ((row.size() != 16 && row.size() != 17) || bar.cadenceQuarterBeats() != 0
                    || m == 0 && score.openingPickup()
                    || meter != null && (meter.numerator() != 4 || meter.denominator() != 4)) continue;
            int measure = m;
            var existing = rests.stream().filter(r -> r.measureIndex() == measure).toList();
            if (existing.size() > 1 || !existing.isEmpty()
                    && (existing.get(0).staffCount() != 2 || existing.get(0).staffIndex() != 0
                            || existing.get(0).kind() != ScoreRestEvent.Kind.LITERAL
                            || existing.get(0).durationBeats() != 1
                            || existing.get(0).positionInMeasure() > .13f)) continue;
            var bass = new ArrayList<Integer>();
            var melody = new ArrayList<Integer>();
            var run = new ArrayList<Integer>();
            int alias = -1;
            boolean sound = true;
            for (int i : row) {
                var n = notes.get(i);
                if (n.staffCount() != 2 || !plainUpperRunNote(n) || n.tiedFromPrevious()
                        || n.followingRestBeats() != 0) {
                    sound = false;
                    break;
                }
                if (n.staffIndex() == 1 && n.stemDirection() == 1 && n.beamCount() == 0
                        && n.unbeamedDurationBeats() == 1) bass.add(i);
                else if (n.staffIndex() == 0 && n.stemDirection() == -1 && n.beamCount() == 1
                        && n.unbeamedDurationBeats() == 0) run.add(i);
                else if (n.staffIndex() == 0 && n.stemDirection() == 1
                        && (n.beamCount() == 0 && n.unbeamedDurationBeats() == 1
                                || n.beamCount() == 1 && n.unbeamedDurationBeats() == 0)) {
                    if (n.positionInMeasure() < .13f && n.beamCount() == 1 && alias < 0) alias = i;
                    else melody.add(i);
                } else {
                    sound = false;
                    break;
                }
            }
            if (!sound || bass.size() != 4 || melody.size() != 3 || run.size() != 9) continue;
            var order = Comparator.comparingDouble((Integer i) -> notes.get(i).positionInMeasure());
            bass.sort(order);
            melody.sort(order);
            run.sort(order);
            if (notes.get(bass.get(0)).positionInMeasure() > .13f
                    || notes.get(run.get(8)).positionInMeasure() < .84f) continue;
            if (alias >= 0 && (context.ownsNote(alias) || ownsPrintedBeam(beams, alias))) continue;
            if (staffs == null) staffs = OmrScoreInterpreter.techniqueStaffs(labels, gray, width, height, bars);
            float y = notes.get(melody.get(0)).pageY() * height;
            var staff = staffs.stream().filter(s -> s.count() == 2 && s.index() == 0
                            && (s.top() + s.bottom()) * .5f / height >= bar.top()
                            && (s.top() + s.bottom()) * .5f / height <= bar.bottom())
                    .min(Comparator.comparingDouble(s -> Math.abs(s.top() - y))).orElse(null);
            if (staff == null || staff.gap() < 13 || staff.gap() > 26) continue;
            float gap = staff.gap(), barWidth = (bar.right() - bar.left()) * width;
            float restX = alias >= 0 ? bassPageX(notes.get(alias), bar, width)
                    : bassPageX(notes.get(bass.get(0)), bar, width);
            float restY = alias >= 0 ? notes.get(alias).pageY() * height : staff.top() + gap * 2.35f;
            if (Math.abs(restX - bassPageX(notes.get(bass.get(0)), bar, width)) > gap * .50f
                    || !openingQuarterRestContour(gray, width, height, restX, restY, gap)
                    || !openingQuarterRestContour(raw, width, height, restX, restY, gap)) continue;

            float[] x = new float[9], yy = new float[9];
            for (int i = 0; i < run.size(); i++) {
                var n = notes.get(run.get(i));
                x[i] = bassPageX(n, bar, width);
                yy[i] = n.pageY() * height;
                if (i > 0 && (x[i] - x[i - 1] < gap * .95f || x[i] - x[i - 1] > gap * 2.55f)) sound = false;
            }
            for (int i = 0; i < melody.size() && sound; i++) {
                var n = notes.get(melody.get(i));
                var anchor = notes.get(bass.get(i + 1));
                float attack = notes.get(run.get(i * 3)).positionInMeasure();
                sound = Math.abs(n.positionInMeasure() - attack) * barWidth <= gap * .42f
                        && Math.abs(anchor.positionInMeasure() - attack) * barWidth <= gap * .42f
                        && (!ownsPrintedBeam(beams, melody.get(i)))
                        && unflaggedRestLedMelody(n, bar, gray, raw, width, height, gap)
                        && closedUpperTripletRail(gray, raw, width, height, gap, x, yy, i * 3, -1, false);
            }
            if (!sound) continue;
            var rail = List.of(1, 1);
            var projected = ClosedArpeggioTriplets.replaceGroups(beams, run, List.of(rail, rail, rail), 3);
            if (projected == beams) continue;
            beams = projected;
            if (updated == null) updated = new ArrayList<>(notes);
            for (int i = 0; i < run.size(); i++) {
                int index = run.get(i);
                var n = notes.get(index).withTupletRatio(3, 2);
                updated.set(index, i == 0 ? n.withLeadingRest(1) : n);
                timed.add(index);
            }
            for (int i = 0; i < melody.size(); i++) {
                int index = melody.get(i);
                var n = notes.get(index).withBeamAndStem(0, 1, 1);
                updated.set(index, i == 0 ? n.withLeadingRest(1) : n);
                timed.add(index);
            }
            if (alias >= 0) removed.set(alias);
            if (existing.isEmpty()) rests.add(new ScoreRestEvent(
                    m, (restX / width - bar.left()) / (bar.right() - bar.left()),
                    (restY - gap * .78f) / height, gap * 2.6f / height,
                    0, 2, 1, ScoreRestEvent.Kind.LITERAL));
        }
        if (updated == null) return score;
        var retained = IntStream.range(0, notes.size()).filter(i -> !removed.get(i)).boxed().toList();
        return score.withBeamSource(beams).withNotes(retained.stream().map(updated::get).toList(), retained)
                .withRests(rests).withClockContextSource(context.withoutNoteObservations(timed)
                        .withoutUnownedNotes(removed).withRestCount(rests.size()));
    }

    private static boolean ownsPrintedBeam(ScoreBeamSource source, int index) {
        var owner = source.noteOrigins().get(index);
        if (owner.isEmpty()) return true;
        return source.groups().stream().anyMatch(g -> g.columns().stream()
                .anyMatch(c -> c.members().contains(owner.get())))
                || source.detachedColumns().stream().anyMatch(c -> c.members().contains(owner.get()));
    }

    private static boolean unflaggedRestLedMelody(ScoreNoteEvent n, MeasureRegion bar,
            byte[] gray, byte[] raw, int width, int height, float gap) {
        float x = bassPageX(n, bar, width), y = n.pageY() * height;
        for (byte[] ink : new byte[][] {gray, raw}) {
            var stem = PairedTremoloInk.stem(ink, width, height, x, y, gap, 1);
            if (stem == null || stem.headY() - stem.endY() > gap * 4.5f) return false;
            if (n.beamCount() == 0) continue;
            int side = stem.x() + Math.round(gap * .52f), tip = stem.endY(),
                    radius = Math.round(gap * .30f), bottom = tip + Math.round(gap * 1.25f);
            if (side >= width || tip < radius || bottom >= height
                    || WrappedTripletRailInk.thickStaffBeamEnd(ink, width, side, tip, radius,
                            (int) Math.ceil(gap * .33f)) >= 0) return false;
            int tail = 0;
            for (int row = tip + Math.round(gap * .23f); row < bottom; row++)
                if ((ink[row * width + side] & 255) < 158) tail++;
            if (tail >= gap * .37f) return false;
        }
        return true;
    }

    /** The quarter has a narrow upper turn, a pinched waist and a separated foot. */
    private static boolean openingQuarterRestContour(byte[] ink, int width, int height,
            float x, float y, float gap) {
        int left = Math.round(x - gap * .61f), right = Math.round(x + gap * 1.13f);
        int first = Math.round(y - gap * 2.75f), last = Math.round(y + gap * .6f);
        int flank = Math.round(gap * .90f);
        if (left < flank || right + flank >= width || first < 0 || last >= height) return false;
        int count = last - first + 1;
        int[] lo = new int[count], hi = new int[count], inkCount = new int[count];
        int top = -1, bottom = -1;
        for (int i = 0; i < count; i++) {
            int row = (first + i) * width, leftInk = 0, rightInk = 0;
            for (int d = 1; d <= flank; d++) {
                if ((ink[row + left - d] & 255) < 174) leftInk++;
                if ((ink[row + right + d] & 255) < 174) rightInk++;
            }
            if (Math.max(leftInk, rightInk) > .67f * flank) continue;
            lo[i] = right;
            hi[i] = left;
            for (int column = left; column <= right; column++) {
                if ((ink[row + column] & 255) >= 160) continue;
                inkCount[i]++;
                lo[i] = Math.min(lo[i], column);
                hi[i] = Math.max(hi[i], column);
            }
            if (inkCount[i] < 2) {
                inkCount[i] = 0;
                continue;
            }
            if (lo[i] == left || hi[i] == right) return false;
            if (top < 0) top = i;
            bottom = i;
        }
        if (top < 0 || bottom - top < gap * 2.15f || bottom - top > gap * 3.15f) return false;
        int extent = bottom - top, narrowTop = 0, upperBody = 0, closedFoot = 0;
        float widestLeft = Float.MAX_VALUE, waist = Float.NaN;
        for (int i = top; i <= bottom; i++) {
            if (inkCount[i] == 0) continue;
            int span = hi[i] - lo[i] + 1;
            float phase = (i - top) / (float) extent;
            if (phase < .25f && span < gap * .40f) narrowTop++;
            if (phase >= .30f && phase <= .60f && span >= gap * .48f && span < gap * .95f) {
                upperBody++;
                widestLeft = Math.min(widestLeft, lo[i]);
            }
            if (phase > .65f && phase < .82f && span <= gap * .35f) waist = (hi[i] + lo[i]) * .5f;
            if (phase > .89f && span >= gap * .93f && span <= gap * 1.5f
                    && span - inkCount[i] >= gap * .20f && lo[i] < widestLeft - gap * .18f) closedFoot++;
        }
        return narrowTop >= 4 && upperBody >= 4 && closedFoot >= 2
                && Float.isFinite(waist) && waist - widestLeft >= gap * .35f;
    }


    /** Four independently closed groups of three fill the upper staff in common time. */
    private static ScorePageInterpretation restoreClosedUpperTriplets(ScorePageInterpretation score,
            ScoreMeterChange meter, byte[] labels, byte[] gray, byte[] raw, int width, int height) {
        var notes = score.notes();
        var bars = score.measures();
        var beams = score.beamSource();
        if (notes.size() < ATTACKS || beams.noteOrigins().size() != notes.size()) return score;
        var rows = new ArrayList<List<Integer>>(bars.size());
        for (int m = 0; m < bars.size(); m++) rows.add(new ArrayList<>());
        for (int i = 0; i < notes.size(); i++) {
            var note = notes.get(i);
            if (note.staffCount() == 2 && note.staffIndex() == 0) rows.get(note.measureIndex()).add(i);
        }
        var rests = new BitSet();
        for (var rest : score.rests())
            if (rest.staffCount() == 2 && rest.staffIndex() == 0) rests.set(rest.measureIndex());
        List<PlayingTechniqueDetector.Staff> staffs = null;
        List<ScoreNoteEvent> changed = null;
        var clockOwners = new java.util.HashSet<Integer>();
        int nextMeter = 0;
        for (int m = 0; m < bars.size(); m++) {
            while (nextMeter < score.meterChanges().size()
                    && score.meterChanges().get(nextMeter).measureIndex() <= m)
                meter = score.meterChanges().get(nextMeter++);
            var row = rows.get(m);
            var bar = bars.get(m);
            if ((row.size() != ATTACKS && row.size() != ATTACKS + 1) || rests.get(m)
                    || bar.cadenceQuarterBeats() != 0 || m == 0 && score.openingPickup()
                    || meter != null && (meter.numerator() != 4 || meter.denominator() != 4)
                    || row.stream().anyMatch(i -> !plainUpperRunNote(notes.get(i)))) continue;
            row.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
            if (staffs == null) staffs = OmrScoreInterpreter.techniqueStaffs(labels, gray, width, height, bars);
            float hint = notes.get(row.get(row.size() / 2)).pageY() * height;
            var staff = staffs.stream().filter(s -> s.count() == 2 && s.index() == 0
                            && (s.top() + s.bottom()) * .5f / height >= bar.top()
                            && (s.top() + s.bottom()) * .5f / height <= bar.bottom())
                    .min(Comparator.comparingDouble(s -> Math.abs(s.top() - hint))).orElse(null);
            if (staff == null || staff.gap() < 13 || staff.gap() > 26) continue;
            float gap = staff.gap();

            int counter = -1;
            if (row.size() == ATTACKS + 1) {
                var a = notes.get(row.get(9));
                var b = notes.get(row.get(10));
                if (!independentTerminalQuarter(a, b, bar, gap, width, height)) continue;
                int down = a.stemDirection() == -1 ? 9 : 10;
                counter = row.remove(down);
                var quarter = notes.get(counter);
                if (quarter.beamCount() != 0
                        && !bareUpperQuarter(quarter, bar, gray, raw, width, height, gap)) continue;
            }
            float[] x = new float[ATTACKS], y = new float[ATTACKS];
            boolean ordered = true;
            int directions = 0;
            for (int i = 0; i < ATTACKS; i++) {
                var n = notes.get(row.get(i));
                x[i] = bassPageX(n, bar, width);
                y[i] = n.pageY() * height;
                if (n.beamCount() < 1 || n.beamCount() > 2 || n.unbeamedDurationBeats() != 0
                        || n.stemDirection() == 0 || i > 0 && n.tiedFromPrevious()
                        || i > 0 && (x[i] - x[i - 1] < gap * .85f || x[i] - x[i - 1] > gap * 3.5f)
                        || i % 3 != 0 && n.stemDirection() != notes.get(row.get(i - 1)).stemDirection()) {
                    ordered = false;
                    break;
                }
                directions |= n.stemDirection() < 0 ? 1 : 2;
            }
            if (!ordered || directions != 3 || notes.get(row.get(0)).positionInMeasure() > .16f
                    || notes.get(row.get(ATTACKS - 1)).positionInMeasure() < .85f) continue;
            boolean paired = true;
            for (int i = 0; i < ATTACKS && paired; i += 3) {
                var n = notes.get(row.get(i));
                boolean suspectExtraRail = n.beamCount() == 2 || notes.get(row.get(i + 1)).beamCount() == 2
                        || notes.get(row.get(i + 2)).beamCount() == 2;
                paired = closedUpperTripletRail(gray, raw, width, height, gap, x, y, i,
                        n.stemDirection(), suspectExtraRail);
            }
            if (!paired) continue;

            var rail = List.of(1, 1);
            var projected = ClosedArpeggioTriplets.replaceGroups(beams, row, List.of(rail, rail, rail, rail), 4);
            if (projected == beams) continue;
            beams = projected;
            if (changed == null) changed = new ArrayList<>(notes);
            for (int i : row) {
                var n = notes.get(i);
                changed.set(i, n.withBeamAndStem(1, n.stemDirection(), 0).withTupletRatio(3, 2));
            }
            clockOwners.addAll(row);
            if (counter >= 0) {
                var n = notes.get(counter);
                changed.set(counter, n.withBeamAndStem(0, -1, 1));
                clockOwners.add(counter);
            }
        }
        if (changed == null) return score;
        return score.withBeamSource(beams).withNotes(changed, IntStream.range(0, notes.size()).boxed().toList())
                .withClockContextSource(score.clockContextSource().withoutNoteObservations(clockOwners));
    }

    private static boolean plainUpperRunNote(ScoreNoteEvent n) {
        return n.kind() == ScoreNoteEvent.Kind.PITCHED && n.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && !n.crossStaffBeam() && n.augmentationDots() == 0 && n.tupletDivisor() == 1
                && n.tupletNormalNotes() == 1 && n.leadingRestBeats() == 0 && n.followingRestBeats() == 0
                && n.boundaryTies() == 0 && !ScoreNoteTiming.grace(n)
                && NoteOrnament.tremoloBeams(n.articulations()) == 0;
    }

    private static boolean independentTerminalQuarter(ScoreNoteEvent a, ScoreNoteEvent b,
            MeasureRegion bar, float gap, int width, int height) {
        var down = a.stemDirection() == -1 ? a : b;
        var up = down == a ? b : a;
        return down.stemDirection() == -1 && up.stemDirection() == 1 && up.beamCount() == 1
                && (down.beamCount() == 0 && down.unbeamedDurationBeats() == 1
                        || down.beamCount() == 2 && down.unbeamedDurationBeats() == 0)
                && Math.abs(bassPageX(down, bar, width) - bassPageX(up, bar, width)) <= gap * .20f
                && (down.pageY() - up.pageY()) * height >= gap * .9f;
    }

    private static boolean bareUpperQuarter(ScoreNoteEvent n, MeasureRegion bar, byte[] gray, byte[] raw,
            int width, int height, float gap) {
        float x = bassPageX(n, bar, width), y = n.pageY() * height;
        for (byte[] ink : new byte[][] {gray, raw}) {
            int head = Math.round(y), end = -1, column = -1;
            for (int sx = Math.round(x - gap * .8f); sx <= Math.round(x - gap * .4f); sx++) {
                if (sx < 0 || sx >= width || head < 0 || head + gap * 3.4f >= height) return false;
                int blanks = 0, dark = 0, last = head;
                for (int dy = 0; dy <= Math.round(gap * 3.4f); dy++) {
                    if ((ink[(head + dy) * width + sx] & 255) < 170) {
                        blanks = 0;
                        dark++;
                        last = head + dy;
                    } else if (++blanks > 2) break;
                }
                if (last - head >= gap * 1.9f && last - head <= gap * 3.1f
                        && dark >= (last - head) * .90f && last > end) {
                    end = last;
                    column = sx;
                }
            }
            if (column < 0) return false;
            int radius = Math.round(gap * .2f), thickness = (int) Math.ceil(gap * .25f);
            for (int side : new int[] {-1, 1}) {
                int tip = column + side * Math.round(gap * .57f);
                if (tip < 0 || tip >= width || end - radius < 0 || end + radius >= height
                        || WrappedTripletRailInk.thickStaffBeamEnd(ink, width, tip, end, radius, thickness) >= 0)
                    return false;
            }
        }
        return true;
    }

    private static boolean closedUpperTripletRail(byte[] gray, byte[] raw, int width, int height,
            float gap, float[] x, float[] y, int first, int direction, boolean suspectExtraRail) {
        for (float scale : new float[] {1f, .92f, .86f}) {
            float shaftGap = gap * scale;
            var original = fitClosedBassTripletBeam(raw, width, height, shaftGap, x, y, first, direction, .55f, null);
            if (original == null || suspectExtraRail && hasSecondUpperRail(raw, width, height, gap,
                    original, x[first + 1], direction)
                    && hasSecondUpperRail(gray, width, height, gap, original, x[first + 1], direction)) continue;
            var middle = PairedTremoloInk.stem(raw, width, height, x[first + 1], y[first + 1], shaftGap, direction, 165);
            var prepared = fitClosedBassTripletBeam(gray, width, height, shaftGap, x, y, first, direction, .55f, middle);
            if (prepared != null && Math.abs(prepared.left() - original.left()) <= gap * .26f
                    && Math.abs(prepared.right() - original.right()) <= gap * .26f
                    && Math.abs(prepared.y() - original.y()) <= gap * .35f
                    && Math.abs(prepared.at(prepared.right()) - original.at(original.right())) <= gap * .35f)
                return true;
            if (upperTripletRailOnPrepared(gray, raw, width, height, shaftGap, x, y, first, direction, original))
                return true;
        }
        return false;
    }

    private static boolean hasSecondUpperRail(byte[] ink, int width, int height, float gap,
            BassTripletRail main, float middleX, int direction) {
        int middle = Math.round(middleX + direction * gap * .52f);
        if (middle <= main.left() || middle >= main.right()) return true;
        int inset = Math.round(gap * .43f), radius = Math.round(gap * .17f);
        int thickness = (int) Math.ceil(gap * .38f);
        for (int start : new int[] {main.left(), middle}) {
            int end = start == middle ? main.right() : middle;
            if (end - start <= 2 * inset) return true;
            for (float separation : new float[] {.58f, .73f, .88f, 1.03f, 1.18f}) {
                int offset = direction * Math.round(gap * separation);
                int found = 0, inspected = 0;
                for (int sx = start + inset; sx <= end - inset; sx++) {
                    int sy = Math.round(main.at(sx)) + offset;
                    if (sy - radius < 0 || sy + radius >= height) return true;
                    inspected++;
                    if (WrappedTripletRailInk.thickStaffBeamEnd(ink, width, sx, sy, radius, thickness) >= 0)
                        found++;
                }
                if (found >= inspected * .88f) return true;
            }
        }
        return false;
    }

    /** White balancing can interrupt a thin shaft without moving the physical beam. */
    private static boolean upperTripletRailOnPrepared(byte[] gray, byte[] raw, int width, int height,
            float gap, float[] x, float[] y, int first, int direction, BassTripletRail original) {
        int left = original.left(), right = original.right();
        int radius = Math.round(gap * .23f), minimum = (int) Math.ceil(gap * .25f);
        if (left < 2 || right >= width - 2) return false;
        int covered = 0, missing = 0;
        for (int sx = left; sx <= right; sx++) {
            int beam = Math.round(original.at(sx));
            if (beam - radius < 0 || beam + radius >= height) return false;
            if (WrappedTripletRailInk.thickStaffBeamEnd(gray, width, sx, beam, radius, minimum) >= 0) {
                covered++;
                missing = 0;
            } else if (++missing > Math.round(gap * .40f)) return false;
        }
        if (covered < (right - left + 1) * .90f) return false;
        for (int i = first; i < first + 3; i++) {
            var shaft = PairedTremoloInk.stem(raw, width, height, x[i], y[i], gap, direction, 165);
            if (shaft == null || shaft.x() < 2 || shaft.x() >= width - 2) return false;
            int start = shaft.headY() - direction * Math.round(gap * .40f);
            int finish = Math.round(original.at(shaft.x()));
            int distance = (start - finish) * direction;
            if (distance < gap * 1.85f || start < 0 || start >= height || finish < 0 || finish >= height)
                return false;
            int hits = 0, blank = 0, allowed = Math.round(gap * .39f);
            for (int step = 0; step <= distance; step++) {
                int pixel = (start - direction * step) * width + shaft.x();
                int darkest = Math.min(gray[pixel] & 255, Math.min(gray[pixel - 1] & 255, gray[pixel + 1] & 255));
                if (darkest < 188) {
                    hits++;
                    blank = 0;
                } else if (++blank > allowed) return false;
            }
            if (hits < (distance + 1) * .82f) return false;
        }
        return true;
    }

    /** Each lower triplet must have its own finite beam before the upper voice takes over. */
    private static ScorePageInterpretation restoreExchangedEighthTriplets(ScorePageInterpretation score,
            ScoreMeterChange meter, byte[] gray, byte[] raw, int width, int height) {
        var notes = score.notes();
        var bars = score.measures();
        var beam = score.beamSource();
        var rows = new ArrayList<List<ScoreNoteEvent>>(bars.size());
        for (int i = 0; i < bars.size(); i++) rows.add(new ArrayList<>());
        var indices = new java.util.IdentityHashMap<ScoreNoteEvent, Integer>();
        for (int i = 0; i < notes.size(); i++) {
            var note = notes.get(i);
            if (note.measureIndex() < 0 || note.measureIndex() >= bars.size()) return score;
            rows.get(note.measureIndex()).add(note);
            indices.put(note, i);
        }
        var rests = new BitSet();
        for (var rest : score.rests()) {
            if (rest.measureIndex() < 0 || rest.measureIndex() >= bars.size()) return score;
            rests.set(rest.measureIndex());
        }
        var owners = new java.util.HashSet<Integer>();
        int nextMeter = 0;
        for (int m = 0; m < bars.size(); m++) {
            while (nextMeter < score.meterChanges().size()
                    && score.meterChanges().get(nextMeter).measureIndex() <= m)
                meter = score.meterChanges().get(nextMeter++);
            var bar = bars.get(m);
            if (rests.get(m) || bar.cadenceQuarterBeats() != 0 || m == 0 && score.openingPickup()
                    || meter != null && (meter.numerator() != 4 || meter.denominator() != 4)) continue;
            var lanes = ParallelTripletClock.halfBarExchange(rows.get(m), 1);
            float gap = (bar.bottom() - bar.top()) * height / 19f;
            if (lanes == null || gap < 13 || gap > 26
                    || !closedExchangeRun(lanes.bassRun(), bar, gray, raw, width, height, gap, 1)
                    || !closedExchangeRun(lanes.upperRun(), bar, gray, raw, width, height, gap, -1)) continue;
            var run = new ArrayList<Integer>(12);
            for (var note : lanes.bassRun()) run.add(indices.get(note));
            for (var note : lanes.upperRun()) run.add(indices.get(note));
            var rail = List.of(1, 1);
            var projected = ClosedArpeggioTriplets.replaceGroups(beam, run, List.of(rail, rail, rail, rail), 4);
            if (projected == beam) continue;
            beam = projected;
            owners.addAll(run);
        }
        if (owners.isEmpty()) return score;
        var updated = new ArrayList<>(notes);
        for (int i : owners) updated.set(i, notes.get(i).withTupletRatio(3, 2));
        return score.withBeamSource(beam).withNotes(updated, IntStream.range(0, notes.size()).boxed().toList())
                .withClockContextSource(score.clockContextSource().withoutNoteObservations(owners));
    }

    private static boolean closedExchangeRun(List<ScoreNoteEvent> notes, MeasureRegion bar,
            byte[] gray, byte[] raw, int width, int height, float gap, int direction) {
        float[] xs = new float[6], ys = new float[6];
        for (int i = 0; i < notes.size(); i++) {
            xs[i] = bassPageX(notes.get(i), bar, width);
            ys[i] = notes.get(i).pageY() * height;
        }
        for (int i = 0; i < notes.size(); i += 3) {
            if (fitClosedBassTripletBeam(raw, width, height, gap, xs, ys, i, direction, .54f, null) == null)
                return false;
            var middle = PairedTremoloInk.stem(raw, width, height, xs[i + 1], ys[i + 1], gap, direction, 165);
            if (fitClosedBassTripletBeam(gray, width, height, gap, xs, ys, i, direction, .54f, middle) == null)
                return false;
        }
        return true;
    }


    /** Two printed quarter columns leave two beats for six notes under opposed single beams. */
    private static ScorePageInterpretation restoreMixedBassTriplets(ScorePageInterpretation score,
            ScoreMeterChange meter, byte[] labels, byte[] gray, byte[] raw, int width, int height) {
        var notes = score.notes();
        var bars = score.measures();
        var beams = score.beamSource();
        var rows = new ArrayList<List<Integer>>(bars.size());
        for (int i = 0; i < bars.size(); i++) rows.add(new ArrayList<>());
        for (int i = 0; i < notes.size(); i++) {
            var note = notes.get(i);
            if (note.staffCount() == 2 && note.staffIndex() == 1) rows.get(note.measureIndex()).add(i);
        }
        var rests = new BitSet();
        for (var rest : score.rests())
            if (rest.staffCount() == 2 && rest.staffIndex() == 1) rests.set(rest.measureIndex());
        var removed = new BitSet();
        var rhythmicOwners = new java.util.HashSet<Integer>();
        List<ScoreNoteEvent> changed = null;
        int nextMeter = 0;
        for (int m = 0; m < bars.size(); m++) {
            while (nextMeter < score.meterChanges().size() && score.meterChanges().get(nextMeter).measureIndex() <= m)
                meter = score.meterChanges().get(nextMeter++);
            var row = rows.get(m);
            var bar = bars.get(m);
            float gap = (bar.bottom() - bar.top()) * height / 19f;
            if (row.size() < 9 || row.size() > 10 || rests.get(m) || gap < 13 || gap > 25
                    || bar.cadenceQuarterBeats() != 0 || m == 0 && score.openingPickup()
                    || meter != null && (meter.numerator() != 4 || meter.denominator() != 4)) continue;
            row.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
            if (!opensWithBassQuarters(notes, row, bar, width, gap)) continue;

            var tail = new ArrayList<>(row.subList(3, row.size()));
            int alias = -1;
            if (tail.size() == 7) {
                var unknown = tail.stream().filter(i -> notes.get(i).stemDirection() == 0).toList();
                if (unknown.size() != 1 || score.clockContextSource().voiceGroups().stream()
                        .anyMatch(group -> group.noteIndices().contains(unknown.get(0)))) continue;
                alias = unknown.get(0);
                tail.remove(Integer.valueOf(alias));
            }
            float[] xs = new float[6], ys = new float[6];
            boolean attacks = true;
            for (int i = 0; i < tail.size(); i++) {
                var note = notes.get(tail.get(i));
                int direction = i < 3 ? 1 : -1;
                xs[i] = bassPageX(note, bar, width);
                ys[i] = note.pageY() * height;
                if (!ordinaryBassEighth(note, direction) || note.tiedFromPrevious()
                        || i > 0 && (xs[i] - xs[i - 1] < gap * 1.12f || xs[i] - xs[i - 1] > gap * 2.5f)) {
                    attacks = false;
                    break;
                }
            }
            if (!attacks || notes.get(tail.get(0)).positionInMeasure() < .38f
                    || notes.get(tail.get(0)).positionInMeasure() > .55f
                    || notes.get(tail.get(5)).positionInMeasure() < .88f) continue;
            var prepared = fitClosedBassTripletBeam(gray, width, height, gap, xs, ys, 3, -1);
            var original = fitClosedBassTripletBeam(raw, width, height, gap, xs, ys, 3, -1);
            if (prepared == null || original == null
                    || fitClosedBassTripletBeam(gray, width, height, gap, xs, ys, 0, 1) == null
                    || fitClosedBassTripletBeam(raw, width, height, gap, xs, ys, 0, 1) == null
                    || alias >= 0 && !closingBeamMask(notes.get(alias), bar, labels, gray, raw,
                            width, height, gap, prepared, original)) continue;
            var projected = ClosedArpeggioTriplets.replaceGroups(beams, tail,
                    List.of(List.of(1, 1), List.of(1, 1)), 2);
            if (projected == beams) continue;
            beams = projected;
            if (changed == null) changed = new ArrayList<>(notes);
            for (int i : tail) changed.set(i, notes.get(i).withTupletRatio(3, 2));
            rhythmicOwners.addAll(tail);
            if (alias >= 0) removed.set(alias);
        }
        if (changed == null) return score;
        var retained = new ArrayList<ScoreNoteEvent>();
        var owners = new ArrayList<Integer>();
        for (int i = 0; i < notes.size(); i++) {
            if (removed.get(i)) continue;
            retained.add(changed.get(i));
            owners.add(i);
        }
        return score.withBeamSource(beams).withNotes(retained, owners).withClockContextSource(score.clockContextSource()
                        .withoutNoteObservations(rhythmicOwners).withoutUnownedNotes(removed));
    }

    private static boolean opensWithBassQuarters(List<ScoreNoteEvent> notes, List<Integer> row,
            MeasureRegion bar, int width, float gap) {
        var first = notes.get(row.get(0));
        var second = notes.get(row.get(1));
        var mate = notes.get(row.get(2));
        float x0 = bassPageX(first, bar, width), x1 = bassPageX(second, bar, width);
        return first.positionInMeasure() < .12f && x1 - x0 >= gap * 2.5f && x1 - x0 <= gap * 6f
                && second.positionInMeasure() >= .16f && second.positionInMeasure() <= .31f
                && Math.abs(x1 - bassPageX(mate, bar, width)) <= gap * .26f
                && second.staffStep() != mate.staffStep() && second.stemDirection() == mate.stemDirection()
                && bassQuarter(first) && bassQuarter(second) && bassQuarter(mate);
    }

    private static boolean bassQuarter(ScoreNoteEvent note) {
        return note.kind() == ScoreNoteEvent.Kind.PITCHED && note.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && note.beamCount() == 0 && note.stemDirection() != 0 && note.unbeamedDurationBeats() == 1
                && note.augmentationDots() == 0 && note.tupletDivisor() == 1 && !note.crossStaffBeam()
                && note.leadingRestBeats() == 0 && note.followingRestBeats() == 0
                && (note.articulations() & NoteOrnament.GRACE) == 0;
    }

    private static float bassPageX(ScoreNoteEvent note, MeasureRegion bar, int width) {
        return (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * width;
    }

    private static boolean closingBeamMask(ScoreNoteEvent note, MeasureRegion bar,
            byte[] labels, byte[] gray, byte[] raw, int width, int height, float gap,
            BassTripletRail prepared, BassTripletRail original) {
        if (!ordinaryBassEighth(note, 0) || note.articulations() != 0 || note.tiedFromPrevious()) return false;
        int x = Math.round(bassPageX(note, bar, width)), y = Math.round(note.pageY() * height);
        int reach = Math.round(gap * .60f);
        if (x - reach <= Math.max(prepared.left(), original.left())
                || x + reach >= Math.min(prepared.right(), original.right()) || y - reach < 0 || y + reach >= height
                || labels[y * width + x] != OmrMeasurePostProcessor.NOTEHEAD) return false;
        int members = 0, band = 0;
        for (int dy = -reach; dy <= reach; dy++) {
            for (int dx = -reach; dx <= reach; dx++) {
                int pixel = (y + dy) * width + x + dx;
                if (labels[pixel] != OmrMeasurePostProcessor.NOTEHEAD) continue;
                if (Math.abs(dx) == reach || Math.abs(dy) == reach) return false;
                members++;
                int row = y + dy, column = x + dx;
                if (Math.abs(row - prepared.at(column)) <= gap * .42f
                        && Math.abs(row - original.at(column)) <= gap * .42f
                        && (gray[pixel] & 255) < 165 && (raw[pixel] & 255) < 165) band++;
            }
        }
        return members >= gap * gap * .14f && band >= members * .94f;
    }

    private static boolean ordinaryBassEighth(ScoreNoteEvent note) {
        return ordinaryBassEighth(note, -1);
    }

    private static boolean ordinaryBassEighth(ScoreNoteEvent note, int direction) {
        return note.kind() == ScoreNoteEvent.Kind.PITCHED && note.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && note.beamCount() == 1 && note.stemDirection() == direction && !note.crossStaffBeam()
                && note.unbeamedDurationBeats() == 0 && note.augmentationDots() == 0
                && note.tupletDivisor() == 1 && note.tupletNormalNotes() == 1
                && note.leadingRestBeats() == 0 && note.followingRestBeats() == 0
                && note.boundaryTies() == 0
                && (note.articulations() & NoteOrnament.GRACE) == 0;
    }

    private static boolean pairedBassTripletBar(List<ScoreNoteEvent> notes, List<Integer> row,
            List<ScoreNoteEvent> upper, MeasureRegion bar, float gap,
            byte[] gray, byte[] raw, int width, int height) {
        if (gap < 12 || gap > 25) return false;
        float left = bar.left() * width, span = (bar.right() - bar.left()) * width;
        var x = new float[ATTACKS];
        var y = new float[ATTACKS];
        for (int i = 0; i < row.size(); i++) {
            var n = notes.get(row.get(i));
            x[i] = left + span * n.positionInMeasure();
            y[i] = n.pageY() * height;
            if (i > 0 && (x[i] - x[i - 1] < gap * 1.40f || x[i] - x[i - 1] > gap * 2.35f)) return false;
        }
        if (x[0] - left > gap * 1.55f || left + span - x[ATTACKS - 1] > gap * 2.55f) return false;
        for (int i = 0; i < ATTACKS; i += 3) {
            float fraction = (x[i] - left) / span;
            boolean quarterAnchor = i < ATTACKS - 3;
            if (upper.stream().noneMatch(n -> n.kind() == ScoreNoteEvent.Kind.PITCHED
                            && n.stemDirection() == 1 && n.tupletDivisor() == 1
                            && Math.abs(n.positionInMeasure() - fraction) * span <= gap * .55f
                            && (quarterAnchor ? n.beamCount() == 0 && n.unbeamedDurationBeats() == 1
                                    : n.beamCount() == 1 || n.unbeamedDurationBeats() == 1))
                    || !closedBassTripletBeam(gray, width, height, gap, x, y, i)
                    || !closedBassTripletBeam(raw, width, height, gap, x, y, i)) return false;
        }
        return true;
    }

    private static boolean closedBassTripletBeam(byte[] ink, int width, int height,
            float gap, float[] xs, float[] ys, int i) {
        return fitClosedBassTripletBeam(ink, width, height, gap, xs, ys, i, -1) != null;
    }

    private record BassTripletRail(int left, int right, int y, float slope) {
        float at(int x) { return y + (x - left) * slope; }
    }

    private static BassTripletRail fitClosedBassTripletBeam(byte[] ink, int width, int height,
            float gap, float[] xs, float[] ys, int i, int direction) {
        return fitClosedBassTripletBeam(ink, width, height, gap, xs, ys, i, direction, .35f, null);
    }

    private static BassTripletRail fitClosedBassTripletBeam(byte[] ink, int width, int height,
            float gap, float[] xs, float[] ys, int i, int direction, float maxSlope,
            PairedTremoloInk.Stem sourceMiddle) {
        var a = PairedTremoloInk.stem(ink, width, height, xs[i], ys[i], gap, direction, 165);
        var middle = PairedTremoloInk.stem(ink, width, height, xs[i + 1], ys[i + 1], gap, direction, 165);
        var b = PairedTremoloInk.stem(ink, width, height, xs[i + 2], ys[i + 2], gap, direction, 165);
        boolean fadedMiddle = middle == null && sourceMiddle != null;
        if (fadedMiddle) middle = sourceMiddle;
        if (a == null || b == null || middle == null || a.x() >= middle.x() || middle.x() >= b.x()) return null;
        var left = new PrintedBeamShafts.Shaft(a.x(), a.x(), a.headY(), a.endY(), -direction, List.of());
        var right = new PrintedBeamShafts.Shaft(b.x(), b.x(), b.headY(), b.endY(), -direction, List.of());
        var rail = WrappedTripletRailInk.bestRibbon(ink, width, height, left, right, gap);
        if (rail.coverage() < .92f || Math.abs(rail.leftY() - a.endY()) > gap * .43f
                || Math.abs(rail.rightY() - b.endY()) > gap * .43f
                || Math.abs(rail.rightY() - rail.leftY()) > (b.x() - a.x()) * maxSlope) return null;
        int radius = Math.round(gap * .27f), minimum = (int) Math.ceil(gap * .37f);
        for (int end : new int[]{0, 1}) {
            int side = end == 0 ? -1 : 1;
            int x = (end == 0 ? a.x() : b.x()) + side * Math.round(gap * .54f);
            int y = end == 0 ? rail.leftY() : rail.rightY();
            if (x < 0 || x >= width || y - radius < 0 || y + radius >= height
                    || WrappedTripletRailInk.thickStaffBeamEnd(ink, width, x, y, radius, minimum) >= 0)
                return null;
        }
        float slope = (rail.rightY() - rail.leftY()) / (float) (b.x() - a.x());
        int start = middle.headY() - direction * Math.round(gap * .40f);
        for (int shift = -Math.round(gap * .30f); shift <= Math.round(gap * .30f); shift++) {
            int tipX = middle.x() + shift;
            int tip = Math.round(rail.leftY() + slope * (tipX - a.x()));
            int distance = (start - tip) * direction;
            if (distance < gap * 2 || tip < 0 || tip >= height || start < 0 || start >= height) continue;
            int blanks = 0, support = 0;
            int maxBlank = fadedMiddle ? Math.round(gap * .55f) : 3;
            int flank = fadedMiddle ? Math.max(2, Math.round(gap * .27f)) : 1;
            for (int offset = 0; offset <= distance; offset++) {
                int y = start - offset * direction;
                int x = middle.x() + Math.round(shift * offset / (float) distance);
                if (x - flank < 0 || x + flank >= width) break;
                int p = y * width + x;
                boolean hit = fadedMiddle
                        ? Math.max(ink[p - flank] & 255, ink[p + flank] & 255) - (ink[p] & 255) >= 20
                        : (ink[p] & 255) < 165 || (ink[p - 1] & 255) < 165 || (ink[p + 1] & 255) < 165;
                if (hit) {
                    support++;
                    blanks = 0;
                } else if (++blanks > maxBlank) break;
            }
            if (support >= (distance + 1) * (fadedMiddle ? .73f : .94f))
                return new BassTripletRail(a.x(), b.x(), rail.leftY(), slope);
        }
        return null;
    }

    /**
     * Carry a printed triplet into consecutive nine-attack bars only where the
     * moving voice retains separate closed single beams, including crossed leads.
     */
    static ScorePageInterpretation carryAcrossStaffs(ScorePageInterpretation score, byte[] labels,
            byte[] gray, byte[] original, int width, int height, ScoreMeterChange inherited) {
        if (gray == null || original == null || gray == original
                || gray.length != (long) width * height || original.length != gray.length
                || labels == null || labels.length != gray.length
                || score.measures().size() < 3) return score;
        score = CrossStaffBassAccompaniment.restore(score, gray, original, width, height);
        var notes = score.notes();
        var bars = score.measures();
        var byBar = new ArrayList<List<Integer>>(bars.size());
        for (int i = 0; i < bars.size(); i++) byBar.add(new ArrayList<>());
        for (int i = 0; i < notes.size(); i++) {
            var n = notes.get(i);
            if (n.staffCount() == 2 && n.kind() == ScoreNoteEvent.Kind.PITCHED
                    && n.visualSize() == ScoreNoteEvent.VisualSize.FULL && n.beamCount() == 1
                    && n.unbeamedDurationBeats() == 0 && (n.articulations() & NoteOrnament.GRACE) == 0)
                byBar.get(n.measureIndex()).add(i);
        }
        List<ScoreNoteEvent> changed = null;
        var beams = score.beamSource();
        var meter = inherited;
        int nextMeter = 0, nextKey = 0;
        int remaining = 0;
        for (int bar = 0; bar < bars.size(); bar++) {
            while (nextMeter < score.meterChanges().size()
                    && score.meterChanges().get(nextMeter).measureIndex() <= bar) {
                meter = score.meterChanges().get(nextMeter++);
                remaining = 0;
            }
            while (nextKey < score.keyChanges().size()
                    && score.keyChanges().get(nextKey).measureIndex() <= bar) {
                nextKey++;
                remaining = 0;
            }
            var region = bars.get(bar);
            float gap = (region.bottom() - region.top()) * height / 18f;
            if (gap < 11 || gap > 26 || region.cadenceQuarterBeats() != 0
                    || meter != null && meter.numerator() > 3 && meter.numerator() % 3 == 0
                            && meter.denominator() >= 8) {
                remaining = 0;
                continue;
            }
            var columns = carryColumns(notes, byBar.get(bar), region, width, height, gap);
            var groups = new ArrayList<CarryGroup>(3);
            if (columns.size() == 9 && remaining > 0) {
                for (int first = 0; first < 9; first += 3) {
                    var group = carryGroup(columns, first, labels, gray, original, width, height, gap);
                    if (group != null) groups.add(group);
                }
                if (groups.size() < 2 || groups.stream().noneMatch(CarryGroup::crosses)) remaining = 0;
                else {
                    if (changed == null) changed = new ArrayList<>(notes);
                    for (var group : groups) {
                        var owners = group.attacks().stream().map(CarryAttack::index).toList();
                        if (owners.get(0) >= 0 && beams.noteOrigins().size() == notes.size())
                            beams = ClosedArpeggioTriplets.replaceGroups(beams, owners,
                                    List.of(List.of(1, 1)), 1);
                        for (var owner : group.attacks()) {
                            if (owner.index() < 0) continue;
                            var n = notes.get(owner.index()).withTupletRatio(3, 2);
                            boolean ending = owner == columns.get(columns.size() - 1)
                                    && region.right() * width - owner.x() <= gap * .48f;
                            if (ending && n.augmentationDots() == 1
                                    && !WrappedTripletDotInk.hasIndependentCore(gray, width, height,
                                            owner.x(), owner.y(), owner.x() + gap * 2.1f, gap)
                                    && !WrappedTripletDotInk.hasIndependentCore(original, width, height,
                                            owner.x(), owner.y(), owner.x() + gap * 2.1f, gap))
                                n = n.withBeamDotsAndStem(n.beamCount(), 0, n.stemDirection());
                            changed.set(owner.index(), n);
                        }
                    }
                    remaining--;
                }
            } else {
                remaining = 0;
                int end = columns.size() - 3;
                if (end >= 0) {
                    var group = carryGroup(columns, end, labels, gray, original, width, height, gap);
                    if (group != null && !group.crosses()
                            && group.attacks().stream().allMatch(a -> {
                                var n = notes.get(a.index());
                                return n.staffIndex() == 0 && n.tupletDivisor() == 3
                                        && n.tupletNormalNotes() == 2;
                            })) remaining = 8;
                }
            }
        }
        return changed == null ? score : score.withBeamSource(beams).withNotes(changed,
                IntStream.range(0, notes.size()).boxed().toList())
                .withClockContextSource(score.clockContextSource());
    }

    private record CarryAttack(int index, float x, float y, int staff) {}
    private record CarryGroup(List<CarryAttack> attacks, boolean crosses) {}

    private static List<CarryAttack> carryColumns(List<ScoreNoteEvent> notes, List<Integer> indices,
            MeasureRegion region, int width, int height, float gap) {
        if (indices.size() > 24) return List.of();
        var ordered = indices.stream().map(i -> {
            var n = notes.get(i);
            return new CarryAttack(i, (region.left() + n.positionInMeasure()
                    * (region.right() - region.left())) * width, n.pageY() * height, n.staffIndex());
        }).sorted(Comparator.comparingDouble(CarryAttack::x)).toList();
        var columns = new ArrayList<CarryAttack>(ordered.size());
        float left = Float.NEGATIVE_INFINITY;
        for (var n : ordered) {
            if (n.x() - left > gap * .48f) {
                columns.add(n);
                left = n.x();
            } else if (n.y() < columns.get(columns.size() - 1).y()) {
                columns.set(columns.size() - 1, n);
            }
        }
        return columns;
    }

    private static CarryGroup carryGroup(List<CarryAttack> columns, int start, byte[] labels,
            byte[] gray, byte[] raw, int width, int height, float gap) {
        var attacks = columns.subList(start, start + 3);
        var lead = attacks.get(0);
        boolean crosses = lead.staff() == 1;
        if (attacks.get(1).staff() != 0 || attacks.get(2).staff() != 0
                || attacks.get(1).x() - lead.x() < gap || attacks.get(2).x() - attacks.get(1).x() < gap
                || attacks.get(2).x() - lead.x() > gap * 7.4f
                || crosses && lead.y() - Math.max(attacks.get(1).y(), attacks.get(2).y()) < gap * 2)
            return null;
        for (int direction : new int[]{1, -1}) {
            int left = crosses ? 1 : direction;
            if (carryBeam(gray, width, height, attacks, gap, left, direction)
                    && carryBeam(raw, width, height, attacks, gap, left, direction))
                return new CarryGroup(List.copyOf(attacks), crosses);
        }
        if (crosses) {
            var first = attacks.get(1);
            var last = attacks.get(2);
            if (closedCrossedLead(gray, raw, width, height, gap, lead.x(), lead.y(),
                    first.x(), first.y(), last.x(), last.y()))
                return new CarryGroup(List.copyOf(attacks), true);
            for (boolean staggered : new boolean[]{false, true}) {
                var printed = hiddenCarryHead(lead, labels, gray, raw, width, height, gap, staggered);
                if (printed == null) continue;
                var proved = List.of(printed, attacks.get(1), attacks.get(2));
                for (int direction : new int[]{1, -1})
                    if (carryBeam(gray, width, height, proved, gap, 1, direction)
                            && carryBeam(raw, width, height, proved, gap, 1, direction))
                        return new CarryGroup(proved, true);
            }
        }
        return null;
    }

    /** The engraving may share one connected semantic component across opposing bass heads. */
    private static CarryAttack hiddenCarryHead(CarryAttack lead, byte[] labels, byte[] gray,
            byte[] raw, int width, int height, float gap, boolean staggered) {
        float x = lead.x() - (staggered ? gap * .57f : 0);
        float y = lead.y() - gap * (staggered ? .36f : 1f);
        int left = Math.round(x - gap * .53f), right = Math.round(x + gap * .53f);
        int top = Math.round(y - gap * .44f), bottom = Math.round(y + gap * .44f);
        if (left < 0 || top < 0 || right >= width || bottom >= height) return null;
        int support = 0, sumX = 0, sumY = 0;
        for (int yy = top; yy <= bottom; yy++)
            for (int xx = left, at = yy * width + left; xx <= right; xx++, at++) {
                if (labels[at] != OmrMeasurePostProcessor.NOTEHEAD
                        || (gray[at] & 255) >= 130 || (raw[at] & 255) >= 135) continue;
                support++;
                sumX += xx;
                sumY += yy;
            }
        if (support < (right - left + 1) * (bottom - top + 1) * .56f) return null;
        float headX = (float) sumX / support, headY = (float) sumY / support;
        if (Math.abs(headX - x) > gap * .19f || Math.abs(headY - y) > gap * .19f) return null;
        // The observed upper lobe can establish its rail. It is not a new score event.
        return new CarryAttack(-1, headX, headY, 1);
    }

    static boolean closedCrossedLead(byte[] gray, byte[] raw, int width, int height, float gap,
            float x, float y, float firstX, float firstY, float secondX, float secondY) {
        var attacks = List.of(new CarryAttack(-1, x, y, 1), new CarryAttack(0, firstX, firstY, 0),
                new CarryAttack(1, secondX, secondY, 0));
        for (int direction : new int[]{1, -1})
            if (carryBeam(gray, width, height, attacks, gap, 1, direction)
                    && carryBeam(raw, width, height, attacks, gap, 1, direction)) return true;
        return false;
    }

    private static boolean carryBeam(byte[] ink, int width, int height, List<CarryAttack> attacks,
            float gap, int firstDirection, int direction) {
        var left = attacks.get(0);
        var middle = attacks.get(1);
        var right = attacks.get(2);
        var a = PairedTremoloInk.stem(ink, width, height, left.x(), left.y(),
                left.index() < 0 ? gap * .84f : gap, firstDirection);
        var b = PairedTremoloInk.stem(ink, width, height, middle.x(), middle.y(), gap, direction);
        var c = PairedTremoloInk.stem(ink, width, height, right.x(), right.y(), gap, direction);
        if (a == null || b == null || c == null || b.x() <= a.x() || c.x() <= b.x()) return false;
        int search = Math.round(gap * .55f), margin = Math.round(gap * .80f);
        int thickness = Math.max(2, Math.round(gap * .10f));
        int yMin = Math.min(a.endY(), Math.min(b.endY(), c.endY())) - search - margin;
        int yMax = Math.max(a.endY(), Math.max(b.endY(), c.endY())) + search + margin;
        if (a.x() < margin || c.x() + margin >= width || yMin < thickness || yMax + thickness >= height)
            return false;
        int dx = c.x() - a.x();
        for (int ya = a.endY() - search; ya <= a.endY() + search; ya++) {
            if (!carryBeamCore(ink, width, a.x() + 2, ya, thickness)) continue;
            for (int yc = c.endY() - search; yc <= c.endY() + search; yc++) {
                float slope = (yc - ya) / (float) dx;
                if (Math.abs(slope) > .56f
                        || Math.abs(ya + slope * (b.x() - a.x()) - b.endY()) > search
                        || !carryBeamCore(ink, width, c.x() - 2, yc, thickness))
                    continue;
                int hits = 0;
                for (int x = a.x() + 2; x <= c.x() - 2; x++) {
                    int y = Math.round(ya + slope * (x - a.x()));
                    if (carryBeamCore(ink, width, x, y, thickness)) hits++;
                }
                if (hits < (dx - 3) * .91f) continue;
                int outside = 0;
                for (int offset = Math.round(gap * .32f); offset <= margin; offset++) {
                    if (carryBeamCore(ink, width, a.x() - offset,
                            Math.round(ya - slope * offset), thickness)) outside++;
                    if (carryBeamCore(ink, width, c.x() + offset,
                            Math.round(yc + slope * offset), thickness)) outside++;
                }
                if (outside <= Math.round(gap * .20f)) return true;
            }
        }
        return false;
    }

    private static boolean carryBeamCore(byte[] ink, int width, int x, int y, int thickness) {
        return (ink[(y - thickness) * width + x] & 255) < 172
                && (ink[y * width + x] & 255) < 172
                && (ink[(y + thickness) * width + x] & 255) < 172;
    }

    private record CounterBar(List<List<Integer>> upper, List<List<Integer>> bass) {}

    /** A written quarter/rest/quarter bass can disambiguate the two upper eighth-note triples. */
    private static List<CounterBar> counterStaffBars(ScorePageInterpretation score, boolean written) {
        return counterStaffBars(score, written, false);
    }

    private static List<CounterBar> counterStaffBars(
            ScorePageInterpretation score, boolean written, boolean allowDetachedEndpoint) {
        var beams = score.beamSource();
        if (beams.groups().size() < 2 || score.rests().isEmpty()) return List.of();
        var rests = new java.util.HashMap<Integer, ScoreRestEvent>();
        var ambiguous = new BitSet();
        for (var rest : score.rests()) {
            int measure = rest.measureIndex();
            if (rest.staffIndex() != 1 || rest.staffCount() != 2 || rest.isFullMeasure()
                    || rest.durationBeats() != 1 || rests.putIfAbsent(measure, rest) != null)
                ambiguous.set(measure);
        }
        if (rests.isEmpty()) return List.of();
        var byMeasure = new java.util.HashMap<Integer, List<Integer>>();
        var notes = score.notes();
        for (int i = 0; i < notes.size(); i++) {
            int measure = notes.get(i).measureIndex();
            if (rests.containsKey(measure) && !ambiguous.get(measure))
                byMeasure.computeIfAbsent(measure, unused -> new ArrayList<>()).add(i);
        }
        var bars = new ArrayList<CounterBar>();
        for (var entry : byMeasure.entrySet()) {
            int measure = entry.getKey();
            var region = score.measures().get(measure);
            if (entry.getValue().size() != 13 || region.cadenceQuarterBeats() != 0
                    || measure == 0 && score.openingPickup()) continue;
            var upper = new ArrayList<Integer>();
            var bass = new ArrayList<Integer>();
            boolean literal = true;
            for (int i : entry.getValue()) {
                var note = notes.get(i);
                if (note.kind() != ScoreNoteEvent.Kind.PITCHED || note.staffCount() != 2
                        || note.staffIndex() < 0 || note.staffIndex() > 1
                        || note.visualSize() != ScoreNoteEvent.VisualSize.FULL || note.crossStaffBeam()
                        || note.augmentationDots() != 0 || note.leadingRestBeats() != 0
                        || (note.articulations() & NoteOrnament.GRACE) != 0
                        || beams.noteOrigins().get(i).isEmpty()) {
                    literal = false;
                    break;
                }
                (note.staffIndex() == 0 ? upper : bass).add(i);
            }
            if (!literal || upper.size() != 9 || bass.size() != 4) continue;
            List<List<Integer>> upperColumns = counterColumns(upper, notes);
            List<List<Integer>> bassColumns = counterColumns(bass, notes);
            if (upperColumns.size() != 7 || bassColumns.size() != 2
                    || bassColumns.stream().anyMatch(column -> column.size() != 2)) continue;
            int quarter = upperColumns.get(0).size() == 3 ? 0 : 6;
            if (upperColumns.get(quarter).size() != 3) continue;
            var firstTriple = upperColumns.subList(quarter == 0 ? 1 : 0, quarter == 0 ? 4 : 3);
            var secondTriple = upperColumns.subList(quarter == 0 ? 4 : 3, quarter == 0 ? 7 : 6);
            if (!counterGroup(firstTriple, score, written, allowDetachedEndpoint)
                    || !counterGroup(secondTriple, score, written, allowDetachedEndpoint))
                continue;
            if (!counterQuarter(upperColumns.get(quarter), notes, 0)
                    || !counterQuarter(bassColumns.get(0), notes, 1)
                    || !counterQuarter(bassColumns.get(1), notes, 0)) continue;
            int restColumn = quarter == 0 ? 1 : 3;
            int lastBeat = quarter == 0 ? 4 : 6;
            if (Math.abs(counterX(upperColumns.get(0), notes) - counterX(bassColumns.get(0), notes)) > .022f
                    || Math.abs(counterX(upperColumns.get(lastBeat), notes) - counterX(bassColumns.get(1), notes)) > .022f
                    || Math.abs(counterX(upperColumns.get(restColumn), notes) - rests.get(measure).positionInMeasure()) > .022f)
                continue;
            bars.add(new CounterBar(upperColumns, bassColumns));
        }
        return bars;
    }

    private static List<List<Integer>> counterColumns(List<Integer> members, List<ScoreNoteEvent> notes) {
        members.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
        var columns = new ArrayList<List<Integer>>();
        for (int i : members) {
            if (columns.isEmpty() || notes.get(i).positionInMeasure()
                    - counterX(columns.get(columns.size() - 1), notes) > .018f)
                columns.add(new ArrayList<>());
            columns.get(columns.size() - 1).add(i);
        }
        return columns;
    }

    private static float counterX(List<Integer> column, List<ScoreNoteEvent> notes) {
        return notes.get(column.get(0)).positionInMeasure();
    }

    private static boolean counterQuarter(List<Integer> column, List<ScoreNoteEvent> notes, double after) {
        for (int i : column) {
            var note = notes.get(i);
            if (note.beamCount() != 0 || note.tupletDivisor() != 1
                    || note.unbeamedDurationBeats() != 1 || note.followingRestBeats() != after) return false;
        }
        return true;
    }

    private static boolean counterGroup(
            List<List<Integer>> group, ScorePageInterpretation score, boolean written,
            boolean allowDetachedEndpoint) {
        var notes = score.notes();
        if (group.stream().anyMatch(column -> column.size() != 1)) return false;
        float first = counterX(group.get(0), notes);
        float middle = counterX(group.get(1), notes);
        float last = counterX(group.get(2), notes);
        if (middle - first < .04f || last - middle < .04f
                || Math.abs((last - middle) - (middle - first)) > .22f * (last - first))
            return false;
        var beamSource = score.beamSource();
        var owners = new java.util.HashSet<ScoreBeamSource.Anchor>();
        int firstIndex = group.get(0).get(0);
        var lead = notes.get(firstIndex);
        int stem = lead.stemDirection();
        boolean detached = allowDetachedEndpoint && lead.beamCount() == 0 && lead.unbeamedDurationBeats() == 1
                && lead.boundaryTies() == 0 && !lead.tiedFromPrevious();
        for (var column : group) {
            int i = column.get(0);
            var n = notes.get(i);
            boolean endpoint = detached && i == firstIndex;
            if (stem == 0 || n.stemDirection() != stem
                    || !endpoint && (n.beamCount() != 1 || n.unbeamedDurationBeats() != 0)
                    || n.followingRestBeats() != 0
                    || n.tupletDivisor() != (written ? 3 : 1)
                    || n.tupletNormalNotes() != (written ? 2 : 1)) return false;
            owners.add(beamSource.noteOrigins().get(i).orElseThrow());
        }
        boolean retainedBridge = false;
        for (var beam : beamSource.groups()) {
            if (beam.columns().stream().noneMatch(c -> c.members().stream().anyMatch(owners::contains)))
                continue;
            if (detached && (beam.columns().size() != 2
                        || beam.columns().stream().anyMatch(c -> c.members().contains(
                                beamSource.noteOrigins().get(firstIndex).orElseThrow())))
                    || !beam.hooks().isEmpty() || beam.tupletMark() != null
                    || beam.bridges().stream().anyMatch(mask -> mask != 1)
                    || beam.columns().stream().anyMatch(c -> c.members().size() != 1
                            || !owners.contains(c.members().get(0)))) return false;
            retainedBridge = true;
        }
        return retainedBridge;
    }

    /** Complete a proved counter-staff measure when a single beam endpoint reads as a quarter. */
    private static ScorePageInterpretation restoreCounterStaffEndpoints(ScorePageInterpretation score,
            ScoreMeterChange meter, byte[] labels, byte[] gray, byte[] raw, int width, int height) {
        var candidates = counterStaffBars(score, false, true);
        if (candidates.isEmpty()) return score;
        var notes = score.notes();
        List<ScoreNoteEvent> corrected = null;
        var beams = score.beamSource();
        var changed = new java.util.HashSet<Integer>();
        List<PlayingTechniqueDetector.Staff> staffs = null;
        for (var row : candidates) {
            var upper = row.upper();
            var detached = upper.stream().filter(column -> column.size() == 1)
                    .map(column -> column.get(0)).filter(i -> notes.get(i).beamCount() == 0).toList();
            if (detached.size() != 1) continue;
            int index = detached.get(0);
            var lead = notes.get(index);
            int measure = lead.measureIndex();
            var time = meter;
            for (var change : score.meterChanges()) {
                if (change.measureIndex() > measure) break;
                time = change;
            }
            if (time != null && (time.numerator() != 3 || time.denominator() != 4)) continue;
            var region = score.measures().get(measure);
            int start = upper.indexOf(List.of(index));
            var group = upper.subList(start, start + 3).stream().map(column -> column.get(0)).toList();
            var peer = notes.get(group.get(1));
            if (staffs == null) staffs = OmrScoreInterpreter.techniqueStaffs(labels, gray, width, height, score.measures());
            var staff = staffs.stream().filter(s -> s.count() == 2 && s.index() == 0
                            && (s.top() + s.bottom()) * .5f / height >= region.top()
                            && (s.top() + s.bottom()) * .5f / height <= region.bottom())
                    .min(Comparator.comparingDouble(s -> Math.abs(s.top() - lead.pageY() * height))).orElse(null);
            if (staff == null || !pairedCounterStaffEndpoint(gray, raw, width, height, region, lead, peer, staff.gap()))
                continue;
            var projected = ClosedArpeggioTriplets.replaceGroups(beams, group, List.of(List.of(1, 1)), 0);
            if (projected == beams) continue;
            beams = projected;
            if (corrected == null) corrected = new ArrayList<>(notes);
            corrected.set(index, lead.withBeamAndStem(1, lead.stemDirection(), 0));
            changed.add(index);
        }
        if (corrected == null) return score;
        return score.withBeamSource(beams).withNotes(corrected, IntStream.range(0, notes.size()).boxed().toList())
                .withClockContextSource(score.clockContextSource().withoutNoteObservations(changed));
    }

    private static boolean pairedCounterStaffEndpoint(byte[] gray, byte[] raw, int width, int height,
            MeasureRegion region, ScoreNoteEvent lead, ScoreNoteEvent peer, float gap) {
        if (gap < 13 || gap > 26) return false;
        float x = bassPageX(lead, region, width), y = lead.pageY() * height;
        int direction = -lead.stemDirection();
        var budget = new PrintedBeamShafts.Budget(800_000);
        var a = PrintedBeamShafts.at(gray, width, height, x, y, gap, budget);
        var b = PrintedBeamShafts.at(gray, width, height, bassPageX(peer, region, width), peer.pageY() * height,
                gap, budget);
        if (a.size() != 1 || b.size() != 1 || a.get(0).direction() != direction
                || b.get(0).direction() != direction) return false;
        var left = a.get(0);
        var right = b.get(0);
        int flank = Math.round(gap * .27f);
        int headward = Math.round(y + direction * gap * .50f);
        int railward = left.endY() - direction * Math.round(gap * .32f);
        if (left.left() - flank < 0 || left.left() + flank >= width || right.left() <= left.left()
                || Math.min(headward, railward) < 0 || Math.max(headward, railward) >= height
                || (railward - headward) * direction < gap
                || !OmrScoreInterpreter.bassShaftContrast(gray, raw, width, left.left(),
                        Math.min(headward, railward), Math.max(headward, railward), flank, true, .74f, gap * .34f))
            return false;
        return WrappedEighthTriplets.matchesBeamRails(gray, width, height, left, right, gap, 1)
                && WrappedEighthTriplets.matchesBeamRails(raw, width, height, left, right, gap, 1);
    }

    static ScorePageInterpretation restoreCounterStaffRatios(ScorePageInterpretation score) {
        var bars = counterStaffBars(score, false);
        if (bars.isEmpty()) return score;
        var notes = new ArrayList<>(score.notes());
        for (var bar : bars)
            for (var column : bar.upper())
                if (column.size() == 1) {
                    int owner = column.get(0);
                    notes.set(owner, notes.get(owner).withTupletRatio(3, 2));
                }
        return score.withNotes(notes, IntStream.range(0, notes.size()).boxed().toList())
                .withClockContextSource(score.clockContextSource());
    }

    /** Two triplets and a quarter fill three beats over the two lower quarters and rest. */
    static BitSet closedCounterStaffMeasures(ScorePageInterpretation score) {
        var closed = new BitSet();
        for (var bar : counterStaffBars(score, true))
            closed.set(score.notes().get(bar.upper().get(0).get(0)).measureIndex());
        return closed;
    }

    static java.util.Map<ScoreNoteEvent, Double> counterStaffOnsets(ScorePageInterpretation score) {
        var bars = counterStaffBars(score, true);
        if (bars.isEmpty()) return java.util.Map.of();
        var notes = score.notes();
        var beats = new java.util.IdentityHashMap<ScoreNoteEvent, Double>();
        for (var bar : bars) {
            int thirds = 0;
            for (var column : bar.upper()) {
                for (int index : column) beats.put(notes.get(index), thirds / 3.0);
                thirds += column.size() == 1 ? 1 : 3;
            }
            for (int index : bar.bass().get(0)) beats.put(notes.get(index), 0.0);
            for (int index : bar.bass().get(1)) beats.put(notes.get(index), 2.0);
        }
        return beats;
    }

    /** Four independent bass quarters bound four single-rail triplets under an upper melody. */
    /** Recover missing upper beam groups only when two independent voices fill the bar as written. */
    static ScorePageInterpretation restoreBassAnchoredTriplets(
            ScorePageInterpretation score, byte[] labels, byte[] raw, int width, int height,
            ScoreMeterChange inherited) {
        return restoreBassAnchoredTriplets(score, labels, raw, width, height, inherited, null);
    }

    private static ScorePageInterpretation restoreBassAnchoredTriplets(
            ScorePageInterpretation score, byte[] labels, byte[] raw, int width, int height,
            ScoreMeterChange inherited, byte[] prepared) {
        if (raw == null || labels == null || width < 1 || height < 1
                || raw.length != (long) width * height || labels.length != raw.length) return score;
        var notes = score.notes();
        var measures = score.measures();
        var beams = score.beamSource();
        if (notes.size() < 18 || beams.noteOrigins().size() != notes.size()) return score;
        var ordered = new ArrayList<List<Integer>>(measures.size());
        for (int i = 0; i < measures.size(); i++) ordered.add(new ArrayList<>());
        for (int i = 0; i < notes.size(); i++) ordered.get(notes.get(i).measureIndex()).add(i);
        var rests = new BitSet();
        for (var rest : score.rests()) rests.set(rest.measureIndex());
        List<ScoreNoteEvent> updated = null;
        List<PlayingTechniqueDetector.Staff> staffs = null;
        var meter = inherited;
        int nextMeter = 0;
        for (int m = 0; m < measures.size(); m++) {
            while (nextMeter < score.meterChanges().size()
                    && score.meterChanges().get(nextMeter).measureIndex() <= m)
                meter = score.meterChanges().get(nextMeter++);
            var indices = ordered.get(m);
            var region = measures.get(m);
            if (rests.get(m) || region.cadenceQuarterBeats() != 0 || m == 0 && score.openingPickup()
                    || (prepared == null ? indices.size() != 18 && indices.size() != 20 : indices.size() != 19)
                    || meter != null && meter.numerator() != meter.denominator())
                continue;
            var moving = bassAnchoredOwners(notes, indices);
            if (moving.isEmpty() || !needsSingleBeamRecovery(beams, moving)) continue;
            if (staffs == null)
                staffs = OmrScoreInterpreter.techniqueStaffs(labels, raw, width, height, measures);
            float headY = notes.get(moving.get(0).get(0)).pageY() * height;
            var staff = staffs.stream().filter(s -> s.index() == 0 && s.count() == 2)
                    .min(Comparator.comparingDouble(s -> Math.abs((s.top() + s.bottom()) * .5f - headY)));
            if (staff.isEmpty()) continue;
            float gap = staff.get().gap();
            float[] xs = new float[3], ys = new float[3];
            boolean proved = true;
            for (int group = 0; group < 4; group++) {
                for (int j = 0; j < 3; j++) {
                    var note = notes.get(moving.get(group * 3 + j).get(0));
                    xs[j] = bassPageX(note, region, width);
                    ys[j] = note.pageY() * height;
                }
                var first = moving.get(0);
                if (group == 0 && first.size() == 2) {
                    var mate = notes.get(first.get(1));
                    if (!closedOpeningDyad(raw, prepared, width, height, xs, ys,
                            mate.pageY() * height, gap)) {
                        proved = false;
                        break;
                    }
                } else if (!CompleteBeamGroupInk.provesClosedDownstemTriple(raw, width, height, xs, ys, gap)
                        || prepared != null && !CompleteBeamGroupInk.provesClosedDownstemTriple(
                                prepared, width, height, xs, ys, gap)) {
                    proved = false;
                    break;
                }
            }
            if (!proved) continue;
            var rail = List.of(1, 1);
            var changed = ClosedArpeggioTriplets.replaceColumnGroups(beams, moving,
                    List.of(rail, rail, rail, rail), 4);
            if (changed == beams) continue;
            beams = changed;
            if (updated == null) updated = new ArrayList<>(notes);
            for (var column : moving)
                for (int i : column) updated.set(i, notes.get(i).withStemDirection(-1).withTupletRatio(3, 2));
        }
        return updated == null ? score : score.withBeamSource(beams)
                .withNotes(updated, IntStream.range(0, notes.size()).boxed().toList())
                .withClockContextSource(score.clockContextSource());
    }

    /** Simultaneous opposing notes can pull a decoded dyad column away from its source stem. */
    private static boolean closedOpeningDyad(byte[] raw, byte[] prepared, int width, int height,
            float[] xs, float[] ys, float secondY, float gap) {
        float knownX = xs[0], knownY = ys[0];
        int limit = Math.round(gap * 1.45f);
        for (int shift = -limit; shift <= limit; shift++) {
            float x = knownX + shift;
            if (!sharedDownstem(raw, width, height, x, knownY, secondY, gap)
                    || !sharedDownstem(prepared, width, height, x, knownY, secondY, gap)) continue;
            xs[0] = x;
            ys[0] = Math.max(knownY, secondY);
            if (CompleteBeamGroupInk.provesClosedDownstemTriple(raw, width, height, xs, ys, gap)
                    && CompleteBeamGroupInk.provesClosedDownstemTriple(prepared, width, height, xs, ys, gap))
                return true;
        }
        return false;
    }

    private static boolean sharedDownstem(byte[] gray, int width, int height, float x, float firstY,
            float secondY, float gap) {
        if (!FilledSparseBeamHead.matches(gray, width, height, x, firstY, gap)
                || !FilledSparseBeamHead.matches(gray, width, height, x, secondY, gap)) return false;
        var first = PairedTremoloInk.stem(gray, width, height, x, firstY, gap, -1);
        var second = PairedTremoloInk.stem(gray, width, height, x, secondY, gap, -1);
        return first != null && second != null && first.x() == second.x();
    }

    private static boolean needsSingleBeamRecovery(ScoreBeamSource beams, List<List<Integer>> moving) {
        var columns = new ArrayList<ScoreBeamSource.Column>(moving.size());
        for (var indices : moving) {
            var origins = indices.stream().map(beams.noteOrigins()::get).toList();
            if (origins.stream().anyMatch(java.util.Optional::isEmpty)) return false;
            var anchors = origins.stream().map(java.util.Optional::orElseThrow).toList();
            if (anchors.size() == 2 && (anchors.get(0).equals(anchors.get(1))
                    || anchors.get(0).pageIndex() != anchors.get(1).pageIndex())) return false;
            columns.add(new ScoreBeamSource.Column(anchors));
        }
        for (int first = 0; first < columns.size(); first += 3) {
            var expected = columns.subList(first, first + 3);
            if (beams.groups().stream().noneMatch(group -> group.columns().equals(expected)
                    && group.bridges().equals(List.of(1, 1)))) return true;
        }
        return false;
    }

    private static List<List<Integer>> bassAnchoredOwners(List<ScoreNoteEvent> notes, List<Integer> indices) {
        var moving = new ArrayList<Integer>();
        var melody = new ArrayList<ScoreNoteEvent>();
        var bass = new ArrayList<ScoreNoteEvent>();
        for (int i : indices) {
            var note = notes.get(i);
            if (note.staffCount() != 2 || note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || note.visualSize() != ScoreNoteEvent.VisualSize.FULL || note.crossStaffBeam()
                    || note.tupletDivisor() != 1 || note.tupletNormalNotes() != 1
                    || note.augmentationDots() != 0 || note.leadingRestBeats() != 0
                    || note.followingRestBeats() != 0 || (note.articulations() & NoteOrnament.GRACE) != 0)
                return List.of();
            if (note.staffIndex() == 0 && note.beamCount() == 1
                    && note.stemDirection() <= 0 && note.unbeamedDurationBeats() == 0) moving.add(i);
            else if (note.staffIndex() == 0 && note.beamCount() == 0 && note.stemDirection() == 1
                    && (note.unbeamedDurationBeats() == 1 || note.unbeamedDurationBeats() == 2)) melody.add(note);
            else if (note.staffIndex() == 1 && note.beamCount() == 0 && note.stemDirection() == 1
                    && note.unbeamedDurationBeats() == 1) bass.add(note);
            else return List.of();
        }
        boolean openingDyad = moving.size() == 13 && melody.size() == 2;
        if (moving.size() != 12 && !openingDyad || bass.size() != 4 || (melody.size() != 2 && melody.size() != 4))
            return List.of();
        moving.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
        var columns = new ArrayList<List<Integer>>(12);
        int next = 0;
        if (openingDyad) {
            var a = notes.get(moving.get(0));
            var b = notes.get(moving.get(1));
            if (Math.abs(a.positionInMeasure() - b.positionInMeasure()) > .006f || a.staffStep() == b.staffStep())
                return List.of();
            columns.add(List.of(moving.get(0), moving.get(1)));
            next = 2;
        }
        for (; next < moving.size(); next++) columns.add(List.of(moving.get(next)));
        var byX = Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure);
        bass.sort(byX);
        melody.sort(byX);
        int beat = 0;
        for (var n : melody) {
            if (beat >= 4 || Math.abs(n.positionInMeasure()
                    - notes.get(columns.get(beat * 3).get(0)).positionInMeasure()) > .018f) return List.of();
            beat += (int) n.unbeamedDurationBeats();
        }
        if (beat != 4) return List.of();
        for (int i = 0; i < bass.size(); i++)
            if (Math.abs(bass.get(i).positionInMeasure()
                    - notes.get(columns.get(i * 3).get(0)).positionInMeasure())
                    > (openingDyad && i == 0 ? .030f : .018f)) return List.of();
        return columns;
    }

    private static int printedGroups(List<ScoreNoteEvent> notes, List<Integer> indices) {
        int marks = 0;
        float min = Float.MAX_VALUE, max = 0;
        for (int i = 0; i < ATTACKS; i++) {
            var n = notes.get(indices.get(i));
            if (n.staffIndex() != 0 || n.staffCount() != 1 || n.kind() != ScoreNoteEvent.Kind.PITCHED
                    || n.beamCount() != 1 || n.augmentationDots() != 0 || n.crossStaffBeam()
                    || n.unbeamedDurationBeats() != 0 || n.tiedFromPrevious() || n.boundaryTies() != 0
                    || n.leadingRestBeats() != 0 || n.followingRestBeats() != 0
                    || n.visualSize() != ScoreNoteEvent.VisualSize.FULL
                    || n.clefBottomDiatonic() == ScoreNoteEvent.CLEF_UNKNOWN
                    || (n.articulations() & NoteOrnament.GRACE) != 0 || Math.abs(n.stemDirection()) != 1
                    || !(n.tupletDivisor() == 1 || n.tupletDivisor() == 3 && n.tupletNormalNotes() == 2))
                return -1;
            if (i > 0) {
                var previous = notes.get(indices.get(i - 1));
                float step = n.positionInMeasure() - previous.positionInMeasure();
                if (step <= 0 || n.clefBottomDiatonic() != previous.clefBottomDiatonic()
                        || i % 3 != 0 && (n.tupletDivisor() != previous.tupletDivisor()
                                || n.stemDirection() != previous.stemDirection())) return -1;
                min = Math.min(min, step);
                max = Math.max(max, step);
            }
            if (i % 3 == 0 && n.tupletDivisor() == 3) marks |= 1 << (i / 3);
        }
        return max <= min * 1.22f ? marks : -1;
    }

    private static boolean sameWrittenPitches(List<ScoreNoteEvent> notes, List<Integer> a, List<Integer> b) {
        for (int i = 0; i < ATTACKS; i++) {
            var x = notes.get(a.get(i));
            var y = notes.get(b.get(i));
            if (x.clefBottomDiatonic() != y.clefBottomDiatonic() || x.staffStep() != y.staffStep()
                    || x.writtenAccidental() != y.writtenAccidental() || x.octaveShift() != y.octaveShift())
                return false;
        }
        return true;
    }

    private static boolean independentBeams(
            List<ScoreNoteEvent> notes, List<Integer> owners, List<MeasureRegion> bars, int at,
            byte[] labels, byte[] gray, int width, int height) {
        var bar = bars.get(at);
        float gap = (bar.bottom() - bar.top()) * height / 8.2f;
        if (gap < 10 || gap > 30) return false;
        var budget = new PrintedBeamShafts.Budget(800_000);
        var shafts = new ArrayList<PrintedBeamShafts.Shaft>(ATTACKS);
        float[] xs = new float[ATTACKS], ys = new float[ATTACKS];
        for (int i = 0; i < ATTACKS; i++) {
            var n = notes.get(owners.get(i));
            xs[i] = (bar.left() + n.positionInMeasure() * (bar.right() - bar.left())) * width;
            ys[i] = n.pageY() * height;
            var source = PrintedBeamShafts.at(gray, width, height, xs[i], ys[i], gap, budget);
            if (source.size() != 1 || source.get(0).direction() != -n.stemDirection()) return false;
            shafts.add(source.get(0));
        }
        if (!WrappedMeasureBoundaries.confirmsClosedTripletBar(gray, width, height, bar, xs[0], xs[11])
                && !(WrappedMeasureBoundaries.confirmsShaftBoundedInitialStaffBar(
                        gray, width, height, bars, at, xs[0], shafts.get(0).left())
                        && WrappedMeasureBoundaries.confirmsInitialStaffBarClosingEdge(
                                gray, width, height, bar, xs[11]))) return false;
        for (int i = 0; i < ATTACKS - 1; i++) {
            var dot = WrappedTripletDotInk.uniqueCore(gray, width, height, xs[i], ys[i], xs[i + 1], gap);
            if (dot != null && (notes.get(owners.get(i + 1)).writtenAccidental() != ScoreNoteEvent.ACCIDENTAL_NATURAL
                    || !WrappedTripletDotOwnership.naturalOwnsDot(
                            gray, labels, width, height, dot, xs[i + 1], ys[i + 1], gap))) return false;
            var a = shafts.get(i);
            var b = shafts.get(i + 1);
            if (i % 3 == 2) {
                if (a.direction() == b.direction()
                        && !WrappedEighthTriplets.cutBetweenRecoveredGroups(
                                gray, width, height, bar, a, b, gap)) return false;
            } else if (a.direction() != b.direction()
                    || !WrappedEighthTriplets.matchesBeamRails(gray, width, height, a, b, gap, 1))
                return false;
        }
        return true;
    }
}
