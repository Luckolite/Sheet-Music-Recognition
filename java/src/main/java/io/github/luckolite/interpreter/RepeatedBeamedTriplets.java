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
        return changed == null ? score : score.withBeamSource(beams)
                .withNotes(changed, IntStream.range(0, notes.size()).boxed().toList())
                .withClockContextSource(score.clockContextSource());
    }

    private static boolean ordinaryBassEighth(ScoreNoteEvent note) {
        return note.kind() == ScoreNoteEvent.Kind.PITCHED && note.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && note.beamCount() == 1 && note.stemDirection() == -1 && !note.crossStaffBeam()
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
        var a = PairedTremoloInk.stem(ink, width, height, xs[i], ys[i], gap, -1, 165);
        var middle = PairedTremoloInk.stem(ink, width, height, xs[i + 1], ys[i + 1], gap, -1, 165);
        var b = PairedTremoloInk.stem(ink, width, height, xs[i + 2], ys[i + 2], gap, -1, 165);
        if (a == null || b == null || middle == null || a.x() >= middle.x() || middle.x() >= b.x()) return false;
        var left = new PrintedBeamShafts.Shaft(a.x(), a.x(), a.headY(), a.endY(), 1, List.of());
        var right = new PrintedBeamShafts.Shaft(b.x(), b.x(), b.headY(), b.endY(), 1, List.of());
        var rail = WrappedTripletRailInk.bestRibbon(ink, width, height, left, right, gap);
        if (rail.coverage() < .92f || Math.abs(rail.leftY() - a.endY()) > gap * .43f
                || Math.abs(rail.rightY() - b.endY()) > gap * .43f
                || Math.abs(rail.rightY() - rail.leftY()) > (b.x() - a.x()) * .35f) return false;
        int radius = Math.round(gap * .27f), minimum = (int) Math.ceil(gap * .37f);
        for (int end : new int[]{0, 1}) {
            int side = end == 0 ? -1 : 1;
            int x = (end == 0 ? a.x() : b.x()) + side * Math.round(gap * .54f);
            int y = end == 0 ? rail.leftY() : rail.rightY();
            if (x < 0 || x >= width || y - radius < 0 || y + radius >= height
                    || WrappedTripletRailInk.thickStaffBeamEnd(ink, width, x, y, radius, minimum) >= 0)
                return false;
        }
        float slope = (rail.rightY() - rail.leftY()) / (float) (b.x() - a.x());
        int top = middle.headY() + Math.round(gap * .40f);
        for (int shift = -Math.round(gap * .30f); shift <= Math.round(gap * .30f); shift++) {
            int tipX = middle.x() + shift;
            int bottom = Math.round(rail.leftY() + slope * (tipX - a.x()));
            if (bottom - top < gap * 2 || bottom >= height || top < 0) continue;
            int blanks = 0, support = 0;
            for (int y = top; y <= bottom; y++) {
                int x = middle.x() + Math.round(shift * (y - top) / (float) (bottom - top));
                if (x < 1 || x + 1 >= width) break;
                int p = y * width + x;
                if ((ink[p] & 255) < 165 || (ink[p - 1] & 255) < 165 || (ink[p + 1] & 255) < 165) {
                    support++;
                    blanks = 0;
                } else if (++blanks > 3) break;
            }
            if (support >= (bottom - top + 1) * .94f) return true;
        }
        return false;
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
            if (!counterGroup(firstTriple, score, written) || !counterGroup(secondTriple, score, written))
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
            List<List<Integer>> group, ScorePageInterpretation score, boolean written) {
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
        int stem = notes.get(group.get(0).get(0)).stemDirection();
        for (var column : group) {
            int i = column.get(0);
            var n = notes.get(i);
            if (stem == 0 || n.stemDirection() != stem || n.beamCount() != 1
                    || n.unbeamedDurationBeats() != 0 || n.followingRestBeats() != 0
                    || n.tupletDivisor() != (written ? 3 : 1)
                    || n.tupletNormalNotes() != (written ? 2 : 1)) return false;
            owners.add(beamSource.noteOrigins().get(i).orElseThrow());
        }
        boolean retainedBridge = false;
        for (var beam : beamSource.groups()) {
            if (beam.columns().stream().noneMatch(c -> c.members().stream().anyMatch(owners::contains)))
                continue;
            if (!beam.hooks().isEmpty() || beam.tupletMark() != null
                    || beam.bridges().stream().anyMatch(mask -> mask != 1)
                    || beam.columns().stream().anyMatch(c -> c.members().size() != 1
                            || !owners.contains(c.members().get(0)))) return false;
            retainedBridge = true;
        }
        return retainedBridge;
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
                    || (indices.size() != 18 && indices.size() != 20)
                    || meter != null && meter.numerator() != meter.denominator())
                continue;
            var moving = bassAnchoredOwners(notes, indices);
            if (moving.isEmpty() || !needsSingleBeamRecovery(beams, moving)) continue;
            if (staffs == null)
                staffs = OmrScoreInterpreter.techniqueStaffs(labels, raw, width, height, measures);
            float headY = notes.get(moving.get(0)).pageY() * height;
            var staff = staffs.stream().filter(s -> s.index() == 0 && s.count() == 2)
                    .min(Comparator.comparingDouble(s -> Math.abs((s.top() + s.bottom()) * .5f - headY)));
            if (staff.isEmpty()) continue;
            float gap = staff.get().gap();
            float[] xs = new float[3], ys = new float[3];
            boolean proved = true;
            for (int group = 0; group < 4; group++) {
                for (int j = 0; j < 3; j++) {
                    var note = notes.get(moving.get(group * 3 + j));
                    xs[j] = (region.left() + (region.right() - region.left())
                            * note.positionInMeasure()) * width;
                    ys[j] = note.pageY() * height;
                }
                if (!CompleteBeamGroupInk.provesClosedDownstemTriple(raw, width, height, xs, ys, gap)) {
                    proved = false;
                    break;
                }
            }
            if (!proved) continue;
            var rail = List.of(1, 1);
            var changed = ClosedArpeggioTriplets.replaceGroups(beams, moving,
                    List.of(rail, rail, rail, rail), 4);
            if (changed == beams) continue;
            beams = changed;
            if (updated == null) updated = new ArrayList<>(notes);
            for (int i : moving)
                updated.set(i, notes.get(i).withStemDirection(-1).withTupletRatio(3, 2));
        }
        return updated == null ? score : score.withBeamSource(beams)
                .withNotes(updated, IntStream.range(0, notes.size()).boxed().toList())
                .withClockContextSource(score.clockContextSource());
    }

    private static boolean needsSingleBeamRecovery(ScoreBeamSource beams, List<Integer> moving) {
        var origins = moving.stream().map(beams.noteOrigins()::get).toList();
        if (origins.stream().anyMatch(java.util.Optional::isEmpty)) return false;
        var columns = origins.stream().map(origin -> new ScoreBeamSource.Column(List.of(origin.orElseThrow())))
                .toList();
        for (int first = 0; first < columns.size(); first += 3) {
            var expected = columns.subList(first, first + 3);
            if (beams.groups().stream().noneMatch(group -> group.columns().equals(expected)
                    && group.bridges().equals(List.of(1, 1)))) return true;
        }
        return false;
    }

    private static List<Integer> bassAnchoredOwners(List<ScoreNoteEvent> notes, List<Integer> indices) {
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
        if (moving.size() != 12 || bass.size() != 4 || (melody.size() != 2 && melody.size() != 4))
            return List.of();
        moving.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
        var byX = Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure);
        bass.sort(byX);
        melody.sort(byX);
        int beat = 0;
        for (var n : melody) {
            if (beat >= 4 || Math.abs(n.positionInMeasure()
                    - notes.get(moving.get(beat * 3)).positionInMeasure()) > .018f) return List.of();
            beat += (int) n.unbeamedDurationBeats();
        }
        if (beat != 4) return List.of();
        for (int i = 0; i < bass.size(); i++)
            if (Math.abs(bass.get(i).positionInMeasure()
                    - notes.get(moving.get(i * 3)).positionInMeasure()) > .018f) return List.of();
        return moving;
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
