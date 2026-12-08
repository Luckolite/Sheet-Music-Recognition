// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
// Adapted from Music Sheets: standalone package and platform-independent diagnostics.
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;

/**
 * Reads printed triplets and beamed five- or seven-in-four groups from numeral and attack geometry.
 */
final class TripletRhythmDetector extends TripletOnsetOwnership {
    private TripletRhythmDetector() {}

    record Rhythm(List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests) {}

    private static final class PrintedStaffs {
        private List<RawStaffLineDetector.StaffLines> lines;

        List<RawStaffLineDetector.StaffLines> detect(byte[] gray, int width, int height) {
            if (lines == null) lines = RawStaffLineDetector.detectPrepared(gray, width, height);
            return lines;
        }
    }

    /**
     * A printed rest occupies one rhythmic slot just as a chord attack does. Virtual events are
     * used only for grouping and never returned as sounding notes.
     */
    /** Use the literal rest and both bracket arms to bind three equal eighth-note slots. */
    private static List<ScoreNoteEvent> markHookedRestTriplets(
            List<ScoreNoteEvent> marked, int noteCount, List<ScoreRestEvent> rests,
            List<Integer> restIndices, List<MeasureRegion> measures, byte[] gray, byte[] source,
            int width, int height) {
        List<ScoreNoteEvent> result = marked;
        for (int slot = 0; slot < restIndices.size(); slot++) {
            var rest = rests.get(restIndices.get(slot));
            int m = rest.measureIndex();
            if (rest.durationBeats() != .5 || rest.staffCount() != 1 || m < 0 || m >= measures.size()
                    || result.get(noteCount + slot).tupletDivisor() != 1) continue;
            int left = -1, right = -1;
            float position = rest.positionInMeasure(), low = -1, high = 2;
            for (int i = 0; i < noteCount; i++) {
                var note = result.get(i);
                if (note.measureIndex() != m || note.staffIndex() != rest.staffIndex()
                        || note.staffCount() != rest.staffCount()) continue;
                float x = note.positionInMeasure();
                if (x > low && x <= position) { left = i; low = x; }
                if (x < high && x >= position) { right = i; high = x; }
            }
            if (left < 0 || right < 0 || left == right || Math.min(position - low, high - position) <= .018f)
                continue;
            var a = result.get(left);
            var b = result.get(right);
            if (!canShareEighthRestBracket(a) || !canShareEighthRestBracket(b)) continue;
            boolean conflict = false;
            for (int i = 0; i < noteCount && !conflict; i++) {
                var note = result.get(i);
                conflict = i != left && i != right && sameVoice(a, note)
                        && note.positionInMeasure() >= low - .012f
                        && note.positionInMeasure() <= high + .012f;
            }
            for (var other : rests)
                if (other != rest && other.measureIndex() == m && other.staffIndex() == rest.staffIndex()
                        && other.positionInMeasure() > low && other.positionInMeasure() < high)
                    conflict = true;
            if (conflict) continue;
            var bar = measures.get(m);
            float gap = (bar.bottom() - bar.top()) * height / 8;
            float x1 = width * (bar.left() + low * (bar.right() - bar.left()));
            float x2 = width * (bar.left() + high * (bar.right() - bar.left()));
            float top = height * Math.min(a.pageY(), b.pageY()), bottom = height * Math.max(a.pageY(), b.pageY());
            boolean above = sharedRestBracket(gray, source, width, height, x1, x2, top, bottom, gap, 1);
            boolean below = sharedRestBracket(gray, source, width, height, x1, x2, top, bottom, gap, -1);
            if (above == below) continue;
            if (result == marked) result = new ArrayList<>(marked);
            result.set(left, a.withTupletRatio(3, 2));
            result.set(right, b.withTupletRatio(3, 2));
            result.set(noteCount + slot, result.get(noteCount + slot).withTupletRatio(3, 2));
        }
        return result;
    }

    private static boolean canShareEighthRestBracket(ScoreNoteEvent note) {
        return note.kind() == ScoreNoteEvent.Kind.PITCHED && note.beamCount() == 1
                && note.augmentationDots() == 0 && !note.crossStaffBeam()
                && (note.articulations() & NoteOrnament.GRACE) == 0
                && (note.tupletDivisor() == 1 || note.tupletDivisor() == 3 && note.tupletNormalNotes() == 2);
    }

    private static boolean sharedRestBracket(byte[] gray, byte[] source, int width, int height,
            float x1, float x2, float top, float bottom, float gap, int side) {
        var raw = HookedQuarterEighth.findRestBracket(source, width, height, x1, x2,
                top, bottom, gap, side);
        if (raw == null) return false;
        var comparison = HookedQuarterEighth.findRestBracket(gray, width, height, x1, x2,
                top, bottom, gap, side);
        return comparison != null && Math.abs(raw.left() - comparison.left()) <= gap * .2f
                && Math.abs(raw.right() - comparison.right()) <= gap * .2f
                && Math.abs(raw.top() - comparison.top()) <= gap * .2f
                && Math.abs(raw.bottom() - comparison.bottom()) <= gap * .2f;
    }

    private static List<ScoreNoteEvent> markNestedSextuplets(
            List<ScoreNoteEvent> marked, int noteCount, List<ScoreRestEvent> rests,
            List<Integer> restIndices, List<MeasureRegion> measures,
            byte[] gray, byte[] sourceGray, int width, int height) {
        List<ScoreNoteEvent> result = marked;
        var noteIndicesByMeasure = new java.util.HashMap<Integer, List<Integer>>();
        for (int i = 0; i < noteCount; i++)
            noteIndicesByMeasure.computeIfAbsent(marked.get(i).measureIndex(), ignored -> new ArrayList<>()).add(i);
        for (int slot = 0; slot < restIndices.size(); slot++) {
            var rest = rests.get(restIndices.get(slot));
            if (rest.durationBeats() != .5 || rest.staffCount() != 1
                    || rest.measureIndex() < 0 || rest.measureIndex() >= measures.size()) continue;
            var following = new ArrayList<Integer>(6);
            for (int i : noteIndicesByMeasure.getOrDefault(rest.measureIndex(), List.of())) {
                var note = marked.get(i);
                if (note.staffIndex() == rest.staffIndex() && note.staffCount() == rest.staffCount()
                        && note.positionInMeasure() > rest.positionInMeasure()) following.add(i);
            }
            if (following.size() != 6) continue;
            following.sort(Comparator.comparingDouble(i -> marked.get(i).positionInMeasure()));
            var measure = measures.get(rest.measureIndex());
            float start = measure.left() * width, span = (measure.right() - measure.left()) * width;
            float gap = (measure.bottom() - measure.top()) * height / 8;
            float restX = start + span * rest.positionInMeasure();
            float[] xs = new float[6], ys = new float[6];
            boolean eligible = true;
            for (int i = 0; i < following.size(); i++) {
                var note = marked.get(following.get(i));
                if (note.kind() != ScoreNoteEvent.Kind.PITCHED || note.crossStaffBeam()
                        || note.beamCount() != 2 || note.augmentationDots() != 0 || note.stemDirection() != 1
                        || (note.articulations() & NoteOrnament.GRACE) != 0) {
                    eligible = false;
                    break;
                }
                xs[i] = start + span * note.positionInMeasure();
                ys[i] = note.pageY() * height;
            }
            if (!eligible || rests.stream().anyMatch(other -> other.measureIndex() == rest.measureIndex()
                    && other.staffIndex() == rest.staffIndex()
                    && other.positionInMeasure() > rest.positionInMeasure())) continue;
            if (!hasNestedSextuplet(gray, width, height, xs, ys, restX, gap)
                    && (sourceGray == gray || !hasNestedSextuplet(sourceGray, width, height, xs, ys, restX, gap)))
                continue;
            if (result == marked) result = new ArrayList<>(marked);
            result.set(noteCount + slot, marked.get(noteCount + slot).withTupletRatio(3, 2));
            for (int i : following) result.set(i, marked.get(i).withTupletRatio(
                    ScoreNoteEvent.NESTED_SEXTUPLET_ACTUAL, ScoreNoteEvent.NESTED_SEXTUPLET_NORMAL));
        }
        return result;
    }

    private static boolean hasNestedSextuplet(byte[] gray, int width, int height,
            float[] xs, float[] ys, float restX, float gap) {
        return NestedSextupletPrint.prove(gray, width, height, xs, ys, restX, gap,
                (endpoint, near, top, bottom) ->
                        TupletBracketEvidence.connectedBracketHook(gray, width, height, endpoint, near, top, bottom, gap)) != null;
    }

    static Rhythm withRests(
            List<ScoreNoteEvent> notes,
            List<ScoreRestEvent> rests,
            List<MeasureRegion> measures,
            byte[] gray,
            int width,
            int height) {
        return withRests(notes, rests, measures, gray, gray, width, height);
    }

    static Rhythm withRests(
            List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests, List<MeasureRegion> measures,
            byte[] gray, byte[] sourceGray, int width, int height) {
        if (rests == null || rests.isEmpty()) {
            var marked = apply(notes, measures, gray, width, height);
            return new Rhythm(markMovingSeptuplets(marked, notes.size(), measures, gray, sourceGray, width, height), rests);
        }
        var printedStaffs = new PrintedStaffs();
        var aliases = new java.util.HashSet<>(septupletNumeralRests(notes, rests, measures, gray, width, height));
        List<ScoreNoteEvent> slots =
                new ArrayList<>(isolatedPrintedLanes(notes, measures, gray, width, height, printedStaffs));
        aliases.addAll(TripletRestAliases.aboveStaffQuarterRestAliases(slots, rests, measures, sourceGray, width, height));
        List<Integer> restIndices = new ArrayList<>();
        for (int restIndex = 0; restIndex < rests.size(); restIndex++) {
            ScoreRestEvent rest = rests.get(restIndex);
            if (rest.isFullMeasure() || aliases.contains(rest)) continue;
            double value = rest.durationBeats();
            int beams = value == .25 ? 2 : value == .5 ? 1 : value == 1 ? 0 : -1;
            restIndices.add(restIndex);
            // Unsupported or already scaled rest values remain barriers between
            // attack columns; omitting them could join notes across real silence.
            slots.add(
                    new ScoreNoteEvent(
                            rest.measureIndex(),
                            rest.positionInMeasure(),
                            0,
                            rest.staffIndex(),
                            rest.staffCount(),
                            rest.pageY(),
                            false,
                            0,
                            Math.max(0, beams),
                            2,
                            beams <= 0 ? (float) value : 0,
                            beams < 0 ? 2 : 1));
        }
        List<ScoreNoteEvent> marked =
                apply(
                        slots,
                        measures,
                        gray,
                        width,
                        height,
                        notes.size(),
                        new PrintedTupletBeamOwner.LiteralWork(8_000_000),
                        aliases.isEmpty() ? rests : rests.stream().filter(r -> !aliases.contains(r)).toList(),
                        printedStaffs);
        marked = markNestedSextuplets(marked, notes.size(), rests, restIndices, measures,
                gray, sourceGray, width, height);
        if (sourceGray != gray)
            marked = markHookedRestTriplets(marked, notes.size(), rests, restIndices, measures,
                    gray, sourceGray, width, height);
        marked = markMovingSeptuplets(marked, notes.size(), measures, gray, sourceGray, width, height);
        List<ScoreRestEvent> scaled = new ArrayList<>(rests);
        for (int i = 0; i < restIndices.size(); i++) {
            int index = restIndices.get(i);
            ScoreRestEvent rest = rests.get(index);
            if (marked.get(notes.size() + i).tupletDivisor() <= 1) continue;
            scaled.set(
                    index,
                    new ScoreRestEvent(
                            rest.measureIndex(),
                            rest.positionInMeasure(),
                            rest.pageY(),
                            rest.pageHeight(),
                            rest.staffIndex(),
                            rest.staffCount(),
                            rest.durationBeats() * marked.get(notes.size() + i).durationScale()));
        }
        var adjustments = new HashMap<MeasureStaff, List<RestAdjustment>>();
        for (int i = 0; i < rests.size(); i++) {
            ScoreRestEvent rest = rests.get(i);
            double delta = rest.durationBeats()
                    - (aliases.contains(rest) ? 0 : scaled.get(i).durationBeats());
            if (delta == 0) continue;
            var key = new MeasureStaff(rest.measureIndex(), rest.staffIndex(), rest.staffCount());
            adjustments.computeIfAbsent(key, ignored -> new ArrayList<>())
                    .add(new RestAdjustment(rest, delta));
        }

        var originalBars = new HashMap<MeasureStaff, List<ScoreNoteEvent>>();
        if (!adjustments.isEmpty()) {
            for (var original : notes) {
                var key = MeasureStaff.of(original);
                if (adjustments.containsKey(key))
                    originalBars.computeIfAbsent(key, ignored -> new ArrayList<>()).add(original);
            }
        }

        List<ScoreNoteEvent> result = new ArrayList<>(notes.size());
        for (int i = 0; i < notes.size(); i++) {
            ScoreNoteEvent original = notes.get(i), note = marked.get(i);
            var localAdjustments = adjustments.get(MeasureStaff.of(note));
            if (localAdjustments == null) {
                result.add(withAdjustedRests(note, 0, 0));
                continue;
            }
            var localNotes = originalBars.get(MeasureStaff.of(original));
            float position = original.positionInMeasure();
            float next = 1.01f;
            boolean first = true;
            for (var other : localNotes) {
                float otherPosition = other.positionInMeasure();
                if (otherPosition > position + .018f) next = Math.min(next, otherPosition);
                if (otherPosition < position - .018f) first = false;
            }
            boolean independentSustain = ScoreNoteTiming.hasIndependentSustain(original);
            double before = 0, after = 0;
            for (var adjustment : localAdjustments) {
                ScoreRestEvent rest = adjustment.rest();
                float restPosition = rest.positionInMeasure();
                if (restPosition < note.positionInMeasure()
                        && original.leadingRestBeats() + .001 >= rest.durationBeats()
                        && (first || !independentSustain && sustainAt(localNotes, restPosition)))
                    before += adjustment.delta();
                if (restPosition > note.positionInMeasure()
                        && restPosition < next
                        && (!independentSustain || restPosition > note.positionInMeasure() + .018f)
                        && original.followingRestBeats() + .001 >= rest.durationBeats())
                    after += adjustment.delta();
            }
            result.add(withAdjustedRests(note, before, after));
        }
        return new Rhythm(List.copyOf(result), scaled.stream().filter(r -> !aliases.contains(r)).toList());
    }

    private static boolean sustainAt(List<ScoreNoteEvent> notes, float position) {
        for (var note : notes) {
            if (Math.abs(note.positionInMeasure() - position) <= .018f
                    && ScoreNoteTiming.hasIndependentSustain(note)) return true;
        }
        return false;
    }

    private record RestAdjustment(ScoreRestEvent rest, double delta) {}

    private static ScoreNoteEvent withAdjustedRests(ScoreNoteEvent note, double before, double after) {
        float following = (float) Math.max(0, note.followingRestBeats() - after);
        float leading = (float) Math.max(0, note.leadingRestBeats() - before);
        if (Float.compare(following, note.followingRestBeats()) == 0
                && Float.compare(leading, note.leadingRestBeats()) == 0) return note;
        return new ScoreNoteEvent(
                note.measureIndex(),
                note.positionInMeasure(),
                note.staffStep(),
                note.staffIndex(),
                note.staffCount(),
                note.pageY(),
                note.tiedFromPrevious(),
                note.augmentationDots(),
                note.beamCount(),
                note.writtenAccidental(),
                note.unbeamedDurationBeats(),
                note.tupletDivisor(),
                following,
                note.articulations(),
                note.clefBottomDiatonic(),
                note.crossStaffBeam(),
                leading,
                note.compactOpening(),
                note.octaveShift(),
                note.boundaryTies(),
                note.tupletNormalNotes(),
                note.stemDirection(),
                note.kind(),
                note.visualSize(),
                note.harmonicSemitones(),
                note.openStringTouch());
    }

    private record SevenOwner(int measure, int staff, int count, float first, float last, Glyph glyph) {}

    /** The same printed numeral cannot also be an eighth rest inside its seven-note beam. */
    private static java.util.Set<ScoreRestEvent> septupletNumeralRests(
            List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests, List<MeasureRegion> measures,
            byte[] gray, int width, int height) {
        if (notes.size() < 7 || measures == null || gray == null
                || width <= 0 || height <= 0 || gray.length != (long) width * height)
            return java.util.Set.of();
        var candidates = rests.stream().filter(r -> r.kind() == ScoreRestEvent.Kind.LITERAL
                && r.durationBeats() == .5 && r.measureIndex() >= 0
                && r.measureIndex() < measures.size()).toList();
        if (candidates.isEmpty()) return java.util.Set.of();
        var bars = new java.util.HashSet<Integer>();
        for (var rest : candidates) bars.add(rest.measureIndex());
        var local = notes.stream().filter(note -> bars.contains(note.measureIndex())).toList();
        if (local.size() < 7) return java.util.Set.of();
        var owners = new ArrayList<SevenOwner>();
        beamedTuplets(local, onsets(local), measures, gray, width, height, 7, local.size(), false, owners);
        var aliases = new java.util.HashSet<ScoreRestEvent>();
        for (var rest : candidates) {
            var region = measures.get(rest.measureIndex());
            float x = (region.left() + rest.positionInMeasure() * (region.right() - region.left())) * width;
            float y = rest.pageY() * height;
            for (var owner : owners) {
                if (rest.measureIndex() != owner.measure() || rest.staffIndex() != owner.staff()
                        || rest.staffCount() != owner.count()
                        || rest.positionInMeasure() <= owner.first()
                        || rest.positionInMeasure() >= owner.last()) continue;
                var glyph = owner.glyph();
                if (x >= glyph.left() && x <= glyph.right() && y >= glyph.top() && y <= glyph.bottom())
                    aliases.add(rest);
            }
        }
        return aliases;
    }

    /** A chord contributes one attack column, regardless of how many heads it contains. */
    record Onset(List<Integer> indices, float position, float top, float bottom) {}

    record OwnedPrintedThree(
            int measure,
            int staff,
            int count,
            int direction,
            int beams,
            float firstX,
            float firstTop,
            float firstBottom,
            float lastX,
            float lastTop,
            float lastBottom,
            Glyph glyph,
            float distance) {}

    static List<Onset> onsets(List<ScoreNoteEvent> notes) {
        return onsets(notes, Integer.MAX_VALUE);
    }

    private static final Comparator<ScoreNoteEvent> ONSET_ORDER =
            Comparator.comparingInt(ScoreNoteEvent::measureIndex)
                    .thenComparingInt(ScoreNoteEvent::staffIndex)
                    .thenComparingInt(ScoreNoteEvent::staffCount)
                    .thenComparingDouble(ScoreNoteEvent::positionInMeasure);

    private static List<Integer> sortedOnsetIndices(List<ScoreNoteEvent> notes) {
        for (int i = 1; i < notes.size(); i++) {
            if (ONSET_ORDER.compare(notes.get(i - 1), notes.get(i)) <= 0) continue;
            List<Integer> order = new ArrayList<>(notes.size());
            for (int index = 0; index < notes.size(); index++) order.add(index);
            order.sort((a, b) -> ONSET_ORDER.compare(notes.get(a), notes.get(b)));
            return order;
        }
        return null;
    }

    private static List<Onset> onsets(List<ScoreNoteEvent> notes, int virtualStart) {
        return onsets(notes, virtualStart, sortedOnsetIndices(notes));
    }

    private static List<Onset> onsets(List<ScoreNoteEvent> notes, int virtualStart, List<Integer> order) {
        int count = order == null ? notes.size() : order.size();
        List<Onset> result = new ArrayList<>();
        for (int i = 0; i < count; ) {
            int firstIndex = order == null ? i : order.get(i);
            ScoreNoteEvent first = notes.get(firstIndex);
            List<Integer> chord = null;
            float top = first.pageY(), bottom = top;
            int j = i + 1;
            boolean includesRest = firstIndex >= virtualStart;
            while (j < count) {
                int index = order == null ? j : order.get(j);
                ScoreNoteEvent n = notes.get(index);
                boolean nextRest = index >= virtualStart;
                // A rest beside a displaced head shares its attack column. Sounding-only
                // groups retain their narrower tolerance and cannot skip a different attack.
                float tolerance = includesRest || nextRest ? .018f : .012f;
                if (!sameVoice(first, n)
                        || n.positionInMeasure() - first.positionInMeasure() > tolerance) break;
                includesRest |= nextRest;
                if (chord == null) {
                    chord = new ArrayList<>();
                    chord.add(firstIndex);
                }
                chord.add(index);
                top = Math.min(top, n.pageY());
                bottom = Math.max(bottom, n.pageY());
                j++;
            }
            List<Integer> members = chord == null ? List.of(firstIndex) : List.copyOf(chord);
            result.add(new Onset(members, first.positionInMeasure(), top, bottom));
            i = j;
        }
        return result;
    }

    /** A complete ordinary 4/4 bar can disambiguate a numeral over its final dyads. */
    static List<ScoreNoteEvent> ordinarySixteenthDyadBars(
            List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests, List<MeasureRegion> measures,
            List<ScoreMeterChange> meters, byte[] gray, int width, int height) {
        if (meters.isEmpty()) return notes;
        var groups = onsets(notes);
        ArrayList<ScoreNoteEvent> revised = null;
        for (int begin = 0; begin < groups.size();) {
            var first = notes.get(groups.get(begin).indices().get(0));
            int bar = first.measureIndex();
            int end = begin + 1;
            while (end < groups.size() && notes.get(groups.get(end).indices().get(0)).measureIndex() == bar)
                end++;
            if (end - begin == 16 && first.staffCount() == 1 && bar >= 0 && bar < measures.size()
                    && rests.stream().noneMatch(rest -> rest.measureIndex() == bar)
                    && meterAt(meters, bar).filter(m -> m.numerator() == 4 && m.denominator() == 4).isPresent()
                    && TripletOnsetOwnership.completeOrdinaryDyads(notes, groups.subList(begin, end), measures, measures.get(bar),
                            gray, width, height)) {
                if (revised == null) revised = new ArrayList<>(notes);
                for (int i = end - 3; i < end; i++)
                    for (int owner : groups.get(i).indices())
                        revised.set(owner, notes.get(owner).withTupletRatio(1, 1));
            }
            begin = end;
        }
        return revised == null ? notes : revised;
    }

    /** A missing endpoint rail and a borrowed tuplet must agree with the whole printed bar. */
    static List<ScoreNoteEvent> closeClippedDyadQuartets(
            List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests, List<MeasureRegion> measures,
            List<ScoreMeterChange> meters, ScoreMeterChange inherited,
            byte[] gray, byte[] raw, int width, int height) {
        return closeClippedDyadQuartets(notes, rests, measures, meters, inherited,
                gray, raw, width, height, null);
    }

    static List<ScoreNoteEvent> closeClippedDyadQuartets(
            List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests, List<MeasureRegion> measures,
            List<ScoreMeterChange> meters, ScoreMeterChange inherited,
            byte[] gray, byte[] raw, int width, int height, List<Integer> repairedBars) {
        if (gray == null || raw == null || gray.length != (long) width * height || raw.length != gray.length)
            return notes;
        var groups = onsets(notes);
        ArrayList<ScoreNoteEvent> revised = null;
        for (int begin = 0; begin < groups.size();) {
            int measure = notes.get(groups.get(begin).indices().get(0)).measureIndex();
            int end = begin + 1;
            while (end < groups.size() && notes.get(groups.get(end).indices().get(0)).measureIndex() == measure)
                end++;
            var meter = meterAt(meters, measure).orElse(inherited);
            if (end - begin == 16 && measure >= 0 && measure < measures.size() && meter != null
                    && meter.numerator() == 4 && meter.denominator() == 4
                    && rests.stream().noneMatch(rest -> rest.measureIndex() == measure)) {
                var row = groups.subList(begin, end);
                var bar = measures.get(measure);
                int[] repairs = clippedDyadSlots(notes, row, bar);
                if (repairs != null
                        && provesClippedDyads(notes, row, measures, bar, repairs, gray, width, height)
                        && provesClippedDyads(notes, row, measures, bar, repairs, raw, width, height)) {
                    if (revised == null) revised = new ArrayList<>(notes);
                    if (repairedBars != null) repairedBars.add(measure);
                    for (int slot = repairs[0]; slot < repairs[0] + 3; slot++)
                        for (int owner : row.get(slot).indices())
                            revised.set(owner, notes.get(owner).withTupletRatio(1, 1));
                    if (repairs[1] >= 0) for (int owner : row.get(repairs[1]).indices()) {
                        var n = revised.get(owner);
                        revised.set(owner, n.withBeamAndStem(2, n.stemDirection()));
                    }
                }
            }
            begin = end;
        }
        return revised == null ? notes : List.copyOf(revised);
    }

    static ScorePageInterpretation projectClippedDyadQuartets(
            ScorePageInterpretation score, List<ScoreNoteEvent> proof, List<Integer> repairedBars,
            int page, int width, int height) {
        if (page < 0 || repairedBars.isEmpty()) return score;
        var source = score.beamSource();
        var notes = score.notes();
        for (int measure : repairedBars) {
            var positions = proof.stream().filter(n -> n.measureIndex() == measure)
                    .map(n -> List.of(n.positionInMeasure(), n.pageY())).toList();
            var pitches = new ArrayList<ClosedSixteenthDyads.Head>(32);
            var bar = score.measures().get(measure);
            for (int i = 0; i < notes.size(); i++) {
                var note = notes.get(i);
                if (note.measureIndex() != measure) continue;
                float x = (bar.left() + (bar.right() - bar.left()) * note.positionInMeasure()) * width;
                pitches.add(new ClosedSixteenthDyads.Head(i, note, x, note.pageY() * height));
            }
            if (pitches.size() != 32 || !pitches.stream().map(ClosedSixteenthDyads.Head::note)
                    .map(n -> List.of(n.positionInMeasure(), n.pageY())).toList().equals(positions)
                    || pitches.stream().map(ClosedSixteenthDyads.Head::note)
                            .anyMatch(n -> n.beamCount() != 2 || n.tupletDivisor() != 1)) continue;
            var beams = ClosedSixteenthDyads.projectDoubleRails(source, page, pitches);
            if (beams == source)
                beams = ClosedSixteenthDyads.completeProvedDyadQuartets(source, page, pitches);
            source = beams;
        }
        return source == score.beamSource() ? score : score.withBeamSource(source);
    }

    private static int[] clippedDyadSlots(List<ScoreNoteEvent> notes, List<Onset> groups, MeasureRegion bar) {
        if (bar.cadenceQuarterBeats() != 0) return null;
        int triplet = -1, hits = 0, clipped = -1;
        for (int i = 0; i < groups.size(); i++) {
            var pair = groups.get(i).indices();
            if (pair.size() != 2) return null;
            var first = notes.get(pair.get(0));
            if (first.tupletDivisor() == 3) {
                if (triplet < 0) triplet = i;
                if (i != triplet + hits || ++hits > 3) return null;
            } else if (first.tupletDivisor() != 1) return null;
            if (first.beamCount() == 1) {
                if (clipped >= 0 || i % 4 != 3) return null;
                clipped = i;
            } else if (first.beamCount() != 2) return null;
            var stem = notes.get(groups.get(i / 4 * 4).indices().get(0)).stemDirection();
            for (int index : pair) {
                var n = notes.get(index);
                if (n.staffCount() != 1 || n.staffIndex() != 0 || n.tiedFromPrevious()
                        || n.boundaryTies() != 0 || n.kind() != ScoreNoteEvent.Kind.PITCHED
                        || n.visualSize() != ScoreNoteEvent.VisualSize.FULL || n.crossStaffBeam()
                        || n.harmonicSemitones() != 0 || n.openStringTouch() != null
                        || n.leadingRestBeats() != 0 || n.followingRestBeats() != 0
                        || n.augmentationDots() != 0 || n.unbeamedDurationBeats() != 0
                        || (n.articulations() & NoteOrnament.GRACE) != 0 || stem == 0
                        || n.stemDirection() != stem || n.beamCount() != first.beamCount()
                        || n.tupletDivisor() != first.tupletDivisor()
                        || n.tupletNormalNotes() != (first.tupletDivisor() == 3 ? 2 : 1)) return null;
            }
        }
        return triplet >= 0 && hits == 3 && triplet % 4 <= 1 && (clipped >= 0 || triplet == 13)
                ? new int[] {triplet, clipped} : null;
    }

    private static boolean provesClippedDyads(List<ScoreNoteEvent> notes, List<Onset> groups,
            List<MeasureRegion> measures, MeasureRegion bar, int[] repair, byte[] ink, int width, int height) {
        int start = repair[0];
        float gap = (bar.bottom() - bar.top()) * height / 8;
        float left = bar.left() * width, span = (bar.right() - bar.left()) * width;
        float floor = bar.bottom() * height - 2 * gap;
        var first = notes.get(groups.get(start).indices().get(0));
        float x1 = left + groups.get(start).position() * span;
        float x2 = left + groups.get(start + 1).position() * span;
        float x3 = left + groups.get(start + 2).position() * span;
        float top = (float) groups.subList(start, start + 3).stream().mapToDouble(Onset::top).min().orElseThrow() * height;
        float bottom = (float) groups.subList(start, start + 3).stream().mapToDouble(Onset::bottom).max().orElseThrow() * height;
        var digit = TupletNumeralOwnership.findOwnedNumeral(ink, width, height, x1, x3, top, bottom, gap, true,
                Float.NaN, Float.NaN, 3, true, false, first, notes, bar, measures);
        float digitOffset = digit == null ? Float.POSITIVE_INFINITY
                : Math.abs((digit.left() + digit.right()) * .5f - x2);
        boolean requireRightRule = repair[1] < 0;
        if (requireRightRule ? digitOffset > .30f * gap : digitOffset < .63f * gap) return false;
        if (digit != null && TupletBracketEvidence.bracketArm(ink, width, height, Math.round(x1 - .3f * gap), digit.left() - 2,
                        digit.top(), digit.bottom(), .25f * gap)
                   && TupletBracketEvidence.bracketArm(ink, width, height, digit.right() + 2, Math.round(x3 + .3f * gap),
                        digit.top(), digit.bottom(), .25f * gap)) return false;
        int rightRule = -1;
        if (requireRightRule) {
            int measure = first.measureIndex();
            if (measure + 1 >= measures.size()) return false;
            var next = measures.get(measure + 1);
            float edge = (bar.right() + next.left()) * width * .5f;
            if (Math.abs(next.top() - bar.top()) * height > .25f * gap
                    || next.left() <= bar.right() || (next.left() - bar.right()) * width > 1.6f * gap)
                return false;
            var rails = DottedDyadMeasureSeparator.localRails(ink, width, height, Math.round(edge), floor, gap);
            if (rails == null) return false;
            var staff = new PlayingTechniqueDetector.Staff(rails[0] - 4 * rails[1], rails[0], rails[1], 0, 1);
            rightRule = ClosedSixteenthPairBeforeHalf.ownedSeparatorCenter(ink, width, height, staff, edge);
            if (rightRule < 0) return false;
        }
        for (int q = 0; q < groups.size(); q += 4) {
            var heads = new ClosedFourDyadBeam.Head[4];
            for (int j = 0; j < 4; j++) {
                var onset = groups.get(q + j);
                heads[j] = new ClosedFourDyadBeam.Head(left + onset.position() * span,
                        onset.top() * height, onset.bottom() * height);
            }
            int stem = notes.get(groups.get(q).indices().get(0)).stemDirection();
            boolean proved = requireRightRule && q == 12
                    ? ClosedFourDyadBeam.provesBeforeStaffRule(ink, width, height, heads, gap, floor, -stem, rightRule)
                    : ClosedFourDyadBeam.provesAcrossDistinctStaffRules(ink, width, height, heads, gap, floor, -stem);
            if (!proved) return false;
        }
        return true;
    }

    static boolean sameVoice(ScoreNoteEvent a, ScoreNoteEvent b) {
        return a.measureIndex() == b.measureIndex()
                && a.staffIndex() == b.staffIndex()
                && a.staffCount() == b.staffCount();
    }

    static List<ScoreNoteEvent> apply(
            List<ScoreNoteEvent> notes,
            List<MeasureRegion> measures,
            byte[] gray,
            int width,
            int height) {
        var printedStaffs = new PrintedStaffs();
        return apply(
                isolatedPrintedLanes(notes, measures, gray, width, height, printedStaffs),
                measures,
                gray,
                width,
                height,
                Integer.MAX_VALUE,
                new PrintedTupletBeamOwner.LiteralWork(8_000_000),
                List.of(),
                printedStaffs);
    }

    private record MeasureStaff(int measure, int staff, int staffCount) {
        static MeasureStaff of(ScoreNoteEvent note) {
            return new MeasureStaff(note.measureIndex(), note.staffIndex(), note.staffCount());
        }
    }

    private record StemLane(int staff, int staffCount, int direction) {}

    private static int firstMeasureAfter(List<ScoreNoteEvent> lane, int measure) {
        int left = 0, right = lane.size();
        while (left < right) {
            int middle = (left + right) >>> 1;
            if (lane.get(middle).measureIndex() <= measure) left = middle + 1;
            else right = middle;
        }
        return left;
    }

    /** Resolve a connected printed voice before interleaved opposing attacks. */
    private static List<ScoreNoteEvent> isolatedPrintedLanes(
            List<ScoreNoteEvent> notes,
            List<MeasureRegion> measures,
            byte[] gray,
            int width,
            int height,
            PrintedStaffs printedStaffs) {
        if (notes == null || measures == null || gray == null || gray.length != width * height)
            return notes;
        var result = new ArrayList<>(notes);
        var bars = new LinkedHashMap<MeasureStaff, List<ScoreNoteEvent>>();
        for (var note : notes) {
            int measure = note.measureIndex();
            if (measure < 0 || measure >= measures.size()) continue;
            var key = MeasureStaff.of(note);
            bars.computeIfAbsent(key, ignored -> new ArrayList<>()).add(note);
        }
        var lanes = new HashMap<StemLane, List<ScoreNoteEvent>>();
        IdentityHashMap<ScoreNoteEvent, List<Integer>> noteIndices = null;
        for (var bar : bars.values()) {
            int up = 0, down = 0;
            boolean unknown = false;
            for (var note : bar) {
                switch (note.stemDirection()) {
                    case 1 -> up++;
                    case -1 -> down++;
                    case 0 -> unknown = true;
                }
                if (unknown) break;
            }
            if (unknown || up < 2 || down < 2) continue;

            var first = bar.get(0);
            var region = measures.get(first.measureIndex());
            float fallbackGap =
                    Math.max(
                            4,
                            (region.bottom() - region.top()) * height / (8 * first.staffCount()));
            float gap = TripletRestAliases.printedRestTupletGap(
                    printedStaffs.detect(gray, width, height), region, first, height, fallbackGap);
            int measure = first.measureIndex();
            for (int direction = -1; direction <= 1; direction += 2) {
                var key = new StemLane(first.staffIndex(), first.staffCount(), direction);
                var fullLane = lanes.computeIfAbsent(key, laneKey ->
                        notes.stream()
                                .filter(n -> n.staffIndex() == laneKey.staff()
                                        && n.staffCount() == laneKey.staffCount()
                                        && n.stemDirection() == laneKey.direction())
                                .sorted(Comparator.comparingInt(ScoreNoteEvent::measureIndex)
                                        .thenComparingDouble(ScoreNoteEvent::positionInMeasure))
                                .toList());
                int end = firstMeasureAfter(fullLane, measure);
                if (end < 3) continue;
                // Earlier measures provide context for the selected measure.
                var lane = fullLane.subList(0, end);
                var marked = apply(lane, measures, gray, width, height, Integer.MAX_VALUE, null, List.of());
                var owned = new ArrayList<Integer>();
                int start = firstMeasureAfter(lane, measure - 1);
                for (int i = start; i < lane.size(); i++)
                    if (lane.get(i).tupletDivisor() == 1
                            && marked.get(i).tupletDivisor() == 3) owned.add(i);
                var attackGroups = new ArrayList<List<Integer>>();
                for (int index : owned) {
                    if (attackGroups.isEmpty()
                            || lane.get(index).positionInMeasure()
                                            - lane.get(
                                                            attackGroups
                                                                    .get(attackGroups.size() - 1)
                                                                    .get(0))
                                                    .positionInMeasure()
                                    > .018f) attackGroups.add(new ArrayList<>());
                    attackGroups.get(attackGroups.size() - 1).add(index);
                }
                if (attackGroups.size() != 3) continue;
                boolean connected = true;
                for (int i = 1; i < attackGroups.size() && connected; i++) {
                    boolean pairConnected = false;
                    pairs:
                    for (int left : attackGroups.get(i - 1))
                        for (int right : attackGroups.get(i)) {
                            var a = lane.get(left);
                            var b = lane.get(right);
                            if (a.beamCount() > 0
                                    && a.beamCount() == b.beamCount()
                                    && PrintedTupletBeamOwner.connectedHeads(
                                            gray,
                                            width,
                                            height,
                                            (region.left()
                                                            + a.positionInMeasure()
                                                                    * (region.right()
                                                                            - region.left()))
                                                    * width,
                                            a.pageY() * height,
                                            (region.left()
                                                            + b.positionInMeasure()
                                                                    * (region.right()
                                                                            - region.left()))
                                                    * width,
                                            b.pageY() * height,
                                            gap,
                                            direction)) {
                                pairConnected = true;
                                break pairs;
                            }
                        }
                    connected = pairConnected;
                }
                if (!connected) continue;
                if (noteIndices == null) {
                    noteIndices = new IdentityHashMap<>();
                    for (int i = 0; i < notes.size(); i++)
                        noteIndices.computeIfAbsent(notes.get(i), ignored -> new ArrayList<>()).add(i);
                }
                for (int index : owned)
                    for (int originalIndex : noteIndices.get(lane.get(index)))
                        result.set(originalIndex, marked.get(index));
            }
        }
        return result;
    }

    private static List<ScoreNoteEvent> apply(
            List<ScoreNoteEvent> notes,
            List<MeasureRegion> measures,
            byte[] gray,
            int width,
            int height,
            int virtualStart,
            PrintedTupletBeamOwner.LiteralWork literalWork,
            List<ScoreRestEvent> literalRests) {
        return apply(notes, measures, gray, width, height, virtualStart, literalWork, literalRests,
                new PrintedStaffs());
    }

    private static List<ScoreNoteEvent> apply(
            List<ScoreNoteEvent> notes,
            List<MeasureRegion> measures,
            byte[] gray,
            int width,
            int height,
            int virtualStart,
            PrintedTupletBeamOwner.LiteralWork literalWork,
            List<ScoreRestEvent> literalRests,
            PrintedStaffs printedStaffs) {
        if (notes == null
                || notes.size() < 2
                || measures == null
                || gray == null
                || width < 1
                || height < 1
                || gray.length != width * height) return notes;
        // Ratio updates preserve the indices and geometry used by the attack groups.
        var onsetOrder = sortedOnsetIndices(notes);
        List<Onset> soundingGroups = onsets(notes, Integer.MAX_VALUE, onsetOrder);
        // A complete printed seven-note group owns its attacks before a smaller candidate.
        List<ScoreNoteEvent> result =
                new ArrayList<>(beamedTuplets(
                        notes, soundingGroups, measures, gray, width, height, 7, virtualStart, false));
        recoverRepeatedSeptuplets(result, virtualStart, measures, gray, width, height);
        List<Glyph> clearThrees = new ArrayList<>();
        List<OwnedPrintedThree> ownedPrintedThrees = new ArrayList<>();
        List<Onset> groups = virtualStart >= notes.size()
                ? soundingGroups : onsets(notes, virtualStart, onsetOrder);
        for (int i = 0; i + 2 < groups.size(); i++) {
            boolean marked = false;
            for (List<Onset> group :
                    TripletOnsetOwnership.triples(groups.get(i), groups.get(i + 1), groups.get(i + 2), result, false)) {
                Onset a = group.get(0), b = group.get(1), c = group.get(2);
                ScoreNoteEvent first = result.get(a.indices().get(0));
                if (first.measureIndex() < 0 || first.measureIndex() >= measures.size()) continue;
                MeasureRegion region = measures.get(first.measureIndex());
                float gap =
                        Math.max(
                                4,
                                (region.bottom() - region.top())
                                        * height
                                        / (8 * first.staffCount()));
                float x1 =
                        (region.left() + a.position() * (region.right() - region.left())) * width;
                float x3 =
                        (region.left() + c.position() * (region.right() - region.left())) * width;
                if (x3 - x1 < gap * 2 || x3 - x1 > gap * 18) continue;
                float y1 = Math.min(a.top(), Math.min(b.top(), c.top())) * height;
                float y2 = Math.max(a.bottom(), Math.max(b.bottom(), c.bottom())) * height;
                final List<ScoreNoteEvent> numeralGroupNotes = result;
                var literal =
                        a.indices().size() == 1
                                        && b.indices().size() == 1
                                        && c.indices().size() == 1
                                ? PrintedTupletBeamOwner.LiteralProof.create(
                                        gray,
                                        width,
                                        height,
                                        result,
                                        Math.min(virtualStart, result.size()),
                                        measures,
                                        a.indices().get(0),
                                        b.indices().get(0),
                                        c.indices().get(0),
                                        gap,
                                        literalWork,
                                        literalRests)
                                : null;
                Glyph numeral =
                        TupletNumeralOwnership.findOwnedNumeral(
                                gray,
                                width,
                                height,
                                x1,
                                x3,
                                y1,
                                y2,
                                gap,
                                first.beamCount() > 0,
                                Float.NaN,
                                Float.NaN,
                                3,
                                true,
                                false,
                                first,
                                result.subList(0, Math.min(virtualStart, result.size())),
                                region,
                                measures,
                                glyph ->
                                        TupletNumeralOwnership.completePrintedThree(
                                                group,
                                                numeralGroupNotes,
                                                virtualStart,
                                                region,
                                                gray,
                                                width,
                                                height,
                                                gap),
                                literal);
                if (numeral == null && virtualStart < result.size()) {
                    final List<ScoreNoteEvent> restGroupNotes = result;
                    final float restGap = TripletRestAliases.printedRestTupletGap(
                            printedStaffs.detect(gray, width, height), region, first, height, gap);
                    numeral =
                            TupletNumeralSearch.findContrastedNumeral(
                                    gray,
                                    width,
                                    height,
                                    x1,
                                    x3,
                                    y1,
                                    y2,
                                    restGap,
                                    first.beamCount() > 0,
                                    Float.NaN,
                                    Float.NaN,
                                    3,
                                    false,
                                    glyph ->
                                            TupletBracketEvidence.bracketedRestBeamOwns(
                                                    glyph,
                                                    List.of(a, b, c),
                                                    restGroupNotes,
                                                    virtualStart,
                                                    region,
                                                    measures,
                                                    gray,
                                                    width,
                                                    height,
                                                    x1,
                                                    x3,
                                                    restGap));
                }
                if (numeral == null
                        && a.indices().size() == 1
                        && b.indices().size() == 1
                        && c.indices().size() == 1
                        && (first.beamCount() == 2 || first.beamCount() == 3)
                        && result.get(b.indices().get(0)).beamCount() == first.beamCount()
                        && result.get(c.indices().get(0)).beamCount() == first.beamCount()) {
                    float x2 =
                            (region.left() + b.position() * (region.right() - region.left()))
                                    * width;
                    if (BoundedSecondaryBeam.proves(
                            gray,
                            width,
                            height,
                            new float[] {x1, x2, x3},
                            new float[] {a.top() * height, b.top() * height, c.top() * height},
                            gap))
                        numeral =
                                TupletNumeralOwnership.findOwnedNumeral(
                                        gray,
                                        width,
                                        height,
                                        x1,
                                        x3,
                                        y1,
                                        y2,
                                        gap,
                                        true,
                                        Float.NaN,
                                        Float.NaN,
                                        3,
                                        true,
                                        true,
                                        first,
                                        result.subList(0, Math.min(virtualStart, result.size())),
                                        region,
                                        measures);
                }
                final List<ScoreNoteEvent> ownershipNotes =
                        result.subList(0, Math.min(virtualStart, result.size()));
                boolean recoveredJoined = false;
                boolean recoveredCurveJoined = false;
                boolean sharedJoinedDirection = true;
                for (Onset onset : group)
                    for (int index : onset.indices())
                        if (index >= virtualStart
                                || result.get(index).stemDirection() != first.stemDirection())
                            sharedJoinedDirection = false;
                if (numeral == null
                        && first.beamCount() > 0
                        && first.stemDirection() != 0
                        && sharedJoinedDirection) {
                    for (Glyph reference : clearThrees) {
                        int[] found =
                                RepeatedTupletNumeral.findJoined(
                                        gray,
                                        width,
                                        height,
                                        new int[] {
                                            reference.left(),
                                            reference.top(),
                                            reference.right(),
                                            reference.bottom()
                                        },
                                        x1,
                                        x3,
                                        y1,
                                        y2,
                                        gap,
                                        box -> {
                                            Glyph glyph = new Glyph(box[0], box[1], box[2], box[3]);
                                            return !TupletNumeralOwnership.insideOtherSystem(
                                                            glyph, region, measures, width, height)
                                                    && joinedBeamOwnsNumeral(
                                                            glyph,
                                                            group,
                                                            ownershipNotes,
                                                            first,
                                                            ownershipNotes,
                                                            region,
                                                            gray,
                                                            width,
                                                            height,
                                                            x1,
                                                            x3,
                                                            gap,
                                                            ownedPrintedThrees);
                                        });
                        if (found != null) {
                            numeral = new Glyph(found[0], found[1], found[2], found[3]);
                            recoveredJoined = true;
                            break;
                        }
                    }
                }
                if (numeral == null
                        && first.beamCount() > 0
                        && first.stemDirection() != 0
                        && sharedJoinedDirection
                        && a.indices().size() == 1
                        && b.indices().size() == 1
                        && c.indices().size() == 1
                        && JoinedTupletEvidence.hasJoinedBracketCandidate(gray, width, height, x1, x3, y1, gap)) {
                    int ia = a.indices().get(0), ib = b.indices().get(0), ic = c.indices().get(0);
                    var joined =
                            JoinedTupletNumeral.inspect(
                                    gray,
                                    width,
                                    height,
                                    ownershipNotes,
                                    measures,
                                    ia,
                                    ib,
                                    ic,
                                    8_000_000L);
                    if (joined.status() == JoinedTupletNumeral.Status.SUPPORTED) {
                        var printed = joined.glyph();
                        numeral =
                                new Glyph(
                                        printed.left(),
                                        printed.top(),
                                        printed.right(),
                                        printed.bottom());
                        // This is a joined glyph, not a detached template for unrelated groups.
                        // Existing system/fingering/beam-break and rhythmic-group guards below
                        // remain authoritative; the helper changes no note or raw pixel.
                        recoveredJoined = true;
                        recoveredCurveJoined = true;
                    }
                }
                if (numeral == null || TupletNumeralOwnership.insideOtherSystem(numeral, region, measures, width, height))
                    continue;
                if (!recoveredJoined) {
                    boolean represented = false;
                    for (Glyph known : clearThrees)
                        if (Math.abs(
                                                known.right()
                                                        - known.left()
                                                        - numeral.right()
                                                        + numeral.left())
                                        <= gap * .1f
                                && Math.abs(
                                                known.bottom()
                                                        - known.top()
                                                        - numeral.bottom()
                                                        + numeral.top())
                                        <= gap * .1f) represented = true;
                    if (!represented && clearThrees.size() < 4) clearThrees.add(numeral);
                }
                // A finger number must not regroup attacks across two separate beams.
                // A real tuplet bracket remains authoritative across beam breaks.
                float x2 =
                        (region.left() + b.position() * (region.right() - region.left())) * width;
                float ab = b.position() - a.position(), bc = c.position() - b.position();
                if (Math.max(ab, bc) > Math.min(ab, bc) * 1.5f) {
                    var middle = result.get(b.indices().get(0));
                    var last = result.get(c.indices().get(0));
                    boolean sharedDirection = true;
                    for (var onset : List.of(a, b, c))
                        for (int index : onset.indices())
                            if (result.get(index).stemDirection() != first.stemDirection())
                                sharedDirection = false;
                    if (!sharedDirection
                            || first.stemDirection() == 0
                            || middle.stemDirection() != first.stemDirection()
                            || last.stemDirection() != first.stemDirection()
                            || !TupletNumeralOwnership.beamOwnsNumeral(
                                    numeral,
                                    first,
                                    result.subList(0, Math.min(virtualStart, result.size())),
                                    region,
                                    gray,
                                    width,
                                    height,
                                    x1,
                                    x3,
                                    gap)
                            || !PrintedTupletBeamOwner.connectedHeads(
                                    gray,
                                    width,
                                    height,
                                    x1,
                                    first.pageY() * height,
                                    x2,
                                    middle.pageY() * height,
                                    gap,
                                    first.stemDirection())
                            || !PrintedTupletBeamOwner.connectedHeads(
                                    gray,
                                    width,
                                    height,
                                    x2,
                                    middle.pageY() * height,
                                    x3,
                                    last.pageY() * height,
                                    gap,
                                    first.stemDirection())) continue;
                }
                boolean bracket =
                        TupletBracketEvidence.bracketArm(
                                        gray,
                                        width,
                                        height,
                                        Math.round(x1 - gap * .3f),
                                        numeral.left() - 2,
                                        numeral.top(),
                                        numeral.bottom(),
                                        gap * .25f)
                                && TupletBracketEvidence.bracketArm(
                                        gray,
                                        width,
                                        height,
                                        numeral.right() + 2,
                                        Math.round(x3 + gap * .3f),
                                        numeral.top(),
                                        numeral.bottom(),
                                        gap * .25f);
                if (bracket && recoveredJoined && b.indices().size() == 1
                        && staffAndShaftAlias(numeral, result.get(b.indices().get(0)),
                                gray, width, height, x2, gap)) continue;
                if (bracket
                        && first.staffCount() == 1 && first.beamCount() == 2 && first.stemDirection() == -1
                        && a.indices().size() == 1 && b.indices().size() == 1 && c.indices().size() == 1
                        && i + 3 < groups.size()
                        && ruledFingeringBracket(gray, width, height, gap, region, numeral,
                                x1, x2, x3, a, b, c, groups.get(i + 3), result, virtualStart, printedStaffs))
                    continue;
                if (!bracket && first.staffCount() == 1 && first.beamCount() == 2
                        && first.stemDirection() == 1
                        && Math.abs((numeral.left() + numeral.right()) * .5f - x2) <= gap * .23f
                        && (numeral.top() + numeral.bottom()) * .5f - b.top() * height >= gap * 2.25f
                        && (numeral.top() + numeral.bottom()) * .5f - b.top() * height <= gap * 3f
                        && fingeringAtOpposedBeamBoundary(gray, width, height, gap, region,
                                numeral, result, groups, i, virtualStart, first)) continue;
                // A shared numeral can fit two consecutive windows under one primary beam.
                // Prefer the window independently bounded by the secondary beam, while
                // preserving explicit brackets and groups without a proved alternative.
                if (!bracket
                        && first.beamCount() == 2
                        && a.indices().size() == 1
                        && b.indices().size() == 1
                        && c.indices().size() == 1
                        && a.indices().get(0) < virtualStart
                        && b.indices().get(0) < virtualStart
                        && c.indices().get(0) < virtualStart
                        && i + 3 < groups.size()
                        && result.get(b.indices().get(0)).beamCount() == 2
                        && result.get(c.indices().get(0)).beamCount() == 2) {
                    Onset fourth = TripletOnsetOwnership.matching(groups.get(i + 3), result, first);
                    if (fourth != null
                            && fourth.indices().size() == 1
                            && fourth.indices().get(0) < virtualStart) {
                        ScoreNoteEvent extra = result.get(fourth.indices().get(0));
                        if (extra.measureIndex() == first.measureIndex()
                                && extra.beamCount() == 2
                                && extra.tupletDivisor() == 1
                                && extra.augmentationDots() == 0
                                && (extra.articulations() & NoteOrnament.GRACE) == 0
                                && extra.stemDirection() == first.stemDirection()) {
                            float x4 =
                                    (region.left()
                                                    + fourth.position()
                                                            * (region.right() - region.left()))
                                            * width;
                            if (!BoundedSecondaryBeam.proves(
                                            gray,
                                            width,
                                            height,
                                            new float[] {x1, x2, x3},
                                            new float[] {
                                                a.top() * height, b.top() * height, c.top() * height
                                            },
                                            gap)
                                    && BoundedSecondaryBeam.proves(
                                            gray,
                                            width,
                                            height,
                                            new float[] {x2, x3, x4},
                                            new float[] {
                                                b.top() * height,
                                                c.top() * height,
                                                fourth.top() * height
                                            },
                                            gap)) {
                                Glyph alternative =
                                        TupletNumeralOwnership.findOwnedNumeral(
                                                gray,
                                                width,
                                                height,
                                                x2,
                                                x4,
                                                Math.min(b.top(), Math.min(c.top(), fourth.top()))
                                                        * height,
                                                Math.max(
                                                                b.bottom(),
                                                                Math.max(
                                                                        c.bottom(),
                                                                        fourth.bottom()))
                                                        * height,
                                                gap,
                                                true,
                                                Float.NaN,
                                                Float.NaN,
                                                3,
                                                true,
                                                false,
                                                result.get(b.indices().get(0)),
                                                ownershipNotes,
                                                region,
                                                measures);
                                if (numeral.equals(alternative)) continue;
                            }
                        }
                    }
                }
                if (first.beamCount() > 0
                        && (!bracket
                                || first.staffCount() == 1
                                        && first.beamCount() == 2
                                        && first.stemDirection() == -1
                                        && a.indices().size() == 1
                                        && b.indices().size() == 1
                                        && c.indices().size() == 1
                                        && staffRuleBracket(
                                                gray,
                                                width,
                                                height,
                                                region,
                                                numeral,
                                                x1,
                                                x2,
                                                x3,
                                                gap,
                                                printedStaffs))
                        && (SeparateBeamGroups.between(
                                        gray,
                                        width,
                                        height,
                                        x1,
                                        a.top() * height,
                                        x2,
                                        b.top() * height,
                                        gap)
                                || SeparateBeamGroups.between(
                                        gray,
                                        width,
                                        height,
                                        x2,
                                        b.top() * height,
                                        x3,
                                        c.top() * height,
                                        gap))) continue;
                // Finger numbers can sit under a four-note beam, centered on its last
                // three notes. Require another finger numeral and the larger beam before
                // rejecting the apparent triplet; an explicit bracket always wins.
                if (!bracket
                        && first.beamCount() > 0
                        && a.indices().size() == 1
                        && b.indices().size() == 1
                        && c.indices().size() == 1) {
                    var middleHead = result.get(b.indices().get(0));
                    var lastHead = result.get(c.indices().get(0));
                    float numeralX = (numeral.left() + numeral.right()) * .5f;
                    float numeralY = (numeral.top() + numeral.bottom()) * .5f;
                    int stem = first.stemDirection();
                    boolean centeredOnHead = first.beamCount() == 2 && stem != 0
                            && middleHead.stemDirection() == stem && lastHead.stemDirection() == stem
                            && Math.abs(numeralX - x2) <= gap * .22f
                            && stem * (middleHead.pageY() * height - numeralY) < -gap;
                    boolean alignedOnBeamSide =
                            first.beamCount() == 2
                                    && middleHead.beamCount() == 2
                                    && lastHead.beamCount() == 2
                                    && stem != 0
                                    && middleHead.stemDirection() == stem
                                    && lastHead.stemDirection() == stem
                                    && Math.abs(numeralX - x2) <= gap * .46f
                                    && stem * (middleHead.pageY() * height - numeralY) > gap * 2.4f;
                    boolean pairedClosingFinger = first.beamCount() == 2 && stem == -1
                            && middleHead.stemDirection() == stem && middleHead.beamCount() == 2
                            && lastHead.stemDirection() == stem && lastHead.beamCount() == 2
                            && Math.abs(numeralX - x2) <= gap * .80f && numeralY > y2 + gap * 2.4f
                            && x1 - region.left() * width < gap * 1.60f
                            && pairedStaffJoinedFingering(gray, width, height, gap,
                                    numeral, measures, first.measureIndex());
                    boolean fingering = false;
                    for (int adjacent : new int[] {i - 1, i + 3}) {
                        if (adjacent < 0 || adjacent >= groups.size()) continue;
                        Onset fourth = TripletOnsetOwnership.matching(groups.get(adjacent), result, first);
                        if (fourth == null || fourth.indices().size() != 1) continue;
                        var extra = result.get(fourth.indices().get(0));
                        if (extra.measureIndex() != first.measureIndex()) continue;
                        float xx =
                                (region.left()
                                                + fourth.position()
                                                        * (region.right() - region.left()))
                                        * width;
                        float spacing = adjacent < i ? x1 - xx : xx - x3;
                        if (spacing < (x3 - x1) * .30f || spacing > (x3 - x1) * .75f) continue;
                        float leftX = adjacent < i ? xx : x1,
                                leftY = (adjacent < i ? fourth.top() : a.top()) * height;
                        float rightX = adjacent < i ? x3 : xx,
                                rightY = (adjacent < i ? c.top() : fourth.top()) * height;
                        int side = numeral.top() > y2 ? -1 : 1;
                        if (SeparateBeamGroups.connected(
                                                gray, width, height, leftX, leftY, rightX, rightY,
                                                gap, side)
                                        && TupletNumeralSearch.hasNearbyFour(gray, width, height, numeral, gap)
                                || centeredOnHead
                                        && extra.beamCount() == 2
                                        && extra.stemDirection() == stem
                                        && extra.tupletDivisor() == 1
                                        && (extra.articulations() & NoteOrnament.GRACE) == 0
                                        && (SeparateBeamGroups.connected(
                                                        gray, width, height, leftX, leftY, rightX,
                                                        rightY, gap, -stem)
                                                || fingerSequence(
                                                        gray,
                                                        width,
                                                        height,
                                                        numeral,
                                                        gap,
                                                        stem,
                                                        stem,
                                                        x1,
                                                        a.top() * height,
                                                        x2,
                                                        b.top() * height,
                                                        x3,
                                                        c.top() * height,
                                                        xx,
                                                        fourth.top() * height))
                                || pairedClosingFinger && adjacent == i + 3
                                        && extra.beamCount() == 2 && extra.stemDirection() == stem
                                        && extra.tupletDivisor() == 1 && extra.augmentationDots() == 0
                                        && pairedFingeringRails(gray, width, height, gap,
                                                new float[] {x1, x2, x3, xx},
                                                new float[] {a.top() * height, b.top() * height,
                                                        c.top() * height, fourth.top() * height})
                                || alignedOnBeamSide && stem == 1 && adjacent == i + 3
                                        && extra.beamCount() == 2 && extra.stemDirection() == 1
                                        && extra.tupletDivisor() == 1 && extra.augmentationDots() == 0
                                        && (extra.articulations() & NoteOrnament.GRACE) == 0
                                        && pairedFingersAroundOpeningBeam(gray, width, height, numeral, gap,
                                                new float[] {x1, x2, x3, xx},
                                                new float[] {a.top() * height, b.top() * height,
                                                        c.top() * height, fourth.top() * height})
                                || alignedOnBeamSide && stem == -1
                                        && extra.beamCount() == 2 && extra.stemDirection() == -1
                                        && extra.tupletDivisor() == 1 && extra.augmentationDots() == 0
                                        && (extra.articulations() & NoteOrnament.GRACE) == 0
                                        && lowerFingerRowOnFourBeams(gray, width, height, numeral, gap,
                                                x1, a.top() * height, x2, b.top() * height,
                                                x3, c.top() * height, xx, fourth.top() * height)
                                || alignedOnBeamSide
                                        && extra.beamCount() == 2
                                        && extra.augmentationDots() == 0
                                        && extra.stemDirection() == stem
                                        && extra.tupletDivisor() == 1
                                        && (extra.articulations() & NoteOrnament.GRACE) == 0
                                        && (fingerSequence(
                                                        gray, width, height, numeral, gap, stem, -stem,
                                                        x1, a.top() * height, x2, b.top() * height,
                                                        x3, c.top() * height, xx, fourth.top() * height)
                                                || openingFingerParenthesis(gray, width, height,
                                                        numeral.left(), numeral.top(), numeral.bottom(), gap)
                                                        && SeparateBeamGroups.connected(gray, width, height,
                                                                leftX, leftY, rightX, rightY, gap, -stem))) {
                            fingering = true;
                            break;
                        }
                    }
                    if (fingering) continue;
                }
                if (!bracket && !recoveredJoined && first.staffCount() == 1
                        && first.beamCount() == 2 && first.stemDirection() == -1
                        && Math.abs((numeral.left() + numeral.right()) * .5f - x2) < .34f * gap
                        && fingersBesideClosedDoubleBeam(gray, width, height, region, gap,
                                numeral, groups, result, i, virtualStart)) continue;
                // Vertically stacked small numbers assign fingers to chord tones.
                // They do not turn the surrounding three chord attacks into a tuplet.
                if (a.indices().size() > 1
                        && b.indices().size() > 1
                        && c.indices().size() > 1
                        && TupletNumeralSearch.hasStackedFingering(gray, width, height, numeral, gap)) continue;
                for (Onset onset : List.of(a, b, c))
                    for (int index : onset.indices()) {
                        ScoreNoteEvent n = result.get(index);
                        result.set(index, n.withTupletRatio(3, 2));
                    }
                if (recoveredJoined && !recoveredCurveJoined) {
                    var last = result.get(c.indices().get(0));
                    float ownedDistance =
                            PrintedTupletBeamOwner.joinedDistance(
                                    gray,
                                    width,
                                    height,
                                    x1,
                                    first.pageY() * height,
                                    x3,
                                    last.pageY() * height,
                                    gap,
                                    first.stemDirection(),
                                    numeral.left(),
                                    numeral.top(),
                                    numeral.right(),
                                    numeral.bottom());
                    if (Float.isFinite(ownedDistance))
                        ownedPrintedThrees.add(
                                new OwnedPrintedThree(
                                        first.measureIndex(),
                                        first.staffIndex(),
                                        first.staffCount(),
                                        first.stemDirection(),
                                        first.beamCount(),
                                        x1,
                                        a.top() * height,
                                        a.bottom() * height,
                                        x3,
                                        c.top() * height,
                                        c.bottom() * height,
                                        numeral,
                                        ownedDistance));
                }
                marked = true;
            }
            if (marked) i += 2;
        }
        result = mixedPrintedThrees(result, measures, gray, width, height, virtualStart);
        result = mixedBracketPairs(result, soundingGroups, measures, gray, width, height);
        result = mixedBeamedTuplets(result, soundingGroups, measures, gray, width, height, 5, virtualStart);
        result = mixedBeamedTuplets(result, soundingGroups, measures, gray, width, height, 7, virtualStart);
        result = boundedQuintuplets(result, soundingGroups, measures, gray, width, height, virtualStart);
        for (int divisor : new int[] {7, 5, 6})
            result = beamedTuplets(
                    result, soundingGroups, measures, gray, width, height, divisor, virtualStart, false);
        return beamedTuplets(result, soundingGroups, measures, gray, width, height, 4, virtualStart, true);
    }

    /** A short secondary beamlet changes the member value, not the primary beam's ownership. */
    private static List<ScoreNoteEvent> mixedPrintedThrees(
            List<ScoreNoteEvent> notes, List<MeasureRegion> measures, byte[] gray,
            int width, int height, int virtualStart) {
        var result = new ArrayList<>(notes);
        var groups = onsets(notes, virtualStart);
        var physical = result.subList(0, Math.min(virtualStart, result.size()));
        for (int i = 0; i + 2 < groups.size(); i++) {
            var a = groups.get(i);
            var b = groups.get(i + 1);
            var c = groups.get(i + 2);
            if (a.indices().size() != 1 || b.indices().size() != 1 || c.indices().size() != 1)
                continue;
            int ai = a.indices().get(0), bi = b.indices().get(0), ci = c.indices().get(0);
            if (ai >= virtualStart || bi >= virtualStart || ci >= virtualStart) continue;
            var first = result.get(ai);
            var middle = result.get(bi);
            var last = result.get(ci);
            if (!sameVoice(first, middle) || !sameVoice(first, last)
                    || first.measureIndex() < 0 || first.measureIndex() >= measures.size()
                    || first.beamCount() != 1 || middle.beamCount() != 2 || last.beamCount() != 1
                    || first.stemDirection() == 0 || middle.stemDirection() != first.stemDirection()
                    || last.stemDirection() != first.stemDirection()) continue;
            if (List.of(first, middle, last).stream().anyMatch(note ->
                    note.kind() != ScoreNoteEvent.Kind.PITCHED || note.tupletDivisor() != 1
                            || note.augmentationDots() != 0
                            || note.crossStaffBeam() || (note.articulations() & NoteOrnament.GRACE) != 0))
                continue;
            var bar = measures.get(first.measureIndex());
            float gap = Math.max(4, (bar.bottom() - bar.top()) * height / (8 * first.staffCount()));
            float x1 = (bar.left() + a.position() * (bar.right() - bar.left())) * width;
            float x2 = (bar.left() + b.position() * (bar.right() - bar.left())) * width;
            float x3 = (bar.left() + c.position() * (bar.right() - bar.left())) * width;
            if (x3 - x1 < 2 * gap || x3 - x1 > 18 * gap || x2 - x1 < gap || x3 - x2 < gap)
                continue;
            if (!PrintedTupletBeamOwner.connectedHeads(gray, width, height, x1, a.top() * height,
                            x2, b.top() * height, gap, first.stemDirection())
                    || !PrintedTupletBeamOwner.connectedHeads(gray, width, height, x2, b.top() * height,
                            x3, c.top() * height, gap, first.stemDirection())) continue;
            float y1 = Math.min(a.top(), Math.min(b.top(), c.top())) * height;
            float y2 = Math.max(a.bottom(), Math.max(b.bottom(), c.bottom())) * height;
            var numeral = TupletNumeralOwnership.findOwnedNumeral(gray, width, height, x1, x3, y1, y2, gap,
                    true, Float.NaN, Float.NaN, 3, true, false, first, physical, bar,
                    measures, glyph -> true);
            if (numeral == null || !TupletNumeralOwnership.beamOwnsNumeral(
                    numeral, first, physical, bar, gray, width, height, x1, x3, gap)) continue;
            result.set(ai, first.withTupletRatio(3, 2));
            result.set(bi, middle.withTupletRatio(3, 2));
            result.set(ci, last.withTupletRatio(3, 2));
        }
        return result;
    }

    /** Recheck printed ratios after faint-page OCR and final note ownership have settled. */
    static ScorePageInterpretation recoverSourceTriplets(
            ScorePageInterpretation score, byte[] gray, int width, int height) {
        return recoverSourceTriplets(score, gray, gray, width, height);
    }

    static ScorePageInterpretation recoverSourceTriplets(
            ScorePageInterpretation score, byte[] decoderGray, byte[] gray, int width, int height) {
        var notes = score.notes();
        var measures = score.measures();
        var result = new ArrayList<>(notes);
        // The engraved beam can pass under a grace pair without taking its rhythm.
        var order = sortedOnsetIndices(notes);
        if (notes.stream().anyMatch(note -> (note.articulations() & NoteOrnament.GRACE) != 0)) {
            var metricalOrder = new ArrayList<Integer>();
            for (int i = 0; i < notes.size(); i++) {
                int index = order == null ? i : order.get(i);
                if ((notes.get(index).articulations() & NoteOrnament.GRACE) == 0)
                    metricalOrder.add(index);
            }
            order = metricalOrder;
        }
        var groups = onsets(notes, Integer.MAX_VALUE, order);
        boolean completedPartialBeams = recoverPartialSourceBeams(
                score, result, groups, decoderGray, gray, width, height);
        var withRest = new java.util.BitSet();
        for (var rest : score.rests()) withRest.set(rest.measureIndex());
        var withPrintedThree = new java.util.BitSet();
        for (var note : notes)
            if (note.tupletDivisor() == 3 && note.tupletNormalNotes() == 2)
                withPrintedThree.set(note.measureIndex());
        boolean changed = completedPartialBeams;
        for (int i = 0; i + 1 < groups.size(); i++) {
            var a = groups.get(i);
            var b = groups.get(i + 1);
            if (a.indices().size() != 1 || b.indices().size() != 1) continue;
            int ia = a.indices().get(0), ib = b.indices().get(0);
            var first = result.get(ia);
            var second = result.get(ib);
            if (!eligibleSourceTriplet(first) || !eligibleSourceTriplet(second)
                    || first.staffCount() != 1 || !sameVoice(first, second)
                    || first.stemDirection() == 0 || first.stemDirection() != second.stemDirection()) continue;
            int m = first.measureIndex();
            var bar = measures.get(m);
            float gap = Math.max(4, (bar.bottom() - bar.top()) * height / 8);
            float x1 = sourceX(bar, width, a);
            float x2 = sourceX(bar, width, b);
            double d1 = ScoreNoteTiming.writtenDurationBeats(first);
            double d2 = ScoreNoteTiming.writtenDurationBeats(second);
            if (!withRest.get(m) && (d1 == 1 && d2 == .5 || d1 == .5 && d2 == 1)
                    && x2 - x1 >= gap * 2 && x2 - x1 <= gap * 7) {
                var glyph = hookedMixedPair(gray, width, height, x1, x2,
                        Math.min(a.top(), b.top()) * height, Math.max(a.bottom(), b.bottom()) * height, gap);
                if (glyph != null && !TupletNumeralOwnership.insideOtherSystem(glyph, bar, measures, width, height)) {
                    result.set(ia, first.withTupletRatio(3, 2));
                    result.set(ib, second.withTupletRatio(3, 2));
                    changed = true;
                    continue;
                }
            }
            if (i + 2 >= groups.size()) continue;
            var c = groups.get(i + 2);
            if (c.indices().size() != 1) continue;
            int ic = c.indices().get(0);
            var third = result.get(ic);
            if (!eligibleSourceTriplet(third) || !sameVoice(first, third)
                    || first.stemDirection() != third.stemDirection()) continue;
            float x3 = sourceX(bar, width, c);
            if (x3 - x1 < gap * 2 || x3 - x1 > gap * 10) continue;
            float y1 = Math.min(a.top(), Math.min(b.top(), c.top())) * height;
            float y3 = Math.max(a.bottom(), Math.max(b.bottom(), c.bottom())) * height;
            Glyph numeral = null;
            double d3 = ScoreNoteTiming.writtenDurationBeats(third);
            boolean eighths = d1 == .5 && d2 == .5 && d3 == .5;
            boolean separatedOnsets = (i == 0 || outsideSingleRail(first, groups.get(i - 1), result))
                    && (i + 3 == groups.size() || outsideSingleRail(third, groups.get(i + 3), result));
            if (eighths && separatedOnsets && decoderGray != gray
                    && score.rests().stream().noneMatch(r -> r.measureIndex() == m
                            && r.staffIndex() == first.staffIndex()
                            && r.positionInMeasure() > a.position() && r.positionInMeasure() < c.position())
                    && numberedRail(groups.subList(i, i + 3), result, bar, decoderGray, gray, width, height, gap)
                            != null) {
                result.set(ia, first.withTupletRatio(3, 2));
                result.set(ib, second.withTupletRatio(3, 2));
                result.set(ic, third.withTupletRatio(3, 2));
                changed = true;
                continue;
            }
            if (!withRest.get(m) && d1 == 1 && d2 == 1 && d3 == 1) {
                numeral = findPrintedThree(gray, width, height, x1, x3, y1, y3, gap,
                        false, Float.NaN, Float.NaN);
            } else if (withPrintedThree.get(m) && d1 == .5 && d2 == .5 && d3 == .5
                    && TupletNumeralOwnership.completePrintedThree(groups.subList(i, i + 3), result, result.size(),
                            bar, gray, width, height, gap)
                    && score.rests().stream().noneMatch(r -> r.measureIndex() == m
                            && r.positionInMeasure() > a.position() && r.positionInMeasure() < c.position())) {
                numeral = TupletNumeralOwnership.findOwnedNumeral(gray, width, height, x1, x3, y1, y3, gap,
                        true, Float.NaN, Float.NaN, 3, false, false, first, notes, bar, measures);
                if (numeral != null && !TupletNumeralOwnership.beamOwnsNumeral(
                        numeral, first, notes, bar, gray, width, height, x1, x3, gap)) numeral = null;

                if (numeral == null)
                    numeral = repeatNeighborThree(decoderGray, gray, width, height,
                            groups, i, notes, bar, gap);
                if (numeral == null && decoderGray != gray)
                    numeral = recoverCurledThree(decoderGray, gray, width, height, gap,
                            first, notes, bar, x1, x3, y1, y3);
            }
            if (numeral == null || TupletNumeralOwnership.insideOtherSystem(numeral, bar, measures, width, height)) continue;
            result.set(ia, first.withTupletRatio(3, 2));
            result.set(ib, second.withTupletRatio(3, 2));
            result.set(ic, third.withTupletRatio(3, 2));
            changed = true;
        }
        if (decoderGray != gray) {
            changed |= recoverHookedPairs(score, result, groups, decoderGray, gray, width, height);
            changed |= recoverSeparatedRails(score, result, groups, decoderGray, gray, width, height);
            changed |= repairShiftedTriplet(score, result, groups, decoderGray, gray, width, height);
        }
        var recovered = changed
                ? score.withNotes(result, java.util.stream.IntStream.range(0, notes.size()).boxed().toList())
                        .withClockContextSource(score.clockContextSource())
                : score;
        return NearHeadBeamedTriplets.recover(recovered, gray, decoderGray, width, height);
    }

    /**
     * A neighboring read numeral can resolve a staff-rule overlap for an independently closed beam.
     */
    private static HookedQuarterEighth.Mark hookedPair(ScorePageInterpretation score,
            List<ScoreNoteEvent> notes, Onset firstColumn, Onset secondColumn,
            byte[] prepared, byte[] source, int width, int height) {
        if (firstColumn.indices().size() != 1 || secondColumn.indices().size() != 1) return null;
        var first = notes.get(firstColumn.indices().get(0));
        var second = notes.get(secondColumn.indices().get(0));
        int m = first.measureIndex();
        if (m < 0 || m >= score.measures().size() || !sameVoice(first, second)
                || first.staffCount() != 1 || first.stemDirection() != second.stemDirection()) return null;
        double a = ScoreNoteTiming.writtenDurationBeats(first) / first.durationScale();
        double b = ScoreNoteTiming.writtenDurationBeats(second) / second.durationScale();
        if (!(a == 1 && b == .5 || a == .5 && b == 1)
                || !isQuarterEighthMember(first) || !isQuarterEighthMember(second)
                || score.rests().stream().anyMatch(rest -> rest.measureIndex() == m
                        && rest.staffIndex() == first.staffIndex()
                        && rest.positionInMeasure() > first.positionInMeasure()
                        && rest.positionInMeasure() < second.positionInMeasure())) return null;
        var bar = score.measures().get(m);
        float gap = (bar.bottom() - bar.top()) * height / 8;
        float x1 = sourceX(bar, width, firstColumn), x2 = sourceX(bar, width, secondColumn);
        float y1 = Math.min(first.pageY(), second.pageY()) * height;
        float y2 = Math.max(first.pageY(), second.pageY()) * height;
        var raw = HookedQuarterEighth.find(source, width, height, x1, x2, y1, y2, gap, first.stemDirection());
        if (raw == null) return null;
        var other = HookedQuarterEighth.find(prepared, width, height, x1, x2, y1, y2, gap, first.stemDirection());
        return other != null && Math.abs(raw.left() - other.left()) <= gap * .20f
                && Math.abs(raw.right() - other.right()) <= gap * .20f
                && Math.abs(raw.top() - other.top()) <= gap * .20f
                && Math.abs(raw.bottom() - other.bottom()) <= gap * .20f
                ? raw : null;
    }

    private static boolean outsideSingleRail(ScoreNoteEvent head, Onset adjacent, List<ScoreNoteEvent> notes) {
        for (int owner : adjacent.indices()) {
            var other = notes.get(owner);
            if (sameVoice(head, other) && other.beamCount() != 0
                    && head.stemDirection() == other.stemDirection()) return false;
        }
        return true;
    }

    private static boolean isQuarterEighthMember(ScoreNoteEvent n) {
        return n.kind() == ScoreNoteEvent.Kind.PITCHED && !n.crossStaffBeam()
                && n.stemDirection() != 0 && n.beamCount() <= 1 && n.augmentationDots() == 0
                && (n.tupletDivisor() == 1 || n.tupletDivisor() == 3 && n.tupletNormalNotes() == 2);
    }

    private static boolean recoverHookedPairs(ScorePageInterpretation score, List<ScoreNoteEvent> notes,
            List<Onset> groups, byte[] prepared, byte[] source, int width, int height) {
        boolean changed = false;
        for (int i = 0; i + 1 < groups.size(); i++) {
            var a = groups.get(i);
            var b = groups.get(i + 1);
            int first = a.indices().get(0), second = b.indices().get(0);
            if (notes.get(first).tupletDivisor() == 3 && notes.get(second).tupletDivisor() == 3) {
                if (repairBracketFlag(score, notes, a, b, prepared, source, width, height)) {
                    i++;
                    changed = true;
                }
                continue;
            }
            if (hookedPair(score, notes, a, b, prepared, source, width, height) == null) continue;
            notes.set(first, notes.get(first).withTupletRatio(3, 2));
            notes.set(second, notes.get(second).withTupletRatio(3, 2));
            i++;
            changed = true;
        }
        return changed;
    }

    private static boolean repairBracketFlag(ScorePageInterpretation score, List<ScoreNoteEvent> notes,
            Onset a, Onset b, byte[] gray, byte[] source, int width, int height) {
        if (a.indices().size() != 1 || b.indices().size() != 1) return false;
        var first = notes.get(a.indices().get(0));
        var second = notes.get(b.indices().get(0));
        int m = first.measureIndex(), stem = first.stemDirection();
        if (!canShareEighthRestBracket(first) || !canShareEighthRestBracket(second)
                || first.tupletNormalNotes() != 2 || second.tupletNormalNotes() != 2
                || !sameVoice(first, second) || first.staffCount() != 1 || m < 0 || m >= score.measures().size()
                || stem == 0 || stem != second.stemDirection()
                || first.followingRestBeats() > 0 || second.leadingRestBeats() > 0)
            return false;
        var bar = score.measures().get(m);
        float gap = (bar.bottom() - bar.top()) * height / 8;
        float x1 = sourceX(bar, width, a), x2 = sourceX(bar, width, b);
        float y1 = first.pageY() * height, y2 = second.pageY() * height;
        var sourceA = BracketShafts.read(source, width, height, x1, y1, gap, stem);
        var sourceB = BracketShafts.read(source, width, height, x2, y2, gap, stem);
        if (!(sourceA == BracketShafts.Shape.BARE && sourceB == BracketShafts.Shape.FLAGGED
                || sourceB == BracketShafts.Shape.BARE && sourceA == BracketShafts.Shape.FLAGGED)) return false;
        boolean aBare = sourceA == BracketShafts.Shape.BARE;
        var preparedBare = BracketShafts.read(gray, width, height, aBare ? x1 : x2, aBare ? y1 : y2, gap, stem);
        var preparedFlag = BracketShafts.read(gray, width, height, aBare ? x2 : x1, aBare ? y2 : y1, gap, stem);
        if (preparedBare != BracketShafts.Shape.BARE || preparedFlag == BracketShafts.Shape.BARE) return false;
        var raw = HookedQuarterEighth.find(source, width, height, x1, x2,
                Math.min(y1, y2), Math.max(y1, y2), gap, stem);
        var match = HookedQuarterEighth.find(gray, width, height, x1, x2,
                Math.min(y1, y2), Math.max(y1, y2), gap, stem);
        if (raw == null || match == null || Math.abs(raw.left() - match.left()) > gap * .2f
                || Math.abs(raw.right() - match.right()) > gap * .2f
                || Math.abs(raw.top() - match.top()) > gap * .2f
                || Math.abs(raw.bottom() - match.bottom()) > gap * .2f) return false;
        int owner = (aBare ? a : b).indices().get(0);
        notes.set(owner, notes.get(owner).withBeamAndStem(0, stem, ScoreNoteEvent.DURATION_QUARTER));
        return true;
    }

    private record NumberedRail(SeparatedTripletRails.Rail source, SeparatedTripletRails.Rail prepared) {}

    /** Adjacent complete rails resolve competing windows before either group writes its ratio. */
    private static boolean recoverSeparatedRails(ScorePageInterpretation score, List<ScoreNoteEvent> notes,
            List<Onset> groups, byte[] prepared, byte[] source, int width, int height) {
        boolean changed = false;
        for (int i = 0; i + 4 < groups.size(); i++) {
            var first = notes.get(groups.get(i).indices().get(0));
            var second = notes.get(groups.get(i + 1).indices().get(0));
            boolean bracket = first.beamCount() == 0 || second.beamCount() == 0;
            int length = bracket ? 2 : first.beamCount() == 2 ? 4 : 3;
            if (i + length + 2 >= groups.size()) continue;
            int m = first.measureIndex();
            if (m < 0 || m >= score.measures().size() || first.staffCount() != 1) continue;
            var last = notes.get(groups.get(i + length + 2).indices().get(0));
            if (!sameVoice(first, last) || first.positionInMeasure() >= last.positionInMeasure()) continue;
            var bar = score.measures().get(m);
            float gap = (bar.bottom() - bar.top()) * height / 8;
            if (gap < 8 || gap > 30
                    || score.rests().stream().anyMatch(r -> r.measureIndex() == m
                    && r.staffIndex() == first.staffIndex()
                    && r.positionInMeasure() > first.positionInMeasure()
                    && r.positionInMeasure() < last.positionInMeasure())) continue;
            var nextGroup = groups.subList(i + length, i + length + 3);
            var firstGroup = groups.subList(i, i + length);
            boolean incomplete = false;
            for (int k = i; k < i + length + 3; k++)
                incomplete |= notes.get(groups.get(k).indices().get(0)).tupletDivisor() == 1;
            if (!incomplete) continue;
            var b = numberedRail(nextGroup, notes, bar, prepared, source, width, height, gap);
            if (b == null) continue;
            if (bracket) {
                var hook = hookedPair(score, notes, groups.get(i), groups.get(i + 1),
                        prepared, source, width, height);
                if (hook == null || hook.right() >= Math.min(b.source.left(), b.prepared.left()))
                    continue;
            } else {
                var a = numberedRail(firstGroup, notes, bar, prepared, source, width, height, gap);
                if (a == null || !SeparatedTripletRails.separated(source, width, height, a.source, b.source, gap)
                        || !SeparatedTripletRails.separated(prepared, width, height, a.prepared, b.prepared, gap))
                    continue;
            }
            for (int k = i; k < i + length + 3; k++) {
                int owner = groups.get(k).indices().get(0);
                notes.set(owner, notes.get(owner).withTupletRatio(3, 2));
            }
            i += length + 2;
            changed = true;
        }
        return changed;
    }

    /** A separate flagged eighth cannot own the first slot of a later printed beam. */
    private static boolean repairShiftedTriplet(ScorePageInterpretation score, List<ScoreNoteEvent> notes,
            List<Onset> groups, byte[] prepared, byte[] source, int width, int height) {
        boolean changed = false;
        for (int i = 2; i + 2 < groups.size(); i++) {
            var leading = groups.get(i - 2);
            var prior = groups.get(i - 1);
            if (leading.indices().size() != 1 || prior.indices().size() != 1) continue;
            var anchor = notes.get(leading.indices().get(0));
            int displaced = prior.indices().get(0);
            var previous = notes.get(displaced);
            var first = notes.get(groups.get(i).indices().get(0));
            var second = notes.get(groups.get(i + 1).indices().get(0));
            var last = notes.get(groups.get(i + 2).indices().get(0));
            int m = previous.measureIndex();
            if (!sameVoice(anchor, previous) || !sameVoice(previous, first) || !sameVoice(first, last)
                    || anchor.tupletDivisor() != 1 || ScoreNoteTiming.writtenDurationBeats(anchor) < 1
                    || previous.staffCount() != 1 || previous.beamCount() != 1
                    || previous.augmentationDots() != 0 || previous.tupletDivisor() != 3
                    || previous.tupletNormalNotes() != 2 || first.tupletDivisor() != 3
                    || second.tupletDivisor() != 3 || last.tupletDivisor() != 1
                    || m < 0 || m >= score.measures().size()) continue;
            if (score.rests().stream().anyMatch(rest -> rest.measureIndex() == m
                    && rest.staffIndex() == first.staffIndex()
                    && rest.positionInMeasure() > anchor.positionInMeasure()
                    && rest.positionInMeasure() < last.positionInMeasure())) continue;
            var bar = score.measures().get(m);
            float gap = (bar.bottom() - bar.top()) * height / 8;
            var rail = numberedRail(groups.subList(i, i + 3), notes, bar, prepared, source, width, height, gap);
            float priorX = sourceX(bar, width, prior);
            if (rail == null || !SeparatedTripletRails.clearBefore(source, width, height, rail.source, priorX, gap)
                    || !SeparatedTripletRails.clearBefore(prepared, width, height, rail.prepared, priorX, gap))
                continue;
            notes.set(displaced, previous.withTupletRatio(1, 1));
            int end = groups.get(i + 2).indices().get(0);
            notes.set(end, notes.get(end).withTupletRatio(3, 2));
            i += 2;
            changed = true;
        }
        return changed;
    }

    private static NumberedRail numberedRail(List<Onset> group, List<ScoreNoteEvent> notes,
            MeasureRegion bar, byte[] prepared, byte[] source, int width, int height, float gap) {
        var first = notes.get(group.get(0).indices().get(0));
        int length = group.size(), side = first.stemDirection();
        float[] xs = new float[length], ys = new float[length];
        for (int i = 0; i < length; i++) {
            var onset = group.get(i);
            if (onset.indices().size() != 1) return null;
            var n = notes.get(onset.indices().get(0));
            if (!sameVoice(first, n) || n.stemDirection() != side || n.kind() != ScoreNoteEvent.Kind.PITCHED
                    || n.crossStaffBeam() || n.augmentationDots() != 0
                    || (n.articulations() & NoteOrnament.GRACE) != 0
                    || n.beamCount() != (length == 4 && i < 2 ? 2 : 1)
                    || n.tupletDivisor() != 1 && (n.tupletDivisor() != 3 || n.tupletNormalNotes() != 2))
                return null;
            xs[i] = sourceX(bar, width, onset);
            ys[i] = n.pageY() * height;
        }
        var a = SeparatedTripletRails.read(source, width, height, xs, ys, gap, side);
        if (a == null || !SeparatedTripletRails.leadingSecondary(source, width, height, a, xs, gap, side))
            return null;
        var ink = SeparatedTripletRails.numeral(source, width, height, a, gap, side);
        if (ink == null) return null;
        var b = SeparatedTripletRails.read(prepared, width, height, xs, ys, gap, side);
        if (b == null || !SeparatedTripletRails.leadingSecondary(prepared, width, height, b, xs, gap, side))
            return null;
        var comparison = SeparatedTripletRails.numeral(prepared, width, height, b, gap, side);
        return comparison != null && Math.abs(comparison.left - ink.left) <= gap * .2f
                && Math.abs(comparison.top - ink.top) <= gap * .2f
                && Math.abs(comparison.right - ink.right) <= gap * .2f
                && Math.abs(comparison.bottom - ink.bottom) <= gap * .2f
                ? new NumberedRail(a, b) : null;
    }

    private static Glyph recoverCurledThree(byte[] prepared, byte[] source, int width, int height,
            float gap, ScoreNoteEvent first, List<ScoreNoteEvent> notes, MeasureRegion bar,
            float x1, float x3, float y1, float y3) {
        var raw = CurledTupletThree.find(source, width, height, x1, x3, y1, y3, gap,
                first.stemDirection(), c -> TupletNumeralOwnership.beamOwnsNumeral(
                        new Glyph(c.left, c.top, c.right, c.bottom), first, notes, bar,
                        source, width, height, x1, x3, gap));
        if (raw == null) return null;
        var support = CurledTupletThree.find(prepared, width, height, x1, x3, y1, y3, gap,
                first.stemDirection(), c -> Math.abs(c.left - raw.left) <= gap * .2f
                        && Math.abs(c.top - raw.top) <= gap * .2f
                        && Math.abs(c.right - raw.right) <= gap * .2f
                        && Math.abs(c.bottom - raw.bottom) <= gap * .2f
                        && TupletNumeralOwnership.beamOwnsNumeral(new Glyph(c.left, c.top, c.right, c.bottom),
                                first, notes, bar, prepared, width, height, x1, x3, gap));
        return support == null ? null : new Glyph(raw.left, raw.top, raw.right, raw.bottom);
    }

    private static Glyph repeatNeighborThree(
            byte[] decoderGray, byte[] sourceGray, int width, int height, List<Onset> groups,
            int start, List<ScoreNoteEvent> notes, MeasureRegion bar,
            float gap) {
        if (decoderGray == sourceGray) return null;
        var a = groups.get(start);
        var b = groups.get(start + 1);
        var c = groups.get(start + 2);
        var first = notes.get(a.indices().get(0));
        float x1 = sourceX(bar, width, a), x3 = sourceX(bar, width, c);
        float top = Math.min(a.top(), Math.min(b.top(), c.top())) * height;
        float bottom = Math.max(a.bottom(), Math.max(b.bottom(), c.bottom())) * height;
        for (int next = start + 3; next <= start + 4 && next + 2 < groups.size(); next++) {
            var observed = groups.subList(next, next + 3);
            boolean matches = true;
            for (var attack : observed) {
                var n = notes.get(attack.indices().get(0));
                if (!sameVoice(n, first) || n.stemDirection() != first.stemDirection()
                        || n.tupletDivisor() != 3 || n.tupletNormalNotes() != 2
                        || n.augmentationDots() != 0) matches = false;
            }
            if (!matches || !TupletNumeralOwnership.completePrintedThree(
                    observed, notes, notes.size(), bar, sourceGray, width, height, gap)) continue;
            var refFirst = observed.get(0);
            var refMiddle = observed.get(1);
            var refLast = observed.get(2);
            float refX1 = sourceX(bar, width, refFirst), refX3 = sourceX(bar, width, refLast);
            float refTop = Math.min(refFirst.top(), Math.min(refMiddle.top(), refLast.top())) * height;
            float refBottom = Math.max(refFirst.bottom(), Math.max(refMiddle.bottom(), refLast.bottom())) * height;
            if (Math.abs(top - refTop) > gap) continue;
            float x2 = sourceX(bar, width, b), refX2 = sourceX(bar, width, refMiddle);
            float firstIntervalChange = (x2 - x1) - (refX2 - refX1);
            float secondIntervalChange = (x3 - x2) - (refX3 - refX2);
            if (!matchingRepeatedThreeSpacing(firstIntervalChange, secondIntervalChange, gap,
                    notes.get(b.indices().get(0)).writtenAccidental() != ScoreNoteEvent.ACCIDENTAL_FROM_KEY,
                    notes.get(c.indices().get(0)).writtenAccidental() != ScoreNoteEvent.ACCIDENTAL_FROM_KEY)) continue;
            var refNote = notes.get(refFirst.indices().get(0));
            var reference = findPrintedThree(decoderGray, width, height, refX1, refX3, refTop, refBottom, gap, true, Float.NaN, Float.NaN);
            if (reference == null || !TupletNumeralOwnership.beamOwnsNumeral(reference, refNote, notes, bar, decoderGray,
                    width, height, refX1, refX3, gap)) continue;
            int[] ref = {reference.left(), reference.top(), reference.right(), reference.bottom()};
            float dx = (x1 + x3 - refX1 - refX3) * .5f;
            var match = RepeatedTupletNumeral.findJoined(decoderGray, width, height, ref, x1, x3,
                    top, bottom, gap, box -> {
                        if (Math.abs(box[0] - ref[0] - dx) > gap * .55f
                                || Math.abs(box[1] - ref[1] - (top - refTop)) > gap * .55f) return false;
                        var glyph = new Glyph(box[0], box[1], box[2], box[3]);
                        return TupletNumeralOwnership.beamOwnsNumeral(glyph, first, notes, bar, decoderGray,
                                width, height, x1, x3, gap);
                    });
            if (match != null) return new Glyph(match[0], match[1], match[2], match[3]);
        }
        return null;
    }

    static boolean matchingRepeatedThreeSpacing(float firstChange, float secondChange, float gap,
            boolean middleAccidental, boolean finalAccidental) {
        float extentChange = firstChange + secondChange;
        if (Math.abs(extentChange) <= gap) return true;
        if (extentChange < 0 || extentChange > 1.25f * gap) return false;
        // Give a printed accidental extra space immediately before its head.
        return middleAccidental && firstChange > 0 && Math.abs(secondChange) <= .35f * gap
                || finalAccidental && secondChange > 0 && Math.abs(firstChange) <= .35f * gap;
    }

    private static boolean eligibleSourceTriplet(ScoreNoteEvent note) {
        return note.kind() == ScoreNoteEvent.Kind.PITCHED && note.tupletDivisor() == 1
                && note.augmentationDots() == 0 && !note.crossStaffBeam()
                && (note.articulations() & NoteOrnament.GRACE) == 0;
    }

    private static float sourceX(MeasureRegion bar, int width, Onset onset) {
        return (bar.left() + onset.position() * (bar.right() - bar.left())) * width;
    }

    /**
     * Preserve one rhythm within a finite printed three-head eighth beam when
     * the numeral was assigned to only part of that group on a multistaff system.
     */
    private static boolean recoverPartialSourceBeams(
            ScorePageInterpretation score, List<ScoreNoteEvent> notes, List<Onset> groups,
            byte[] decoderGray, byte[] gray, int width, int height) {
        List<RawStaffLineDetector.StaffLines> sourceStaffs = null;
        boolean changed = false;
        // Work from right to left so a proved following figure can supply the
        // printed shape when a staff rule touches the preceding numeral.
        for (int i = groups.size() - 3; i >= 0; i--) {
            var a = groups.get(i);
            var b = groups.get(i + 1);
            var c = groups.get(i + 2);
            if (a.indices().size() != 1 || b.indices().size() != 1 || c.indices().size() != 1) continue;
            int ai = a.indices().get(0), bi = b.indices().get(0), ci = c.indices().get(0);
            var first = notes.get(ai);
            var middle = notes.get(bi);
            var last = notes.get(ci);
            int measure = first.measureIndex();
            if (first.staffCount() < 2 || measure < 0 || measure >= score.measures().size()
                    || !sameVoice(first, middle) || !sameVoice(first, last)
                    || !eligiblePartialBeamHead(first) || !eligiblePartialBeamHead(middle)
                    || !eligiblePartialBeamHead(last)) continue;
            int marked = (first.tupletDivisor() == 3 ? 1 : 0)
                    + (middle.tupletDivisor() == 3 ? 1 : 0) + (last.tupletDivisor() == 3 ? 1 : 0);
            if (marked != 1 && marked != 2) continue;
            if (score.rests().stream().anyMatch(rest -> rest.measureIndex() == measure
                    && rest.staffIndex() == first.staffIndex() && rest.staffCount() == first.staffCount()
                    && rest.positionInMeasure() > a.position() && rest.positionInMeasure() < c.position()))
                continue;

            var bar = score.measures().get(measure);
            if (sourceStaffs == null) sourceStaffs = RawStaffLineDetector.detectPrepared(gray, width, height);
            var localStaffs = sourceStaffs.stream()
                    .filter(staff -> staff.center() >= bar.top() * height
                            && staff.center() <= bar.bottom() * height).toList();
            if (localStaffs.size() != first.staffCount()
                    || first.staffIndex() < 0 || first.staffIndex() >= localStaffs.size()) continue;
            float gap = Math.round(localStaffs.get(first.staffIndex()).gap());
            float x1 = sourceX(bar, width, a), x3 = sourceX(bar, width, c);
            if (x3 - x1 < gap * 2 || x3 - x1 > gap * 9) continue;
            var group = groups.subList(i, i + 3);
            if (!TupletNumeralOwnership.completePrintedThree(group, notes, notes.size(), bar, gray, width, height, gap)
                    || connectsOutsidePartialBeam(groups, notes, i - 1, first,
                            bar, gray, width, height, gap)
                    || connectsOutsidePartialBeam(groups, notes, i + 3, last,
                            bar, gray, width, height, gap)) continue;

            float top = Math.min(a.top(), Math.min(b.top(), c.top())) * height;
            float bottom = Math.max(a.bottom(), Math.max(b.bottom(), c.bottom())) * height;
            Glyph mark = TupletNumeralOwnership.findOwnedNumeral(gray, width, height, x1, x3, top, bottom, gap,
                    true, Float.NaN, Float.NaN, 3, true, false, first, notes, bar, score.measures());
            if (mark != null && !TupletNumeralOwnership.beamOwnsNumeral(mark, first, notes, bar, gray, width, height, x1, x3, gap))
                mark = null;
            if (mark == null) {
                mark = repeatNeighborThree(decoderGray, gray, width, height, groups, i, notes, bar, gap);
                if (mark == null || repeatNeighborThree(gray, decoderGray, width, height,
                        groups, i, notes, bar, gap) == null) continue;
            }
            if (TupletNumeralOwnership.insideOtherSystem(mark, bar, score.measures(), width, height)) continue;
            notes.set(ai, first.withTupletRatio(3, 2));
            notes.set(bi, middle.withTupletRatio(3, 2));
            notes.set(ci, last.withTupletRatio(3, 2));
            changed = true;
        }
        return changed;
    }

    private static boolean eligiblePartialBeamHead(ScoreNoteEvent note) {
        return (eligibleSourceTriplet(note) || note.tupletDivisor() == 3 && note.tupletNormalNotes() == 2)
                && note.kind() == ScoreNoteEvent.Kind.PITCHED && note.beamCount() == 1
                && note.augmentationDots() == 0 && !note.crossStaffBeam()
                && note.leadingRestBeats() == 0 && note.followingRestBeats() == 0
                && (note.articulations() & NoteOrnament.GRACE) == 0;
    }

    private static boolean connectsOutsidePartialBeam(
            List<Onset> groups, List<ScoreNoteEvent> notes, int outside, ScoreNoteEvent edge,
            MeasureRegion bar, byte[] gray, int width, int height, float gap) {
        if (outside < 0 || outside >= groups.size()) return false;
        for (int index : groups.get(outside).indices()) {
            var n = notes.get(index);
            if (!sameVoice(n, edge) || n.stemDirection() != edge.stemDirection()) continue;
            float x = (bar.left() + n.positionInMeasure() * (bar.right() - bar.left())) * width;
            float edgeX = (bar.left() + edge.positionInMeasure() * (bar.right() - bar.left())) * width;
            if (x < edgeX ? PrintedTupletBeamOwner.connectedHeads(
                            gray, width, height, x, n.pageY() * height, edgeX, edge.pageY() * height,
                            gap, edge.stemDirection())
                    : PrintedTupletBeamOwner.connectedHeads(
                            gray, width, height, edgeX, edge.pageY() * height, x, n.pageY() * height,
                            gap, edge.stemDirection())) return true;
        }
        return false;
    }

    private static Glyph hookedMixedPair(
            byte[] gray, int width, int height, float x1, float x2, float y1, float y2, float gap) {
        var crop = TupletNumeralInk.crop(gray, width, height, x1, x2, y1, y2, gap);
        if (crop == null) return null;
        Glyph previous = null;
        int previousThreshold = Integer.MIN_VALUE;
        for (int level : new int[] {165, 150, 140, 135, 130, 120}) {
            int threshold = crop.effectiveThreshold(level);
            if (threshold == previousThreshold) continue;
            previousThreshold = threshold;
            var window = crop.window(level, true);
            if (window == null) continue;
            int left = window.left(), top = window.top();
            Glyph candidate = findPrintedNumeral(window.pixels(), window.width(), window.height(),
                    x1 - left, x2 - left, y1 - top, y2 - top, gap, true, Float.NaN, Float.NaN,
                    3, true, found -> {
                        int l = found.left() + left, r = found.right() + left;
                        int t = found.top() + top, b = found.bottom() + top;
                        return TupletBracketEvidence.connectedBracketHook(gray, width, height, x1 - gap * .3f, l - 2, t, b, gap)
                                && TupletBracketEvidence.connectedBracketHook(gray, width, height, x2 + gap * .3f, r + 2, t, b, gap);
                    });
            if (candidate == null) continue;
            var found = new Glyph(candidate.left() + left, candidate.top() + top,
                    candidate.right() + left, candidate.bottom() + top);
            if (!TupletNumeralInk.hasGlyphContrast(gray, width, height,
                    found.left(), found.top(), found.right(), found.bottom(), gap)) continue;
            if (previous != null
                    && Math.abs(previous.left() - found.left()) <= gap * .25f
                    && Math.abs(previous.right() - found.right()) <= gap * .25f
                    && Math.abs(previous.top() - found.top()) <= gap * .25f
                    && Math.abs(previous.bottom() - found.bottom()) <= gap * .25f) return found;
            previous = found;
        }
        return null;
    }

    private static List<ScoreNoteEvent> mixedBracketPairs(
            List<ScoreNoteEvent> notes,
            List<Onset> groups,
            List<MeasureRegion> measures,
            byte[] gray,
            int width,
            int height) {
        List<ScoreNoteEvent> result = new ArrayList<>(notes);
        for (int i = 0; i + 1 < groups.size(); i++) {
            Onset a = groups.get(i), b = groups.get(i + 1);
            if (a.indices().size() != 1 || b.indices().size() != 1) continue;
            ScoreNoteEvent first = result.get(a.indices().get(0)),
                    last = result.get(b.indices().get(0));
            if (!sameVoice(first, last)
                    || first.measureIndex() < 0
                    || first.measureIndex() >= measures.size()
                    || first.augmentationDots() != 0
                    || last.augmentationDots() != 0
                    || first.tupletDivisor() != 1
                    || last.tupletDivisor() != 1
                    || ((first.articulations() | last.articulations()) & NoteOrnament.GRACE) != 0)
                continue;
            double d1 = ScoreNoteTiming.writtenDurationBeats(first),
                    d2 = ScoreNoteTiming.writtenDurationBeats(last);
            if (d1 <= 0
                    || d2 <= 0
                    || Math.max(d1, d2) > 2
                    || Math.abs(Math.max(d1, d2) / Math.min(d1, d2) - 2) > .001) continue;
            MeasureRegion region = measures.get(first.measureIndex());
            float gap =
                    Math.max(
                            4,
                            (region.bottom() - region.top()) * height / (8 * first.staffCount()));
            float x1 = (region.left() + a.position() * (region.right() - region.left())) * width;
            float x2 = (region.left() + b.position() * (region.right() - region.left())) * width;
            if (x2 - x1 < gap * 2 || x2 - x1 > gap * 18) continue;
            Glyph numeral =
                    findPrintedThree(
                            gray,
                            width,
                            height,
                            x1,
                            x2,
                            Math.min(a.top(), b.top()) * height,
                            Math.max(a.bottom(), b.bottom()) * height,
                            gap,
                            false,
                            Float.NaN,
                            Float.NaN);
            if (numeral == null && Math.min(first.staffStep(), last.staffStep()) >= 8) {
                float bottom = (first.pageY() + last.pageY()) * height * .5f
                        + (first.staffStep() + last.staffStep()) * gap * .25f;
                numeral = belowStaffMixedBracket(gray, width, height, x1, x2, bottom, gap);
            }
            if (numeral == null || TupletNumeralOwnership.insideOtherSystem(numeral, region, measures, width, height))
                continue;
            for (int index : new int[] {a.indices().get(0), b.indices().get(0)}) {
                ScoreNoteEvent n = result.get(index);
                result.set(index, n.withTupletRatio(3, 2));
            }
            i++;
        }
        return result;
    }

    /** Locate both hooks of a mixed triplet when ledger heads lie far above its numeral. */
    private static Glyph belowStaffMixedBracket(
            byte[] gray, int width, int height, float x1, float x2, float bottom, float gap) {
        int left = Math.max(0, Math.round(x1 - gap * .1f));
        int right = Math.min(width - 1, Math.round(x2 + gap * .1f));
        int top = Math.max(0, Math.round(bottom + gap * .2f));
        int end = Math.min(height - 1, Math.round(bottom + gap * 2.5f));
        if (top >= end || left >= right || (long) (right - left + 1) * (end - top + 1) > 16_384) return null;
        for (int level : new int[] {135, 155, 165}) {
            var crop = RawNumeralComponents.capture(gray, width, height, left, top, right, end,
                    level, () -> {}, () -> {});
            for (var glyph : crop.components()) {
                int tw = glyph.right - glyph.left + 1, th = glyph.bottom - glyph.top + 1;
                if (glyph.left == left || glyph.right == right
                        || tw < gap * .5f || tw > gap * 1.35f || th < gap * .85f || th > gap * 1.7f
                        || !isIsolatedThree(glyph, width)) continue;
                boolean a= TupletBracketEvidence.connectedBracketHook(gray, width, height, x1 - gap * .5f, glyph.left - 2,
                        glyph.top, glyph.bottom, gap);
                boolean b= TupletBracketEvidence.connectedBracketHook(gray, width, height, x2 + gap * .25f, glyph.right + 2,
                        glyph.top, glyph.bottom, gap);
                if (a && b)
                    return new Glyph(glyph.left, glyph.top, glyph.right, glyph.bottom);
            }
        }
        return null;
    }

    private static Optional<ScoreMeterChange> meterAt(
            List<ScoreMeterChange> meters, int measure) {
        ScoreMeterChange selected = null;
        boolean conflict = false;
        for (var meter : meters) {
            if (meter.measureIndex() < 0 || meter.measureIndex() > measure) continue;
            if (selected == null || meter.measureIndex() > selected.measureIndex()) {
                selected = meter;
                conflict = false;
            } else if (meter.measureIndex() == selected.measureIndex() && !meter.equals(selected)) {
                conflict = true;
            }
        }
        return conflict ? Optional.empty() : Optional.ofNullable(selected);
    }

    /** Capture owned eighth-note pairs and resolve them when the local compound meter closes the bar. */
    /** Printed duplets require compound meter and a complete unambiguous staff clock. */
    static List<ScoreNoteEvent> compoundDuplets(
            List<ScoreNoteEvent> sourceNotes,
            List<MeasureRegion> measures,
            List<ScoreMeterChange> meters,
            byte[] gray,
            int width,
            int height) {
        var notes = BracketedDuplets.capture(sourceNotes, measures, gray, width, height);
        if (meters == null || meters.isEmpty() || notes.isEmpty()) return notes;
        var groups = onsets(notes);
        var duplets = beamedTuplets(notes, groups, measures, gray, width, height, 2, notes.size(), false);
        var candidate = beamedTuplets(duplets, groups, measures, gray, width, height, 4, notes.size(), false);
        var result = new ArrayList<>(notes);
        var meterByMeasure = new HashMap<Integer, Optional<ScoreMeterChange>>();
        var approvedStaffs = new HashMap<MeasureStaff, Boolean>();
        for (int i = 0; i < notes.size(); i++) {
            var n = candidate.get(i);
            if ((n.tupletDivisor() != 2 && n.tupletDivisor() != 4)
                    || notes.get(i).tupletDivisor() != 1) continue;
            var selected = meterByMeasure.computeIfAbsent(n.measureIndex(), m -> meterAt(meters, m))
                    .orElse(null);
            if (selected == null
                    || selected.denominator() != 8
                    || selected.numerator() < 6
                    || selected.numerator() % 3 != 0) continue;
            boolean approved = approvedStaffs.computeIfAbsent(MeasureStaff.of(n), key -> {
                double expected = selected.numerator() * .5;
                double old = staffClock(groups, notes, n, key.staff(), notes.size());
                double fixed = staffClock(groups, candidate, n, key.staff(), notes.size());
                return Double.isFinite(old)
                        && Double.isFinite(fixed)
                        && old < expected - .001
                        && Math.abs(fixed - expected) < .001;
            });
            if (approved) result.set(i, n);
        }
        return BracketedDuplets.resolve(List.copyOf(result), meters, false);
    }

    static List<ScoreNoteEvent> contextualTuplets(
            List<ScoreNoteEvent> notes, List<ScoreMeterChange> meters, boolean openingPickup) {
        return BracketedDuplets.resolve(contextualSevens(notes, meters, openingPickup), meters, openingPickup);
    }

    /** Resolve a complete printed seven against an established, closed staff clock. */
    static List<ScoreNoteEvent> contextualSevens(
            List<ScoreNoteEvent> notes, List<ScoreMeterChange> meters, boolean openingPickup) {
        if (notes == null || notes.isEmpty() || meters == null || meters.isEmpty()) return notes;
        var result = new ArrayList<>(notes);
        var meterByMeasure = new HashMap<Integer, Optional<ScoreMeterChange>>();
        var sevensByStaff = new HashMap<MeasureStaff, List<Integer>>();
        for (int i = 0; i < notes.size(); i++) {
            var note = notes.get(i);
            if (note.tupletDivisor() == 7)
                sevensByStaff.computeIfAbsent(MeasureStaff.of(note), ignored -> new ArrayList<>()).add(i);
        }
        List<Onset> originalGroups = null;
        List<ScoreNoteEvent> candidate = null;
        for (var members : sevensByStaff.values()) {
            if (members.size() != 7) continue;
            var first = notes.get(members.get(0));
            if (first.tupletNormalNotes() != 4
                    || (first.beamCount() != 2 && first.beamCount() != 3)
                    || openingPickup && first.measureIndex() == 0) continue;
            var selected = meterByMeasure.computeIfAbsent(first.measureIndex(), m -> meterAt(meters, m))
                    .orElse(null);
            if (selected == null) continue;
            float left = first.positionInMeasure(),
                    right = notes.get(members.get(6)).positionInMeasure();
            boolean interrupted = false;
            for (var n : notes) {
                if (sameVoice(first, n)
                        && n.positionInMeasure() > left
                        && n.positionInMeasure() < right
                        && n.tupletDivisor() != 7) {
                    interrupted = true;
                    break;
                }
            }
            if (interrupted) continue;
            // Two-beam sevens may fill six sixteenths. Three-beam sevens may
            // fill eight thirty-seconds when the other written beats need a full beat.
            int normal = first.beamCount() == 2 ? 6 : 8;
            boolean valid = true;
            float previous = -1;
            for (int i : members) {
                var n = notes.get(i);
                if (n.tupletNormalNotes() != 4
                        || n.beamCount() != first.beamCount()
                        || n.augmentationDots() != 0
                        || n.leadingRestBeats() != 0
                        || n.followingRestBeats() != 0
                        || previous >= 0 && n.positionInMeasure() - previous < .018f) {
                    valid = false;
                    break;
                }
                previous = n.positionInMeasure();
            }
            if (!valid) continue;
            if (originalGroups == null) {
                originalGroups = onsets(notes);
                candidate = new ArrayList<>(notes);
            }
            for (int i : members) candidate.set(i, notes.get(i).withTupletRatio(7, normal));
            double before =
                    staffClock(originalGroups, notes, first, first.staffIndex(), notes.size());
            double after =
                    staffClock(originalGroups, candidate, first, first.staffIndex(), candidate.size());
            double expected = selected.quarterBeats();
            boolean approved = Double.isFinite(before)
                    && Double.isFinite(after)
                    && before < expected - .001
                    && Math.abs(after - expected) < .001;
            for (int i : members) {
                if (approved) result.set(i, candidate.get(i));
                candidate.set(i, notes.get(i));
            }
        }
        return List.copyOf(result);
    }

    private static List<ScoreNoteEvent> beamedTuplets(
            List<ScoreNoteEvent> notes,
            List<Onset> groups,
            List<MeasureRegion> measures,
            byte[] gray,
            int width,
            int height,
            int divisor,
            int virtualStart,
            boolean rapidQuadruplets) {
        return beamedTuplets(notes, groups, measures, gray, width, height, divisor, virtualStart,
                rapidQuadruplets, null);
    }

    private static List<ScoreNoteEvent> beamedTuplets(
            List<ScoreNoteEvent> notes,
            List<Onset> groups,
            List<MeasureRegion> measures,
            byte[] gray,
            int width,
            int height,
            int divisor,
            int virtualStart,
            boolean rapidQuadruplets,
            List<SevenOwner> owners) {
        List<ScoreNoteEvent> result = new ArrayList<>(notes);
        for (int i = 0; i + divisor - 1 < groups.size(); i++) {
            Onset firstGroup = groups.get(i);
            for (int index : firstGroup.indices()) {
                ScoreNoteEvent first = result.get(index);
                if (first.tupletDivisor() != 1
                        || first.beamCount() < 1
                        || (first.augmentationDots() != 0 && !(divisor == 7 && first.augmentationDots() == 1))
                        || first.measureIndex() < 0
                        || first.measureIndex() >= measures.size()) continue;
                if (divisor == 4 && (first.beamCount() > 2) != rapidQuadruplets) continue;
                List<Onset> run = new ArrayList<>();
                float minimum = Float.MAX_VALUE, maximum = 0;
                boolean valid = true;
                for (int j = 0; j < divisor; j++) {
                    Onset onset = TripletOnsetOwnership.matching(groups.get(i + j), result, first, divisor == 7);
                    if (onset == null) {
                        valid = false;
                        break;
                    }
                    if (j > 0) {
                        float delta = onset.position() - run.get(j - 1).position();
                        minimum = Math.min(minimum, delta);
                        maximum = Math.max(maximum, delta);
                    }
                    run.add(onset);
                }
                if (!valid || minimum < .012f || maximum > minimum * 1.6f) continue;
                // A longer uninterrupted run does not become a shorter tuplet merely
                // because a numeral happens to be nearby.
                MeasureRegion bar = measures.get(first.measureIndex());
                float gap =
                        Math.max(4, (bar.bottom() - bar.top()) * height / (8 * first.staffCount()));
                boolean wideSextuplet = divisor == 6 && first.beamCount() >= 3;
                int maximumGapCount = wideSextuplet ? 6 : 5;
                if (i > 0
                        && TripletOnsetOwnership.matching(groups.get(i - 1), result, first, divisor == 7) != null
                        && !(divisor == 7 && TripletOnsetOwnership.oppositeSingleStem(groups.get(i - 1), firstGroup, result))
                        && firstGroup.position() - groups.get(i - 1).position() < minimum * 1.5f
                        && !TripletOnsetOwnership.separateTupletBoundary(
                                groups.get(i - 1), firstGroup, bar, gray, width, height, gap,
                                maximumGapCount)
                        && !((divisor >= 5 && divisor <= 7)
                                && TripletOnsetOwnership.adjacentTuplet(
                                        groups, result, i - divisor, first, bar, gray, width, height,
                                        gap, divisor))) continue;
                if (i + divisor < groups.size()
                        && TripletOnsetOwnership.matching(groups.get(i + divisor), result, first, divisor == 7) != null
                        && !(divisor == 7 && TripletOnsetOwnership.oppositeSingleStem(
                                run.get(divisor - 1), groups.get(i + divisor), result))
                        && groups.get(i + divisor).position() - run.get(divisor - 1).position()
                                < minimum * 1.5f
                        && !TripletOnsetOwnership.separateTupletBoundary(
                                run.get(divisor - 1),
                                groups.get(i + divisor),
                                bar,
                                gray,
                                width,
                                height,
                                gap,
                                maximumGapCount)
                        && !((divisor >= 5 && divisor <= 7)
                                && TripletOnsetOwnership.adjacentTuplet(
                                        groups, result, i + divisor, first, bar, gray, width, height,
                                        gap, divisor))) continue;
                float x1 =
                        (bar.left() + run.get(0).position() * (bar.right() - bar.left())) * width;
                float lastX =
                        (bar.left() + run.get(divisor - 1).position() * (bar.right() - bar.left()))
                                * width;
                // A six-note run of short values can span five wide engraved intervals.
                // It still needs separate outer edges and the owned printed numeral.
                int maxSpan = wideSextuplet ? 5 * maximumGapCount : 26;
                if (lastX - x1 < gap * 3 || lastX - x1 > gap * maxSpan) continue;
                float y1 = Float.MAX_VALUE, y2 = -Float.MAX_VALUE;
                for (Onset onset : run) {
                    y1 = Math.min(y1, onset.top() * height);
                    y2 = Math.max(y2, onset.bottom() * height);
                }
                if (divisor >= 4) {
                    boolean separated = false;
                    for (int j = 1; j < run.size(); j++) {
                        Onset previous = run.get(j - 1), next = run.get(j);
                        float previousX =
                                (bar.left() + previous.position() * (bar.right() - bar.left()))
                                        * width;
                        float nextX =
                                (bar.left() + next.position() * (bar.right() - bar.left())) * width;
                        if (SeparateBeamGroups.between(
                                gray,
                                width,
                                height,
                                previousX,
                                previous.top() * height,
                                nextX,
                                next.top() * height,
                                gap)) {
                            separated = true;
                            break;
                        }
                    }
                    if (separated) continue;
                }
                Glyph numeral =
                        TupletNumeralOwnership.findOwnedNumeral(
                                gray,
                                width,
                                height,
                                x1,
                                lastX,
                                y1,
                                y2,
                                gap,
                                true,
                                Float.NaN,
                                Float.NaN,
                                divisor,
                                divisor == 6 || divisor == 2 || divisor == 4,
                                false,
                                first,
                                result.subList(0, Math.min(virtualStart, result.size())),
                                bar,
                                measures);
                if (numeral == null && divisor == 6 && first.beamCount() == 2)
                    numeral = centeredSextupletSix(run, result, virtualStart, first, bar,
                            measures, gray, width, height, gap, y1);
                if (numeral == null || TupletNumeralOwnership.insideOtherSystem(numeral, bar, measures, width, height))
                    continue;
                if (rapidQuadruplets
                        && (Math.abs((numeral.left() + numeral.right()) / 2f
                                        - (x1 + lastX) / 2f) > gap
                                || !rapidQuadrupletCloses(groups, result, i, first, virtualStart)))
                    continue;
                if ((divisor == 2 || divisor == 4)
                        && !TupletNumeralOwnership.beamOwnsNumeral(
                                numeral, first, notes, bar, gray, width, height, x1, lastX, gap))
                    continue;
                if (owners != null && divisor == 7)
                    owners.add(new SevenOwner(first.measureIndex(), first.staffIndex(), first.staffCount(),
                            run.get(0).position(), run.get(6).position(), numeral));
                for (Onset onset : run)
                    for (int at : onset.indices()) {
                        ScoreNoteEvent n = result.get(at);
                        int normal = switch (divisor) {
                            case 2 -> 3;
                            case 4 -> n.beamCount() >= 2 ? 6 : 3;
                            default -> ScoreNoteEvent.defaultTupletNormalNotes(divisor);
                        };
                        result.set(at, n.withTupletRatio(divisor, normal));
                    }
            }
        }
        return List.copyOf(result);
    }

    private record RepeatedPitch(int measure, int staff, int pitch) {}

    /** A mixed-pitch seven has its own printed number opposite seven attached upstems. */
    private static List<ScoreNoteEvent> markMovingSeptuplets(
            List<ScoreNoteEvent> notes, int realCount, List<MeasureRegion> measures,
            byte[] prepared, byte[] source, int width, int height) {
        if (realCount < 7 || prepared == source || prepared == null || source == null
                || width <= 0 || height <= 0 || prepared.length != (long) width * height
                || source.length != prepared.length) return notes;
        var byStaff = new java.util.HashMap<Long, List<Integer>>();
        for (int i = 0; i < realCount; i++) {
            var n = notes.get(i);
            if (n.staffCount() != 2 || n.measureIndex() < 0 || n.measureIndex() >= measures.size()) continue;
            long key = ((long) n.measureIndex() << 32) | n.staffIndex();
            byStaff.computeIfAbsent(key, unused -> new ArrayList<>()).add(i);
        }
        List<RawStaffLineDetector.StaffLines> staffs = null;
        List<ScoreNoteEvent> result = notes;
        for (var lane : byStaff.values()) {
            if (lane.size() < 7) continue;
            lane.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
            for (int start = 0; start + 7 <= lane.size(); start++) {
                var first = result.get(lane.get(start));
                if (first.stemDirection() != 1 || first.beamCount() != 2) continue;
                var bar = measures.get(first.measureIndex());
                float span = (bar.right() - bar.left()) * width;
                float startX = bar.left() * width;
                float[] xs = new float[7], ys = new float[7];
                int beams = 0, upstems = 0;
                boolean eligible = true;
                for (int i = 0; i < xs.length && eligible; i++) {
                    var n = result.get(lane.get(start + i));
                    xs[i] = startX + span * n.positionInMeasure();
                    ys[i] = n.pageY() * height;
                    if (n.beamCount() == 2) beams++;
                    if (n.stemDirection() == 1) upstems++;
                    eligible = n.kind() == ScoreNoteEvent.Kind.PITCHED && n.visualSize() == ScoreNoteEvent.VisualSize.FULL
                            && n.augmentationDots() == 0 && n.beamCount() <= 2 && n.stemDirection() >= 0
                            && n.tupletDivisor() == 1 && !n.crossStaffBeam()
                            && (n.articulations() & NoteOrnament.GRACE) == 0;
                }
                if (!eligible || beams < 3 || upstems < 4 || xs[6] - xs[0] < 36
                        || Math.abs(ys[0] - ys[6]) < 7) continue;
                if (staffs == null) staffs = RawStaffLineDetector.detect(prepared, width, height);
                float gap = 0;
                for (var staff : staffs)
                    if (ys[0] >= staff.top() - staff.gap() * .3f && ys[0] <= staff.bottom() + staff.gap() * .5f) {
                        gap = staff.gap();
                        break;
                    }
                if (gap < 8 || gap > 42 || xs[6] - xs[0] < gap * 5 || xs[6] - xs[0] > gap * 12) continue;
                for (int i = 1; i < xs.length && eligible; i++) {
                    float advance = xs[i] - xs[i - 1];
                    eligible = advance >= gap * .8f && advance <= gap * 2.5f
                            && Math.abs(ys[i] - ys[i - 1]) <= gap * .74f;
                }
                if (!eligible || Math.abs(ys[0] - ys[6]) > gap * 2.1f) continue;
                var engraved = movingSeven(source, width, height, xs[3], ys[3], gap);
                var corrected = movingSeven(prepared, width, height, xs[3], ys[3], gap);
                if (engraved == null || corrected == null
                        || Math.abs(engraved.left - corrected.left) > gap * .18f
                        || Math.abs(engraved.top - corrected.top) > gap * .18f
                        || !BoundedTupletBeam.movingTwo(source, width, height, xs, ys, gap)
                        || !BoundedTupletBeam.movingTwo(prepared, width, height, xs, ys, gap)) continue;
                if (result == notes) result = new ArrayList<>(notes);
                for (int i = 0; i < xs.length; i++) {
                    int index = lane.get(start + i);
                    result.set(index, result.get(index).withBeamAndStem(2, 1, 0).withTupletRatio(7, 4));
                }
            }
        }
        return result;
    }

    private static RawNumeralComponents.Component movingSeven(
            byte[] gray, int width, int height, float x, float y, float gap) {
        int left = Math.round(x - gap * 1.42f), right = Math.round(x + gap * .88f);
        int top = Math.round(y + gap * .72f), bottom = Math.round(y + gap * 2.48f);
        if (left < 0 || right >= width || top < 0 || bottom >= height) return null;
        var crop = RawNumeralComponents.captureLongWindow(gray, width, height, left, top, right, bottom, 194);
        RawNumeralComponents.Component found = null;
        for (var glyph : crop.components()) {
            int w = glyph.right - glyph.left + 1, h = glyph.bottom - glyph.top + 1;
            if (glyph.left <= left || glyph.right >= right || glyph.top <= top || glyph.bottom >= bottom
                    || h < gap * .78f || h > gap * 1.34f || w < h * .48f || w > h * .87f
                    || Math.abs((glyph.left + glyph.right) * .5f - x) > gap * .62f
                    || !movingSevenShape(width, glyph)
                    || !TupletNumeralInk.hasGlyphContrast(gray, width, height,
                            glyph.left, glyph.top, glyph.right, glyph.bottom, gap)) continue;
            if (found != null) return null;
            found = glyph;
        }
        return found;
    }

    private static boolean movingSevenShape(int span, RawNumeralComponents.Component glyph) {
        int w = glyph.right - glyph.left + 1, h = glyph.bottom - glyph.top + 1;
        int[] left = new int[h], right = new int[h];
        java.util.Arrays.fill(left, w);
        java.util.Arrays.fill(right, -1);

        for (int i = 0; i < glyph.size(); i++) {
            int p = glyph.pixel(i);
            int x = p % span - glyph.left, y = p / span - glyph.top;
            left[y] = Math.min(left[y], x);
            right[y] = Math.max(right[y], x);
        }
        int caps = 0, upper = 0, upperRows = 0, lower = 0, lowerRows = 0;
        for (int y = 0; y < h; y++) {
            if (right[y] < left[y]) return false;
            int width = right[y] - left[y] + 1;
            if (y < h * .40f && width >= w * .65f) caps++;
            if (y >= h * .5f && width > w * .63f) return false;
            if (y >= h * .43f && y < h * .60f) {
                upper += left[y] + right[y];
                upperRows++;
            }
            if (y >= h * .75f) {
                lower += left[y] + right[y];
                lowerRows++;
            }
        }
        return caps >= h * .20f && upperRows > 0 && lowerRows > 0
                && upper / (float) upperRows - lower / (float) lowerRows >= w * .28f;
    }

    /**
     * Some repeated-note groups have shortened or faint stems near the beam starts.
     * A printed seven can resolve those local beam estimates only when both rails
     * terminate at the seven actual, equally spaced attacks.
     */
    private static void recoverRepeatedSeptuplets(List<ScoreNoteEvent> notes, int realCount,
            List<MeasureRegion> measures, byte[] gray, int width, int height) {
        var repeats = new java.util.HashMap<RepeatedPitch, List<Integer>>();
        for (int i = 0; i < Math.min(realCount, notes.size()); i++) {
            var n = notes.get(i);
            if (n.staffCount() != 2 || n.kind() != ScoreNoteEvent.Kind.PITCHED
                    || n.visualSize() != ScoreNoteEvent.VisualSize.FULL || n.tupletDivisor() != 1
                    || n.augmentationDots() != 0 || n.tiedFromPrevious() || n.crossStaffBeam()
                    || n.measureIndex() < 0 || n.measureIndex() >= measures.size()
                    || (n.articulations() & NoteOrnament.GRACE) != 0) continue;
            repeats.computeIfAbsent(new RepeatedPitch(n.measureIndex(), n.staffIndex(), n.staffStep()), key -> new ArrayList<>())
                    .add(i);
        }
        List<RawStaffLineDetector.StaffLines> printed = null;
        for (var attacks : repeats.values()) {
            if (attacks.size() < 7) continue;
            attacks.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
            for (int start = 0; start <= attacks.size() - 7; start++) {
                var group = attacks.subList(start, start + 7);
                var bar = measures.get(notes.get(group.get(0)).measureIndex());
                float[] xs = new float[7];
                float high = Float.POSITIVE_INFINITY, low = Float.NEGATIVE_INFINITY, centerY = 0;
                float smallest = Float.POSITIVE_INFINITY, largest = 0;
                int beamed = 0;
                boolean blocked = false;
                for (int i = 0; i < xs.length; i++) {
                    var n = notes.get(group.get(i));
                    xs[i] = (bar.left() + n.positionInMeasure() * (bar.right() - bar.left())) * width;
                    float y = n.pageY() * height;
                    high = Math.min(high, y);
                    low = Math.max(low, y);
                    centerY += y;
                    if (n.beamCount() >= 2) beamed++;
                    if (n.tupletDivisor() != 1) blocked = true;
                    if (i > 0) {
                        float distance = xs[i] - xs[i - 1];
                        smallest = Math.min(smallest, distance);
                        largest = Math.max(largest, distance);
                    }
                }
                if (blocked || beamed < 3 || smallest < 8 || largest > smallest * 1.3f
                        || low - high > smallest * .23f) continue;
                if (printed == null) printed = RawStaffLineDetector.detect(gray, width, height);
                float y = centerY / xs.length;
                float gap = 0;
                for (var staff : printed) {
                    if (y < staff.top() - staff.gap() * .28f || y > staff.bottom() + staff.gap() * .28f)
                        continue;
                    if (gap != 0) {
                        gap = 0;
                        break;
                    }
                    gap = staff.gap();
                }
                if (gap < 8 || smallest < gap * .85f || largest > gap * 2.1f) continue;
                var numeral = TupletNumeralSearch.findContrastedNumeral(gray, width, height, xs[0], xs[6], high, low, gap,
                        true, Float.NaN, Float.NaN, 7);
                if (numeral == null || Math.abs((numeral.left() + numeral.right() - xs[0] - xs[6]) * .5f)
                        > gap * .7f || TupletNumeralOwnership.insideOtherSystem(numeral, bar, measures, width, height)) continue;
                int beamSide = numeral.bottom() < high ? 1 : -1;
                if (!BoundedTupletBeam.repeatedTwo(gray, width, height, xs, y, gap, beamSide)) continue;
                for (int index : group)
                    notes.set(index, notes.get(index).withBeamAndStem(2, -beamSide).withTupletRatio(7, 4));
            }
        }
    }




    /**
     * A numeral on the side opposite the stems can align with the two central heads even
     * when a distant high head rises into its row. Require the complete engraved beam.
     */
    private static Glyph centeredSextupletSix(List<Onset> run, List<ScoreNoteEvent> notes,
            int virtualStart, ScoreNoteEvent first, MeasureRegion bar, List<MeasureRegion> measures,
            byte[] gray, int width, int height, float gap, float highestHead) {
        if (first.stemDirection() != -1 || gap < 6 || gap > 48) return null;
        float[] x = new float[6], y = new float[6];
        for (int i = 0; i < x.length; i++) {
            var onset = run.get(i);
            if (onset.indices().size() != 1 || onset.indices().get(0) >= virtualStart) return null;
            var head = notes.get(onset.indices().get(0));
            if (head.kind() != ScoreNoteEvent.Kind.PITCHED || head.stemDirection() != -1
                    || head.crossStaffBeam() || head.visualSize() != ScoreNoteEvent.VisualSize.FULL)
                return null;
            x[i] = (bar.left() + onset.position() * (bar.right() - bar.left())) * width;
            y[i] = head.pageY() * height;
        }
        float center = (x[2] + x[3]) * .5f, localHeight = (y[2] + y[3]) * .5f;
        if (localHeight - highestHead < gap * 1.2f) return null;
        int left = Math.round(center - gap * 1.10f), right = Math.round(center + gap * 1.10f);
        int top = Math.round(localHeight - gap * 2.7f), bottom = Math.round(localHeight - gap * .45f);
        if (left < 0 || right >= width || top < 0 || bottom >= height) return null;
        var components = RawNumeralComponents.captureLongWindow(gray, width, height, left, top, right, bottom, 164);
        Glyph match = null;
        for (var c : components.components()) {
            int w = c.right - c.left + 1, h = c.bottom - c.top + 1;
            if (c.left <= left || c.right >= right || c.top <= top || c.bottom >= bottom
                    || h < gap * .85f || h > gap * 1.6f || w < h * .52f || w > h * .95f
                    || c.bottom < highestHead - gap
                    || Math.abs((c.left + c.right) * .5f - center) > gap * .58f
                    || !TupletSixGlyph.closedCurlSix(gray, width, c.left, c.top, w, h)
                    || TupletNumeralNeighbors.joinedText(gray, width, height, c.left, c.top, c.right, c.bottom)
                    || !TupletNumeralInk.hasGlyphContrast(gray, width, height, c.left, c.top, c.right, c.bottom, gap))
                continue;
            var candidate = new Glyph(c.left, c.top, c.right, c.bottom);
            if (TupletNumeralOwnership.insideOtherSystem(candidate, bar, measures, width, height)
                    || TupletNumeralOwnership.numeralCrossedByShaft(candidate, gray, width, height, gap)
                    || !TupletNumeralOwnership.ownsNumeral(
                            candidate, first, notes, bar, gap, width, height)) continue;
            if (match != null) return null;
            match = candidate;
        }
        return match != null && CrossStaffSextuplets.sameStaffRails(gray, width, height, x, y, gap)
                ? match : null;
    }
    /** Six nominal slots are supported only by a complete staff clock and a separate final attack. */
    private static boolean rapidQuadrupletCloses(
            List<Onset> groups, List<ScoreNoteEvent> notes, int start, ScoreNoteEvent first,
            int virtualStart) {
        int last = start + 4;
        if (last >= groups.size() || groups.get(last).indices().size() != 1) return false;
        var terminal = notes.get(groups.get(last).indices().get(0));
        if (!sameVoice(first, terminal) || terminal.tupletDivisor() != 1
                || terminal.beamCount() != first.beamCount() - 1
                || terminal.augmentationDots() != 0) return false;
        if (last + 1 < groups.size() && notes.get(groups.get(last + 1).indices().get(0))
                .measureIndex() == first.measureIndex()) return false;
        double duration = staffClock(groups, notes, first, first.staffIndex(), virtualStart);
        double adjusted = duration + 2 * ScoreNoteTiming.writtenDurationBeats(first);
        return Double.isFinite(adjusted) && adjusted >= 1
                && Math.abs(adjusted - Math.rint(adjusted)) < .001;
    }

    /** A non-binary ratio needs both printed membership and an independent complete staff clock. */
    private static List<ScoreNoteEvent> boundedQuintuplets(
            List<ScoreNoteEvent> notes,
            List<Onset> groups,
            List<MeasureRegion> measures,
            byte[] gray,
            int width,
            int height,
            int virtualStart) {
        List<ScoreNoteEvent> result = new ArrayList<>(notes);
        for (int i = 0; i + 5 < groups.size(); i++) {
            Onset opening = groups.get(i);
            for (int index : opening.indices()) {
                ScoreNoteEvent first = result.get(index);
                if (first.staffCount() < 2
                        || first.crossStaffBeam()
                        || first.beamCount() != 2
                        || first.tupletDivisor() != 1
                        || first.augmentationDots() != 0
                        || first.measureIndex() < 0
                        || first.measureIndex() >= measures.size()) continue;
                List<Onset> run = new ArrayList<>();
                for (int j = 0; j < 5; j++) {
                    Onset onset = TripletOnsetOwnership.matching(groups.get(i + j), result, first);
                    if (onset == null
                            || !run.isEmpty()
                                    && onset.position() - run.get(run.size() - 1).position()
                                            < .012f) break;
                    run.add(onset);
                }
                if (run.size() != 5 || TripletOnsetOwnership.matching(groups.get(i + 5), result, first) == null) continue;
                double own = staffClock(groups, result, first, first.staffIndex(), virtualStart);
                double other = Double.NaN;
                for (int staff = 0; staff < first.staffCount(); staff++) {
                    if (staff == first.staffIndex()) continue;
                    double clock = staffClock(groups, result, first, staff, virtualStart);
                    if (Double.isFinite(clock) && Math.abs(clock - Math.rint(clock)) < .001) {
                        if (Double.isFinite(other) && Math.abs(other - clock) > .001) {
                            other = Double.NaN;
                            break;
                        }
                        other = clock;
                    }
                }
                double unit = ScoreNoteTiming.writtenDurationBeats(first);
                // Five-in-three is distinguishable from five-in-four only with a full other voice.
                if (!Double.isFinite(own)
                        || !Double.isFinite(other)
                        || other < 1
                        || other > 16
                        || Math.abs(own - other - unit * 2) > .001) continue;
                MeasureRegion bar = measures.get(first.measureIndex());
                float gap =
                        Math.max(4, (bar.bottom() - bar.top()) * height / (8 * first.staffCount()));
                float x1 = (bar.left() + opening.position() * (bar.right() - bar.left())) * width;
                float x2 =
                        (bar.left() + run.get(4).position() * (bar.right() - bar.left())) * width;
                float nextX =
                        (bar.left() + groups.get(i + 5).position() * (bar.right() - bar.left()))
                                * width;
                float top = Float.POSITIVE_INFINITY, bottom = Float.NEGATIVE_INFINITY;
                for (Onset onset : run) {
                    top = Math.min(top, onset.top() * height);
                    bottom = Math.max(bottom, onset.bottom() * height);
                }
                Glyph glyph =
                        TupletNumeralOwnership.findOwnedNumeral(
                                gray,
                                width,
                                height,
                                x1,
                                x2,
                                top,
                                bottom,
                                gap,
                                true,
                                Float.NaN,
                                Float.NaN,
                                5,
                                false,
                                false,
                                first,
                                result.subList(0, Math.min(virtualStart, result.size())),
                                bar,
                                measures);
                if (glyph == null
                        || TupletNumeralOwnership.insideOtherSystem(glyph, bar, measures, width, height)
                        || !BoundedTupletBeam.five(
                                gray,
                                width,
                                height,
                                x1,
                                x2,
                                nextX,
                                glyph.top(),
                                glyph.bottom(),
                                gap,
                                glyph.bottom() < top)) continue;
                for (Onset onset : run)
                    for (int member : onset.indices())
                        result.set(member, result.get(member).withTupletRatio(5, 3));
                break;
            }
        }
        return result;
    }

    private static int firstStaffOnset(
            List<Onset> groups, List<ScoreNoteEvent> notes, int measure, int staff, int staffCount) {
        int left = 0, right = groups.size();
        while (left < right) {
            int middle = (left + right) >>> 1;
            var sample = notes.get(groups.get(middle).indices().get(0));
            int order = Integer.compare(sample.measureIndex(), measure);
            if (order == 0) order = Integer.compare(sample.staffIndex(), staff);
            if (order == 0) order = Integer.compare(sample.staffCount(), staffCount);
            if (order < 0) left = middle + 1;
            else right = middle;
        }
        return left;
    }

    /** Chords count once. Parallel durations and sustained voices cannot prove the other clock. */
    private static double staffClock(
            List<Onset> groups,
            List<ScoreNoteEvent> notes,
            ScoreNoteEvent first,
            int staff,
            int virtualStart) {
        double total = 0;
        boolean seen = false;
        boolean explicitRests = false;
        for (int index = virtualStart; index < notes.size(); index++) {
            ScoreNoteEvent rest = notes.get(index);
            if (rest.measureIndex() == first.measureIndex()
                    && rest.staffIndex() == staff
                    && rest.staffCount() == first.staffCount()) {
                explicitRests = true;
                break;
            }
        }
        int start = firstStaffOnset(groups, notes, first.measureIndex(), staff, first.staffCount());
        for (int i = start; i < groups.size(); i++) {
            Onset onset = groups.get(i);
            ScoreNoteEvent sample = notes.get(onset.indices().get(0));
            if (sample.measureIndex() != first.measureIndex()
                    || sample.staffIndex() != staff
                    || sample.staffCount() != first.staffCount()) break;
            double duration = Double.NaN, before = 0, after = 0;
            for (int index : onset.indices()) {
                ScoreNoteEvent note = notes.get(index);
                if (note.crossStaffBeam()
                        || ScoreNoteTiming.hasIndependentSustain(note)
                        || (note.articulations() & NoteOrnament.GRACE) != 0) return Double.NaN;
                double value = ScoreNoteTiming.writtenDurationBeats(note);
                if (Double.isFinite(duration) && Math.abs(duration - value) > .001)
                    return Double.NaN;
                duration = value;
                before = Math.max(before, note.leadingRestBeats());
                after = Math.max(after, note.followingRestBeats());
            }
            // The virtual slots already include attached silence. Direct note-only calls
            // instead use the preceding/following rest metadata once per attack column.
            if (!explicitRests) total += (seen ? 0 : before) + after;
            total += duration;
            seen = true;
        }
        return seen ? total : Double.NaN;
    }

    /** Subdividing a tuplet slot changes its attack count, not its printed ratio. */
    private static List<ScoreNoteEvent> mixedBeamedTuplets(
            List<ScoreNoteEvent> notes,
            List<Onset> groups,
            List<MeasureRegion> measures,
            byte[] gray,
            int width,
            int height,
            int divisor,
            int virtualStart) {
        List<ScoreNoteEvent> result = new ArrayList<>(notes);
        for (int i = 0; i < groups.size(); i++) {
            ScoreNoteEvent first = result.get(groups.get(i).indices().get(0));
            if (first.measureIndex() < 0
                    || first.measureIndex() >= measures.size()
                    || first.beamCount() < 1
                    || first.beamCount() > 3
                    || first.tupletDivisor() != 1
                    || first.augmentationDots() != 0) continue;
            double unit = ScoreNoteTiming.writtenDurationBeats(first), total = 0;
            if (i + 1 < groups.size())
                for (int next : groups.get(i + 1).indices()) {
                    ScoreNoteEvent n = result.get(next);
                    double value = ScoreNoteTiming.writtenDurationBeats(n);
                    if (sameVoice(first, n)
                            && n.beamCount() > 0
                            && n.tupletDivisor() == 1
                            && n.augmentationDots() == 0
                            && Math.abs(value - unit * 2) < .001) {
                        unit = value;
                        break;
                    }
                }
            if (unit <= 0 || unit > .5) continue;
            MeasureRegion bar = measures.get(first.measureIndex());
            float gap = Math.max(4, (bar.bottom() - bar.top()) * height / (8 * first.staffCount()));
            List<Onset> run = new ArrayList<>();
            boolean subdivided = false, separated = false;
            for (int j = i; j < groups.size() && j < i + divisor * 2; j++) {
                Onset raw = groups.get(j);
                List<Integer> members = new ArrayList<>();
                float top = Float.POSITIVE_INFINITY, bottom = Float.NEGATIVE_INFINITY;
                double value = -1;
                for (int index : raw.indices()) {
                    ScoreNoteEvent n = result.get(index);
                    double duration = ScoreNoteTiming.writtenDurationBeats(n);
                    if (!sameVoice(first, n)
                            || n.tupletDivisor() != 1
                            || n.augmentationDots() != 0
                            || n.beamCount() < 1
                            || (n.articulations() & NoteOrnament.GRACE) != 0
                            || Math.abs(duration - unit) > .001
                                    && Math.abs(duration - unit * .5) > .001) continue;
                    if (value >= 0 && Math.abs(value - duration) > .001) continue;
                    value = duration;
                    members.add(index);
                    top = Math.min(top, n.pageY());
                    bottom = Math.max(bottom, n.pageY());
                }
                if (members.isEmpty()) break;
                Onset onset = new Onset(List.copyOf(members), raw.position(), top, bottom);
                if (!run.isEmpty()) {
                    Onset previous = run.get(run.size() - 1);
                    // Compression alone is not a beam break. Two independently outward
                    // beams with a clear interval still delimit different printed groups.
                    float previousX =
                            (bar.left() + previous.position() * (bar.right() - bar.left())) * width;
                    float nextX =
                            (bar.left() + onset.position() * (bar.right() - bar.left())) * width;
                    separated |=
                            SeparateBeamGroups.between(
                                    gray,
                                    width,
                                    height,
                                    previousX,
                                    previous.top() * height,
                                    nextX,
                                    onset.top() * height,
                                    gap);
                    if (onset.position() - previous.position() < .012f) break;
                }
                run.add(onset);
                total += value;
                subdivided |= value < unit - .001;
                if (total > unit * divisor + .001) break;
                if (!subdivided || run.size() <= divisor || Math.abs(total - unit * divisor) > .001)
                    continue;
                float x1 =
                        (bar.left() + run.get(0).position() * (bar.right() - bar.left())) * width;
                float x2 = (bar.left() + onset.position() * (bar.right() - bar.left())) * width;
                if (x2 - x1 < gap * 3 || x2 - x1 > gap * 26) break;
                float y1 = Float.POSITIVE_INFINITY, y2 = Float.NEGATIVE_INFINITY;
                for (Onset slot : run) {
                    y1 = Math.min(y1, slot.top() * height);
                    y2 = Math.max(y2, slot.bottom() * height);
                }
                Glyph numeral =
                        TupletNumeralOwnership.findOwnedNumeral(
                                gray,
                                width,
                                height,
                                x1,
                                x2,
                                y1,
                                y2,
                                gap,
                                true,
                                Float.NaN,
                                Float.NaN,
                                divisor,
                                true,
                                false,
                                first,
                                result.subList(0, Math.min(virtualStart, result.size())),
                                bar,
                                measures);
                if (numeral == null || TupletNumeralOwnership.insideOtherSystem(numeral, bar, measures, width, height))
                    break;
                // An explicit bracket can span separately beamed subdivisions. Otherwise,
                // two outward beam ends cannot be joined merely by a nearby finger numeral.
                if (separated
                        && !(TupletBracketEvidence.bracketArm(
                                        gray,
                                        width,
                                        height,
                                        Math.round(x1 - gap * .3f),
                                        numeral.left() - 2,
                                        numeral.top(),
                                        numeral.bottom(),
                                        gap)
                                && TupletBracketEvidence.bracketArm(
                                        gray,
                                        width,
                                        height,
                                        numeral.right() + 2,
                                        Math.round(x2 + gap * .3f),
                                        numeral.top(),
                                        numeral.bottom(),
                                        gap))) break;
                for (Onset slot : run)
                    for (int index : slot.indices()) {
                        ScoreNoteEvent n = result.get(index);
                        result.set(
                                index,
                                n.withTupletRatio(divisor, ScoreNoteEvent.defaultTupletNormalNotes(divisor)));
                    }
                break;
            }
        }
        return result;
    }

    /**
     * Between piano staves a single numeral belongs to the nearer staff. Explicit cross-staff beams
     * keep their existing grouping authority.
     */




    /** A cropped staff/shaft crossing cannot supply a separately printed numeral. */









    /** A repeated numeral must remain attached to all three sounding attack columns. */
    private static boolean joinedBeamOwnsNumeral(
            Glyph glyph,
            List<Onset> group,
            List<ScoreNoteEvent> groupNotes,
            ScoreNoteEvent first,
            List<ScoreNoteEvent> heads,
            MeasureRegion bar,
            byte[] gray,
            int width,
            int height,
            float firstX,
            float lastX,
            float gap,
            List<OwnedPrintedThree> proven) {
        if (group.size() != 3 || first.beamCount() < 1 || first.stemDirection() == 0) return false;
        if (JoinedTupletEvidence.joinedNumeralSharesCaption(gray, width, height,
                glyph.left(), glyph.top(), glyph.right(), glyph.bottom(), gap)) return false;
        List<ScoreNoteEvent> attacks = new ArrayList<>();
        for (Onset onset : group) {
            if (onset.indices().isEmpty()) return false;
            for (int index : onset.indices()) {
                if (index >= groupNotes.size()) return false;
                var n = groupNotes.get(index);
                if (!sameVoice(first, n)
                        || n.beamCount() != first.beamCount()
                        || n.stemDirection() != first.stemDirection()
                        || n.crossStaffBeam()
                        || (n.articulations() & NoteOrnament.GRACE) != 0) return false;
            }
            attacks.add(groupNotes.get(onset.indices().get(0)));
        }
        var middle = attacks.get(1);
        var last = attacks.get(2);
        float middleX =
                (bar.left() + middle.positionInMeasure() * (bar.right() - bar.left())) * width;
        if (!PrintedTupletBeamOwner.connectedHeads(
                        gray,
                        width,
                        height,
                        firstX,
                        first.pageY() * height,
                        middleX,
                        middle.pageY() * height,
                        gap,
                        first.stemDirection())
                || !PrintedTupletBeamOwner.connectedHeads(
                        gray,
                        width,
                        height,
                        middleX,
                        middle.pageY() * height,
                        lastX,
                        last.pageY() * height,
                        gap,
                        first.stemDirection())) return false;
        float distance =
                PrintedTupletBeamOwner.joinedDistance(
                        gray,
                        width,
                        height,
                        firstX,
                        first.pageY() * height,
                        lastX,
                        last.pageY() * height,
                        gap,
                        first.stemDirection(),
                        glyph.left(),
                        glyph.top(),
                        glyph.right(),
                        glyph.bottom());
        return Float.isFinite(distance)
                && !JoinedTupletEvidence.hasCompetingJoinedBeamOwner(
                        glyph, first, heads, bar, gray, width, height, gap, distance, proven);
    }

    /** A next-system numeral may sit outside its staff box but still own a physical beam. */
    static boolean otherSystemBeamOwns(
            Glyph glyph,
            ScoreNoteEvent first,
            List<ScoreNoteEvent> heads,
            MeasureRegion current,
            List<MeasureRegion> measures,
            byte[] gray,
            int width,
            int height,
            float gap,
            float ownDistance) {
        float numeralX = (glyph.left() + glyph.right()) * .5f;
        for (var a : heads) {
            if (a.measureIndex() == first.measureIndex()
                    || a.measureIndex() < 0
                    || a.measureIndex() >= measures.size()
                    || a.beamCount() < 1
                    || a.stemDirection() == 0
                    || a.crossStaffBeam()) continue;
            var region = measures.get(a.measureIndex());
            if (!(region.top() > current.bottom() || region.bottom() < current.top())) continue;
            float ax =
                    (region.left() + a.positionInMeasure() * (region.right() - region.left()))
                            * width;
            if (first.staffCount() == 1 && a.staffCount() == 1
                    && first.beamCount() == 2
                    && Math.abs((glyph.top() + glyph.bottom()) * .5f - first.pageY() * height)
                            > gap * 3.8f
                    && foreignNumeralEndpoint(gray, width, height, ax, a.pageY() * height,
                            a.stemDirection(), gap, glyph.left(), glyph.top(), glyph.right(),
                            glyph.bottom(), ownDistance)) return true;
            if (ax >= numeralX || numeralX - ax > gap * 26) continue;
            for (var b : heads) {
                if (b.measureIndex() != a.measureIndex()
                        || b.staffIndex() != a.staffIndex()
                        || b.staffCount() != a.staffCount()
                        || b.beamCount() != a.beamCount()
                        || b.stemDirection() != a.stemDirection()
                        || b.crossStaffBeam()) continue;
                float bx =
                        (region.left() + b.positionInMeasure() * (region.right() - region.left()))
                                * width;
                if (bx <= numeralX || bx - ax > gap * 26) continue;
                float other =
                        PrintedTupletBeamOwner.distance(
                                gray,
                                width,
                                height,
                                ax,
                                a.pageY() * height,
                                bx,
                                b.pageY() * height,
                                gap,
                                a.stemDirection(),
                                glyph.left(),
                                glyph.top(),
                                glyph.right(),
                                glyph.bottom());
                if (Float.isFinite(other) && other + gap * .1f < ownDistance) return true;
            }
        }
        return false;
    }

    /** A detached digit can be close to the preceding beam tip or the following notehead. */
    static boolean foreignNumeralEndpoint(byte[] gray, int width, int height, float x, float y,
            int stem, float gap, int left, int top, int right, int bottom, float ownDistance) {
        float numeralX = (left + right) * .5f;
        float numeralY = (top + bottom) * .5f;
        if (Math.abs(numeralX - x) > gap * .8f
                || Math.abs(numeralY - y) > gap * 5.4f) return false;
        var shafts = PrintedBeamShafts.at(
                gray, width, height, x, y, gap, new PrintedBeamShafts.Budget(30_000));
        if (shafts.size() != 1 || shafts.get(0).direction() != -stem) return false;
        var shaft = shafts.get(0);
        boolean beyondBeam = (numeralY - y) * shaft.direction() > 0;
        float ownerX = beyondBeam ? (shaft.left() + shaft.right()) * .5f : x;
        float distance = shaft.direction() > 0
                ? (beyondBeam ? top - shaft.endY() : y - bottom)
                : (beyondBeam ? shaft.endY() - bottom : top - y);
        return Math.abs(numeralX - ownerX) <= gap * .38f
                && distance >= gap * .16f
                && distance <= gap * (beyondBeam ? .95f : 1.25f)
                && distance + gap * .25f < ownDistance;
    }


    /** Complete printed numeral evidence overrides spurious head/beam predictions on that glyph. */
    static List<ScoreNoteEvent> withoutNumeralHeads(
            List<ScoreNoteEvent> notes,
            List<MeasureRegion> measures,
            byte[] gray,
            int width,
            int height) {
        return withoutNumeralHeads(notes, measures, gray, gray, width, height);
    }

    static List<ScoreNoteEvent> withoutNumeralHeads(
            List<ScoreNoteEvent> notes, List<MeasureRegion> measures, byte[] gray,
            byte[] source, int width, int height) {
        if (notes == null
                || notes.size() < 3
                || measures == null
                || gray == null
                || width < 1
                || height < 1
                || gray.length != width * height) return notes;
        var activeByStaff = new HashMap<MeasureStaff, List<ScoreNoteEvent>>();
        for (var note : notes)
            activeByStaff.computeIfAbsent(MeasureStaff.of(note), ignored -> new ArrayList<>()).add(note);
        List<ScoreNoteEvent> result = new ArrayList<>(notes);
        for (ScoreNoteEvent candidate : notes) {
            if (candidate.tiedFromPrevious()
                    || candidate.measureIndex() < 0
                    || candidate.measureIndex() >= measures.size()) continue;
            MeasureRegion region = measures.get(candidate.measureIndex());
            float gap =
                    Math.max(
                            4,
                            (region.bottom() - region.top())
                                    * height
                                    / (8 * candidate.staffCount()));
            var active = activeByStaff.get(MeasureStaff.of(candidate));
            List<ScoreNoteEvent> voice = new ArrayList<>();
            for (ScoreNoteEvent n : active)
                if (n != candidate
                        && !(Math.abs(n.positionInMeasure() - candidate.positionInMeasure())
                                        <= .018f
                                && Math.abs(n.pageY() - candidate.pageY()) * height <= gap * 2.3f))
                    voice.add(n);
            if (voice.size() < 2 || voice.size() == 2 && candidate.stemDirection() != 0) continue;
            List<Onset> groups = onsets(voice);
            float candidateX =
                    (region.left()
                                    + candidate.positionInMeasure()
                                            * (region.right() - region.left()))
                            * width;
            float candidateY = candidate.pageY() * height;
            if (candidate.staffCount() == 1 && candidate.stemDirection() == 0
                    && (candidate.unbeamedDurationBeats() < ScoreNoteEvent.DURATION_HALF
                            || candidate.unbeamedDurationBeats() == ScoreNoteEvent.DURATION_WHOLE)
                    && (candidate.staffStep() < 0 || candidate.staffStep() > 8)
                    && bracketDigitAlias(gray, width, height, candidateX, candidateY, gap)
                    && (source == gray || bracketDigitAlias(source, width, height, candidateX, candidateY, gap))) {
                result.remove(candidate);
                active.remove(candidate);
                continue;
            }
            if (candidate.stemDirection() == 0) {
                boolean printedNumeral = false;
                for (int i = 0; i + 1 < groups.size(); i++) {
                    Onset left = groups.get(i), right = groups.get(i + 1);
                    if (left.indices().size() != 1 || right.indices().size() != 1) continue;
                    ScoreNoteEvent a = voice.get(left.indices().get(0));
                    ScoreNoteEvent b = voice.get(right.indices().get(0));
                    float x1 =
                            (region.left()
                                            + a.positionInMeasure()
                                                    * (region.right() - region.left()))
                                    * width;
                    float x2 =
                            (region.left()
                                            + b.positionInMeasure()
                                                    * (region.right() - region.left()))
                                    * width;
                    float y1 = Math.min(a.pageY(), b.pageY()) * height;
                    float y2 = Math.max(a.pageY(), b.pageY()) * height;
                    if (x2 - x1 < gap * 2
                            || x2 - x1 > gap * 18
                            || candidateX <= x1
                            || candidateX >= x2
                            || candidateY >= y1 - gap && candidateY <= y2 + gap) continue;
                    // Pitched stem-direction fields are populated after this cleanup.
                    // The bracket side supplies a hypothesis; raw shafts must prove it.
                    int direction = candidateY < y1 ? 1 : -1;
                    if (a.stemDirection() != 0 && a.stemDirection() != direction
                            || b.stemDirection() != 0 && b.stemDirection() != direction) continue;
                    final ScoreNoteEvent ownedA = a.withStemDirection(direction);
                    final ScoreNoteEvent ownedB = b.withStemDirection(direction);
                    Glyph glyph =
                            TupletNumeralSearch.findContrastedNumeral(
                                    gray,
                                    width,
                                    height,
                                    x1,
                                    x2,
                                    y1,
                                    y2,
                                    gap,
                                    true,
                                    candidateX,
                                    candidateY,
                                    3,
                                    false,
                                    found ->
                                            TupletBracketEvidence.printedBracketOwnsPair(
                                                    found, ownedA, ownedB, voice, region, measures,
                                                    gray, width, height, x1, x2, gap));
                    if (glyph != null) {
                        printedNumeral = true;
                        break;
                    }
                }
                if (printedNumeral) {
                    active.remove(candidate);
                    result.remove(candidate);
                    continue;
                }
            }

            for (int i = 0; i + 2 < groups.size(); i++) {
                for (List<Onset> group :
                        TripletOnsetOwnership.triples(groups.get(i), groups.get(i + 1), groups.get(i + 2), voice, true)) {
                    Onset a = group.get(0), b = group.get(1), c = group.get(2);
                    float x1 =
                            (region.left() + a.position() * (region.right() - region.left()))
                                    * width;
                    float x3 =
                            (region.left() + c.position() * (region.right() - region.left()))
                                    * width;
                    float y1 = Math.min(a.top(), Math.min(b.top(), c.top())) * height;
                    float y2 = Math.max(a.bottom(), Math.max(b.bottom(), c.bottom())) * height;
                    if (x3 - x1 < gap * 2
                            || x3 - x1 > gap * 18
                            || candidateX < x1 - gap
                            || candidateX > x3 + gap
                            || candidateY >= y1 - gap && candidateY <= y2 + gap) continue;
                    if (findPrintedThree(
                                    gray,
                                    width,
                                    height,
                                    x1,
                                    x3,
                                    y1,
                                    y2,
                                    gap,
                                    true,
                                    candidateX,
                                    candidateY)
                            != null) {
                        active.remove(candidate);
                        result.remove(candidate);
                        break;
                    }
                }
                if (!active.contains(candidate)) break;
            }
        }
        return List.copyOf(result);
    }


    /** The literal that owns the three attacks cannot also name a finger. */
    static boolean ownsTripletFingeringBox(
            byte[] gray, int width, int height, ScorePageInterpretation score, int middle,
            double left, double top, double right, double bottom) {
        var notes = score.notes();
        if (middle < 1 || middle + 1 >= notes.size()) return false;
        var a = notes.get(middle - 1);
        var b = notes.get(middle);
        var c = notes.get(middle + 1);
        int stem = b.stemDirection(), beams = b.beamCount();
        if (!sameVoice(a,b) || !sameVoice(b,c) || stem == 0 || beams < 1
                || a.positionInMeasure() >= b.positionInMeasure()
                || b.positionInMeasure() >= c.positionInMeasure()
                || !sameBeamedTriplet(a, stem, beams) || !sameBeamedTriplet(b, stem, beams)
                || !sameBeamedTriplet(c, stem, beams)) return false;
        var bar = score.measures().get(b.measureIndex());
        float gap = (bar.bottom() - bar.top()) * height / (8 * b.staffCount());
        float x1 = (bar.left() + a.positionInMeasure() * (bar.right() - bar.left())) * width;
        float x3 = (bar.left() + c.positionInMeasure() * (bar.right() - bar.left())) * width;
        float y1 = a.pageY() * height, y2 = b.pageY() * height, y3 = c.pageY() * height;
        if (gap < 5 || gap > 32 || x3 - x1 < gap * 2 || x3 - x1 > gap * 16
                || Math.abs((left + right) / 2 - (x1 + x3) / 2) > gap * 1.25f
                || stem * ((top + bottom) / 2 - y2) >= 0) return false;
        var glyph = TupletNumeralOwnership.findOwnedNumeral(gray, width, height, x1, x3,
                Math.min(y1, Math.min(y2,y3)), Math.max(y1, Math.max(y2,y3)), gap, true,
                Float.NaN, Float.NaN, 3, true, beams >= 2, a, notes, bar, score.measures());
        return glyph != null && glyph.left() >= left - 1 && glyph.right() <= right + 1
                && glyph.top() >= top - 1 && glyph.bottom() <= bottom + 1
                && TupletNumeralOwnership.beamOwnsNumeral(glyph, a, notes, bar, gray, width, height, x1, x3, gap);
    }

    private static boolean sameBeamedTriplet(ScoreNoteEvent n, int stem, int beams) {
        return n.kind() == ScoreNoteEvent.Kind.PITCHED && n.stemDirection() == stem
                && n.beamCount() == beams && n.tupletDivisor() == 3 && n.tupletNormalNotes() == 2
                && !n.crossStaffBeam() && (n.articulations() & NoteOrnament.GRACE) == 0;
    }

    /** Reject staff-line and stem ink misread as a numeral attached to an upstem. */
    private static boolean staffAndShaftAlias(
            Glyph glyph, ScoreNoteEvent middle, byte[] ink, int width, int height, float x, float gap) {
        float y = middle.pageY() * height;
        float touch = y - 1.5f * gap;
        if (middle.stemDirection() != 1 || middle.beamCount() != 2
                || Math.abs(glyph.bottom() - touch) > .35f * gap) return false;
        var shafts = PrintedBeamShafts.at(ink, width, height, x, y, gap,
                new PrintedBeamShafts.Budget(100_000));
        if (shafts.size() != 1) return false;
        var shaft = shafts.get(0);
        if (shaft.direction() != -1 || shaft.endY() >= glyph.top() || shaft.startY() <= glyph.bottom()
                || shaft.left() < glyph.left() + .40f * gap || shaft.right() > glyph.right()) return false;
        int paperRight = shaft.left() - Math.max(1, Math.round(.12f * gap));
        for (int row = glyph.top(); row <= glyph.top() + Math.round(.40f * gap); row++) {
            if (!HarmonicDiamondRaster.horizontalRule(ink, width, height, row, x, gap)
                    || !HarmonicDiamondRaster.horizontalRule(ink, width, height,
                            row + Math.round(gap), x, gap)) continue;
            int from = row + Math.round(.23f * gap), to = row + Math.round(.36f * gap);
            if (to >= glyph.bottom()) continue;
            boolean paper = true;
            for (int yy = from; yy <= to && paper; yy++)
                for (int xx = glyph.left(); xx < paperRight; xx++)
                    if ((ink[yy * width + xx] & 255) <= 165) {
                        paper = false;
                        break;
                    }
            if (paper) return true;
        }
        return false;
    }

    record Glyph(int left, int top, int right, int bottom) {}

    private static Glyph findPrintedThree(
            byte[] gray,
            int width,
            int height,
            float firstX,
            float lastX,
            float firstY,
            float lastY,
            float gap,
            boolean shortNotes,
            float headX,
            float headY) {
        return TupletNumeralSearch.findContrastedNumeral(
                gray,
                width,
                height,
                firstX,
                lastX,
                firstY,
                lastY,
                gap,
                shortNotes,
                headX,
                headY,
                3);
    }







    static Glyph findPrintedNumeral(
            byte[] gray,
            int width,
            int height,
            float firstX,
            float lastX,
            float firstY,
            float lastY,
            float gap,
            boolean shortNotes,
            float headX,
            float headY,
            int number) {
        return findPrintedNumeral(
                gray,
                width,
                height,
                firstX,
                lastX,
                firstY,
                lastY,
                gap,
                shortNotes,
                headX,
                headY,
                number,
                false);
    }

    static Glyph findPrintedNumeral(
            byte[] gray,
            int width,
            int height,
            float firstX,
            float lastX,
            float firstY,
            float lastY,
            float gap,
            boolean shortNotes,
            float headX,
            float headY,
            int number,
            boolean boundedSecondary) {
        return findPrintedNumeral(
                gray,
                width,
                height,
                firstX,
                lastX,
                firstY,
                lastY,
                gap,
                shortNotes,
                headX,
                headY,
                number,
                boundedSecondary,
                glyph -> true);
    }

    static Glyph findPrintedNumeral(
            byte[] gray,
            int width,
            int height,
            float firstX,
            float lastX,
            float firstY,
            float lastY,
            float gap,
            boolean shortNotes,
            float headX,
            float headY,
            int number,
            boolean boundedSecondary,
            java.util.function.Predicate<Glyph> ownership) {
        return findPrintedNumeral(
                gray,
                width,
                height,
                firstX,
                lastX,
                firstY,
                lastY,
                gap,
                shortNotes,
                headX,
                headY,
                number,
                boundedSecondary,
                ownership,
                8,
                glyph -> false);
    }

    static Glyph findPrintedNumeral(
            byte[] gray,
            int width,
            int height,
            float firstX,
            float lastX,
            float firstY,
            float lastY,
            float gap,
            boolean shortNotes,
            float headX,
            float headY,
            int number,
            boolean boundedSecondary,
            java.util.function.Predicate<Glyph> ownership,
            float searchGaps,
            java.util.function.Predicate<Glyph> extendedOwnership) {
        return findPrintedNumeral(gray, width, height, firstX, lastX, firstY, lastY, gap,
                shortNotes, headX, headY, number, boundedSecondary, ownership, searchGaps, extendedOwnership, null);
    }

    static Glyph findPrintedNumeral(
            byte[] gray,
            int width,
            int height,
            float firstX,
            float lastX,
            float firstY,
            float lastY,
            float gap,
            boolean shortNotes,
            float headX,
            float headY,
            int number,
            boolean boundedSecondary,
            java.util.function.Predicate<Glyph> ownership,
            float searchGaps,
            java.util.function.Predicate<Glyph> extendedOwnership, boolean[] fourCandidate) {
        float centerX = (firstX + lastX) * .5f;
        // Numerals align with the beam/stems, which can sit to one side of the
        // oval centres. Include that offset without clipping an italic 3.
        float searchWidth = gap * (number == 2 ? 3.35f : 2.1f);
        int left = Math.max(0, Math.round(centerX - searchWidth));
        int right = Math.min(width - 1, Math.round(centerX + searchWidth));
        int normalTop = Math.max(0, Math.round(firstY - gap * 7));
        int top = Math.max(0, Math.round(firstY - gap * searchGaps));
        int normalBottom = Math.min(height - 1, Math.round(lastY + gap * 7));
        int bottom = Math.min(height - 1, Math.round(lastY + gap * searchGaps));
        int localWidth = right - left + 1, localHeight = bottom - top + 1;
        if (localWidth < 3 || localHeight < 3) return null;
        int firstOrigin = firstNumeralInk(gray, width, left, top, bottom, localWidth);
        if (firstOrigin < 0) return null;
        int cells = localWidth * localHeight;
        int rasterStart = top * width + left;

        boolean usesComponentShape = number != 2 && number != 4 && number != 5
                && number != 6 && number != 7;
        float maximumHeight = gap * 2.3f, maximumWidth = maximumHeight * .95f;
        // A component admitted by the size checks must fit inside this many pixels.
        // Use one count bound instead of testing its changing box at every pixel.
        int shapeLimit = maximumHeight >= (1 << 24) ? cells
                : (int) Math.min(cells,
                (long) Math.min(localHeight, (int) maximumHeight)
                        * Math.min(localWidth, (int) maximumWidth));
        boolean rescueBracket = number == 3 && shortNotes;
        float upperNumeralLimit = firstY - gap, lowerNumeralLimit = lastY + gap;
        var flood = new NumeralRuns(gray, rasterStart, width, localWidth, localHeight, firstOrigin);
        int firstSeedRow = firstOrigin / localWidth;
        int firstSeedColumn = firstOrigin - firstSeedRow * localWidth;
        int lowerGuard = Math.max(top, Math.min(bottom, (int) Math.floor(lowerNumeralLimit))) - top;
        for (int seedY = firstSeedRow; seedY < localHeight; seedY++) {
            if (seedY < lowerGuard && top + seedY >= upperNumeralLimit) {
                // This middle band cannot own a numeral. Flood its last row so an
                // attached stroke cannot be rediscovered as a detached lower glyph.
                seedY = lowerGuard;
            }
            for (int seedX = seedY == firstSeedRow ? firstSeedColumn : 0;
                    seedX < localWidth; seedX++) {
                seedX = flood.ink.next(seedY, seedX, localWidth - 1);
                if (seedX < 0) break;
                flood.collect(seedX, seedY, usesComponentShape ? shapeLimit : 0);
                int count = flood.count, minX = flood.minX, maxX = flood.maxX, maxY = flood.maxY;
                int[] component = flood.component;
                minX += left;
                maxX += left;
                int minY = top + seedY;
                maxY += top;
                if (rescueBracket && minX <= left && maxX >= right && minY < upperNumeralLimit) {
                    Glyph joined =
                            TupletBracketEvidence.bracketedCurveThree(
                                    gray, width, height, left, right, minY, firstX, lastX, firstY, gap,
                                    ownership);
                    if (joined != null
                            && (!Float.isFinite(headX)
                                    || headX >= joined.left() - gap * .1f
                                            && headX <= joined.right() + gap * .1f
                                            && headY >= joined.top() - gap * .1f
                                            && headY <= joined.bottom() + gap * .1f)) return joined;
                }
                // A complete bracket can place a numeral closer to the highest head.
                boolean bracketNearHead = number == 3 && maxY >= upperNumeralLimit
                        && maxY < firstY - gap * .7f;
                int gw = maxX - minX + 1, gh = maxY - minY + 1;
                if (minX <= left
                        || maxX >= right
                        || minY <= top
                        || maxY >= bottom
                        || gh < gap * .7f
                        || gh > maximumHeight
                        || gw < gh * .30f
                        || gw > gh * .95f
                        || count < gw * gh * .15f
                        || count > gw * gh * .70f
                        || !(maxY < upperNumeralLimit || minY > lowerNumeralLimit || bracketNearHead)) continue;
                if (Float.isFinite(headX)
                        && (headX < minX - gap * .1f
                                || headX > maxX + gap * .1f
                                || headY < minY - gap * .1f
                                || headY > maxY + gap * .1f)) continue;
                // Three and four use identical windows, connectivity, size and head bounds.
                // A complete three scan with no such component also rules out a raw four.
                if (fourCandidate != null) fourCandidate[0] = true;
                if (!(number == 2
                        ? TupletNumeralShapes.looksLikeTwo(gray, width, count, minX, maxX, minY, maxY)
                        : number == 4
                                ? TupletNumeralShapes.looksLikeFingerFour(gray, width, count, minX, maxX, minY, maxY)
                                : number == 7
                                        ? TupletNumeralShapes.looksLikeSeven(gray, width, minX, minY, gw, gh)
                                        : number == 5
                                                ? TupletNumeralShapes.looksLikeFive(gray, width, minX, minY, gw, gh)
                                                : number == 6
                                                        ? TupletSixGlyph.matches(
                                                                gray, width, minX, minY, gw, gh)
                                                        : TupletNumeralShapes.looksLikeComponentThree(
                                                                component,
                                                                count,
                                                                localWidth,
                                                                left,
                                                                top,
                                                                minX,
                                                                minY,
                                                                gw,
                                                                gh))) continue;
                if (TupletNumeralNeighbors.joinedText(gray, width, height, minX, minY, maxX, maxY))
                    continue;
                // Quarter-note tuplets need the two bracket arms. For beamed/flagged short notes,
                // publishers routinely print only the numeral, so its shape/group alignment suffices.
                boolean bracket =
                        TupletBracketEvidence.bracketArm(
                                        gray,
                                        width,
                                        height,
                                        Math.round(firstX - gap * .3f),
                                        minX - 2,
                                        minY,
                                        maxY,
                                        gap)
                                && TupletBracketEvidence.bracketArm(
                                        gray,
                                        width,
                                        height,
                                        maxX + 2,
                                        Math.round(lastX + gap * .3f),
                                        minY,
                                        maxY,
                                        gap);
                // An unbracketed two-bowl shape inside five actual staff rules can be
                // a rest, not a numeral below an elevated beamed melody. Explicit
                // brackets still prove in-staff tuplets; isolated beam rules do not.
                if (number == 3
                        && !boundedSecondary
                        && !bracket
                        && TupletNumeralSearch.insideFiveLineStaff(gray, width, height, minX, minY, maxX, maxY, gap))
                    continue;
                if ((minY <= normalTop || maxY >= normalBottom)
                        && !bracket
                        && !extendedOwnership.test(new Glyph(minX, minY, maxX, maxY))) continue;
                if (bracketNearHead && !bracket) continue;
                if (shortNotes || bracket) {
                    Glyph glyph = new Glyph(minX, minY, maxX, maxY);
                    if (ownership.test(glyph)) return glyph;
                }
            }
        }
        return null;
    }

    private static final class NumeralRuns {
        private final int width, height, cells;
        private final NumeralInk ink;
        private int[] starts, ends, component;
        private int pending, count, minX, maxX, maxY;

        NumeralRuns(byte[] gray, int rasterStart, int stride, int width, int height, int first) {
            this.width = width;
            this.height = height;
            cells = width * height;
            ink = new NumeralInk(gray, stride, rasterStart % stride, rasterStart / stride, width, height, first);
            starts = new int[Math.min(64, cells)];
            ends = new int[starts.length];
        }

        void collect(int x, int y, int shapeLimit) {
            count = 0;
            minX = maxX = x;
            maxY = y;
            boolean keepShape = shapeLimit > 0 && y > 0;
            push(x, y);
            while (pending > 0) {
                int start = starts[--pending], end = ends[pending];
                int row = start / width, base = row * width;
                int left = start - base, right = end - base;
                minX = Math.min(minX, left);
                maxX = Math.max(maxX, right);
                maxY = Math.max(maxY, row);
                int size = end - start + 1;
                keepShape &= left > 0 && right < width - 1 && row < height - 1;
                if (keepShape && count + size <= shapeLimit) {
                    if (component == null) component = new int[Math.min(128, shapeLimit)];
                    while (count + size > component.length)
                        component = growNumeralScratch(component, shapeLimit);
                    for (int i = 0; i < size; i++) component[count + i] = start + i;
                }
                count += size;
                int from = Math.max(0, left - 1), to = Math.min(width - 1, right + 1);
                if (row > 0) visit(from, to, row - 1);
                if (row + 1 < height) visit(from, to, row + 1);
            }
        }

        private void visit(int from, int to, int row) {
            int x = from;
            while ((x = ink.next(row, x, to)) >= 0) x = push(x, row) + 1;
        }

        private int push(int x, int row) {
            long run = ink.claim(row, x);
            int right = (int) (run >>> Integer.SIZE);
            if (pending == starts.length) {
                starts = growNumeralScratch(starts, cells);
                ends = growNumeralScratch(ends, cells);
            }
            starts[pending] = (int) run;
            ends[pending++] = row * width + right;
            return right;
        }
    }

    /** Unclaimed ink for one numeral crop. Each row has its own packed words. */
    private static final class NumeralInk {
        private final long[] rows;
        private final int width, stride;

        NumeralInk(byte[] gray, int pageWidth, int left, int top, int width, int height,
                int firstOrigin) {
            this.width = width;
            stride = (width - 1) / Long.SIZE + 1;
            rows = new long[stride * height];
            // The rows before the first origin contain no ink.
            for (int y = firstOrigin / width; y < height; y++)
                PackedGrayInk.fill(gray, (top + y) * pageWidth + left, width,
                        NUMERAL_INK_LIMIT + 1, rows, y * stride);
        }

        int next(int row, int from, int to) {
            if (from > to) return -1;
            int base = row * stride, last = to >>> 6;
            for (int block = from >>> 6; block <= last; block++) {
                long bits = rows[base + block];
                if (block == (from >>> 6)) bits &= -1L << from;
                if (block == last) bits &= -1L >>> (63 - (to & 63));
                if (bits != 0) return (block << 6) + Long.numberOfTrailingZeros(bits);
            }
            return -1;
        }

        long claim(int row, int x) {
            int base = row * stride, block = x >>> 6;
            int low = block, high = block;
            long clear = ~rows[base + low] & (-1L >>> (63 - (x & 63)));
            while (clear == 0 && low > 0) clear = ~rows[base + --low];
            int first = (low << 6) + 64 - Long.numberOfLeadingZeros(clear);
            clear = ~rows[base + high] & (-1L << x);
            while (clear == 0 && high + 1 < stride) clear = ~rows[base + ++high];
            int last = (high << 6) + Long.numberOfTrailingZeros(clear) - 1;
            low = first >>> 6;
            high = last >>> 6;
            long leftMask = -1L << first, rightMask = -1L >>> (63 - (last & 63));
            if (low == high) rows[base + low] &= ~(leftMask & rightMask);
            else {
                rows[base + low] &= ~leftMask;
                java.util.Arrays.fill(rows, base + low + 1, base + high, 0L);
                rows[base + high] &= ~rightMask;
            }
            return ((long) last << Integer.SIZE) | (row * width + first);
        }
    }

    static final int NUMERAL_INK_LIMIT = 165;
    private static final java.lang.invoke.VarHandle NUMERAL_WORDS =
            java.lang.invoke.MethodHandles.byteArrayViewVarHandle(
                    long[].class, java.nio.ByteOrder.nativeOrder());
    private static final long NUMERAL_BYTE_HIGH_BITS = 0x8080808080808080L;
    private static final long NUMERAL_BRIGHT_LOW_BITS =
            0x0101010101010101L * (NUMERAL_INK_LIMIT + 1 - 128);

    private static int firstNumeralInk(byte[] gray, int width, int left,
            int top, int bottom, int localWidth) {
        for (int y = top, origin = 0, start = top * width + left; y <= bottom;
                y++, origin += localWidth, start += width) {
            int ink = nextNumeralInk(gray, start, start + localWidth);
            if (ink >= 0) return origin + ink - start;
        }
        return -1;
    }

    private static int nextNumeralInk(byte[] gray, int at, int end) {
        int wordEnd = end - Long.BYTES;
        for (; at <= wordEnd; at += Long.BYTES) {
            long word = (long) NUMERAL_WORDS.get(gray, at);
            // The high bits prevent a borrow from crossing byte boundaries.
            long bright = ((word | NUMERAL_BYTE_HIGH_BITS) - NUMERAL_BRIGHT_LOW_BITS)
                    & word & NUMERAL_BYTE_HIGH_BITS;
            if (bright == NUMERAL_BYTE_HIGH_BITS) continue;
            for (int i = at; i < at + Long.BYTES; i++)
                if ((gray[i] & 255) <= NUMERAL_INK_LIMIT) return i;
        }
        for (; at < end; at++)
            if ((gray[at] & 255) <= NUMERAL_INK_LIMIT) return at;
        return -1;
    }

    private static int[] growNumeralScratch(int[] buffer, int limit) {
        return java.util.Arrays.copyOf(buffer, buffer.length + Math.min(buffer.length, limit - buffer.length));
    }





    /** Opposite-side digits follow individual heads even when a curved staff crosses the beam. */
    static boolean openingFingerParenthesis(byte[] gray, int width, int height,
            int digitLeft, int digitTop, int digitBottom, float gap) {
        int left = digitLeft - Math.round(gap * .68f);
        int top = digitTop - Math.round(gap * .45f);
        int bottom = digitBottom + Math.round(gap * .45f);
        if (left < 0 || top < 0 || bottom >= height || digitLeft >= width) return false;
        var ink = RawNumeralComponents.capture(
                gray, width, height, left, top, digitLeft - 1, bottom, 165, () -> {}, () -> {});
        for (var curve : ink.components()) {
            int w = curve.right - curve.left + 1, h = curve.bottom - curve.top + 1;
            if (curve.left <= left || curve.right >= digitLeft - 1
                    || w < gap * .20f || w > gap * .55f
                    || h < gap * 1.2f || h > gap * 1.9f
                    || digitLeft - curve.right > gap * .23f
                    || curve.top >= digitTop - 1 || curve.bottom <= digitBottom + 1
                    || curve.size() > h * gap * .22f) continue;
            float[] centers = new float[3];
            int[] counts = new int[3];
            for (int i = 0; i < curve.size(); i++) {
                int pixel = curve.pixel(i);
                int band = Math.min(2, (pixel / width - curve.top) * 3 / h);
                centers[band] += pixel % width - curve.left;
                counts[band]++;
            }
            if (counts[0] == 0 || counts[1] == 0 || counts[2] == 0) continue;
            float first = centers[0] / counts[0], middle = centers[1] / counts[1];
            float last = centers[2] / counts[2];
            if ((first + last) * .5f - middle >= gap * .09f
                    && Math.abs(first - last) < gap * .32f) return true;
        }
        return false;
    }

    /** A head-aligned fingering must not shorten a proved four-note double beam. */
    private static boolean fingersBesideClosedDoubleBeam(byte[] gray, int width, int height,
            MeasureRegion region, float gap, Glyph digit, List<Onset> groups,
            List<ScoreNoteEvent> notes, int start, int virtualStart) {
        float headY = groups.get(start + 1).top() * height;
        boolean above = headY - digit.bottom() >= 1.2f * gap
                && headY - digit.top() <= 3.1f * gap;
        boolean below = digit.top() - headY >= 3.2f * gap
                && digit.bottom() - headY <= 7.6f * gap
                && clippedOpeningFingerParenthesis(gray, width, height, gap, digit);
        if (!above && !below) return false;

        int begin = above ? start + 1 : start;
        if (begin == 0 || begin + 3 >= groups.size()) return false;
        float floor = region.bottom() * height - 2.1f * gap;
        var staff = StaffPitchTrack.forPrintedSlurs(gray, width, height, floor - 4 * gap, floor, gap);
        if (staff == null) return false;
        var budget = new PrintedBeamShafts.Budget(45_000);
        PrintedBeamShafts.Shaft previous = null;
        int measure = notes.get(groups.get(start).indices().get(0)).measureIndex();
        for (int i = begin - 1; i < begin + 4; i++) {
            var onset = groups.get(i);
            if (onset.indices().size() != 1 || onset.indices().get(0) >= virtualStart) return false;
            var note = notes.get(onset.indices().get(0));
            if (note.measureIndex() != measure || note.stemDirection() != -1
                    || !ClosedMonophonicSixteenths.regularQuartetHead(note)
                    || note.augmentationDots() != 0 || note.tupletDivisor() != 1) return false;
            float x = (region.left() + (region.right() - region.left()) * onset.position()) * width;
            var shafts = PrintedBeamShafts.at(gray, width, height, x, note.pageY() * height, gap, budget);
            if (shafts.size() != 1 || shafts.get(0).direction() != 1) return false;
            var shaft = shafts.get(0);
            if (previous != null) {
                boolean agrees = i == begin
                        ? WrappedEighthTriplets.cutBetweenRecoveredGroups(
                                gray, width, height, region, previous, shaft, gap)
                        : WrappedEighthTriplets.matchesExactlyTwoBeamRails(
                                gray, width, height, previous, shaft, gap, staff);
                if (!agrees) return false;
            }
            previous = shaft;
        }
        return !budget.refused();
    }

    /** A lower opening parenthesis can touch the staff rule above the numeral. */
    private static boolean clippedOpeningFingerParenthesis(
            byte[] gray, int width, int height, float gap, Glyph digit) {
        int left = digit.left() - Math.round(gap * 1.06f), right = digit.left() - 2;
        int first = digit.top() - Math.round(gap * .72f);
        int bottom = digit.bottom() + Math.round(gap * .5f);
        if (left < 0 || first < 0 || bottom >= height || right >= width) return false;
        int rule = -1;
        for (int y = first; y <= digit.top() - Math.round(gap * .18f); y++) {
            int dark = 0;
            for (int x = left; x <= right; x++) if ((gray[y * width + x] & 255) < 139) dark++;
            if (dark >= .85f * (right - left + 1)) rule = y;
        }
        if (rule < 0) return false;
        var ink = RawNumeralComponents.capture(
                gray, width, height, left, rule + 1, right, bottom, 155, () -> {}, () -> {});
        for (var part : ink.components()) {
            float h = part.bottom - part.top + 1, w = part.right - part.left + 1;
            if (part.top > rule + 2 || part.left <= left || part.right >= right
                    || part.bottom < digit.bottom() - .34f * gap || part.bottom >= bottom
                    || h < .97f * gap || h > 1.95f * gap || w < .23f * gap || w > .70f * gap
                    || part.size() > .24f * h * gap) continue;
            float[] centers = new float[3];
            int[] count = new int[3];
            for (int i = 0; i < part.size(); i++) {
                int pixel = part.pixel(i);
                int band = Math.min(2, (int) ((pixel / width - part.top) * 3 / h));
                centers[band] += pixel % width;
                count[band]++;
            }
            if (count[0] == 0 || count[1] == 0 || count[2] == 0) continue;
            float upper = centers[0] / count[0], center = centers[1] / count[1], lower = centers[2] / count[2];
            if (upper - center >= .12f * gap && lower >= center - .04f * gap) return true;
        }
        return false;
    }

    private static boolean pairedStaffJoinedFingering(
            byte[] gray, int width, int height, float gap, Glyph digit, List<MeasureRegion> measures, int measure) {
        if (gap < 8 || gap > 24 || measure <= 0
                || !staffJoinedFingeringParenthesis(gray, width, height, gap, digit, true)) return false;
        var now = measures.get(measure);
        var previous = measures.get(measure - 1);
        float boundary = previous.right() * width;
        if (Math.abs((previous.bottom() - now.bottom()) * height) > gap * .35f
                || Math.abs(now.left() * width - boundary) > gap * 1.55f) return false;
        int left = Math.max((int) Math.ceil(previous.left() * width), Math.round(boundary - gap * 11));
        int right = Math.round(boundary - gap * .75f);
        int top = digit.top() - Math.round(gap * .2f);
        int bottom = digit.bottom() + Math.round(gap * .2f);
        if (left < 0 || right >= width || top < 0 || bottom >= height
                || left >= right || (long) (right-left+1)*(bottom-top+1) > 16_384) return false;
        var window = RawNumeralComponents.capture(
                gray, width, height, left, top, right, bottom, 139, () -> {}, () -> {});
        int matched = 0;
        for (var glyph : window.components()) {
            int glyphHeight = glyph.bottom - glyph.top + 1;
            if (glyph.left <= left || glyph.right >= right || glyph.top <= top || glyph.bottom >= bottom
                    || glyphHeight < gap * .85f || glyphHeight > gap * 1.42f
                    || Math.abs(glyph.top - digit.top()) > gap * .20f
                    || !repeatFingeringDigit(gray, width, gap, digit, glyph)) continue;
            if (staffJoinedFingeringParenthesis(gray, width, height, gap,
                    new Glyph(glyph.left, glyph.top, glyph.right, glyph.bottom), false)) matched++;
        }
        return matched == 1;
    }

    private static boolean repeatFingeringDigit(byte[] gray, int width, float gap,
            Glyph close, RawNumeralComponents.Component open) {
        if (Math.abs((close.right() - close.left()) - (open.right - open.left)) > gap * .20f
                || Math.abs((close.bottom() - close.top()) - (open.bottom - open.top)) > gap * .16f) return false;
        int shift = Math.round((close.left() + close.right() - open.left - open.right) * .5f);
        int yShift = close.top() - open.top;
        int left = Math.min(open.left, close.left() - shift);
        int right = Math.max(open.right, close.right() - shift);
        int bottom = Math.max(open.bottom, close.bottom() - yShift);
        for (int offset = -1; offset <= 1; offset++) {
            int same = 0, union = 0;
            for (int y = open.top; y <= bottom; y++) for (int x = left; x <= right; x++) {
                boolean a = x >= open.left && x <= open.right && y <= open.bottom
                        && (gray[y * width + x] & 255) < 139;
                int xx = x + shift + offset, yy = y + yShift;
                boolean b = xx >= close.left() && xx <= close.right() && yy <= close.bottom()
                        && (gray[yy * width + xx] & 255) < 139;
                if (a || b) union++;
                if (a && b) same++;
            }
            if (union > 0 && same >= union * .80f) return true;
        }
        return false;
    }

    /** Follow the visible remainder of a parenthesis below the independently visible staff rule. */
    private static boolean staffJoinedFingeringParenthesis(
            byte[] gray, int width, int height, float gap, Glyph digit, boolean closing) {
        return staffJoinedFingeringParenthesis(gray, width, height, gap, digit, closing, 139);
    }

    private static boolean staffJoinedFingeringParenthesis(
            byte[] gray, int width, int height, float gap, Glyph digit, boolean closing, int threshold) {
        int edge = closing ? digit.right() : digit.left();
        int reach = Math.round(gap * 1.02f);
        int left = closing ? edge + 1 : edge - reach;
        int right = closing ? edge + reach : edge - 1;
        int ruleStart = digit.top() - Math.round(gap * .72f),
                ruleEnd = digit.top() - Math.round(gap * .17f);
        int bottom = digit.bottom() + Math.round(gap * .72f);
        int shaft = -1;
        if (ruleStart < 0 || bottom >= height || left - reach < 0 || right + reach >= width)
            return false;
        for (int y = ruleStart; y <= ruleEnd; y++) {
            int ink = 0;
            for (int x = left - reach; x <= right + reach; x++)
                if ((gray[y * width + x] & 255) < 139) ink++;
            if (ink >= (right - left + 2 * reach + 1) * .84f) shaft = y;
        }
        if (shaft < 0) return false;
        var window = RawNumeralComponents.capture(
                gray, width, height, left, shaft + 1, right, bottom, threshold, () -> {}, () -> {});
        for (var curve : window.components()) {
            int h = curve.bottom - curve.top + 1, w = curve.right - curve.left + 1;
            if (curve.top > shaft + 2 || curve.bottom <= digit.bottom() + 2
                    || curve.left <= left || curve.right >= right || curve.bottom >= bottom
                    || h < gap * 1.32f || h > gap * 2.25f || w < gap * .23f || w > gap * .65f
                    || curve.size() > h * gap * .27f) continue;
            float[] centers = new float[3];
            int[] counts = new int[3];
            for (int i = 0; i < curve.size(); i++) {
                int pixel = curve.pixel(i);
                int band = Math.min(2, (pixel / width - curve.top) * 3 / h);
                centers[band] += pixel % width - curve.left;
                counts[band]++;
            }
            if (counts[0] == 0 || counts[1] == 0 || counts[2] == 0) continue;
            float first = centers[0] / counts[0], middle = centers[1] / counts[1], last = centers[2] / counts[2];
            float bend = middle - (first + last) * .5f;
            if ((closing ? bend : -bend) >= gap * .09f && Math.abs(first - last) < gap * .30f) return true;
        }
        return false;
    }

    static boolean pairedFingeringsWithinBar(
            byte[] gray, int width, int height, MeasureRegion bar, List<ScoreNoteEvent> heads,
            int first, int second) {
        float gap = (bar.bottom() - bar.top()) * height / 8.2f;
        if (gap < 10 || gap > 25) return false;
        float staffBottom = bar.bottom() * height - gap * 2.1f;
        var opening = parenthesizedThree(gray, width, height, bar, heads, first, staffBottom, gap, false);
        if (opening == null) return false;
        var closing = parenthesizedThree(gray, width, height, bar, heads, second, staffBottom, gap, true);
        if (closing == null || Math.abs(opening.top - closing.top) > gap * .25f
                || closing.left - opening.right < gap * 7 || closing.left - opening.right > gap * 16)
            return false;
        return repeatFingeringDigit(gray, width, gap,
                new Glyph(closing.left, closing.top, closing.right, closing.bottom), opening);
    }

    private static RawNumeralComponents.Component parenthesizedThree(
            byte[] gray, int width, int height, MeasureRegion bar, List<ScoreNoteEvent> heads, int first,
            float staffBottom, float gap, boolean closing) {
        float barLeft = bar.left() * width, length = (bar.right() - bar.left()) * width;
        float x = barLeft + length * heads.get(first + 1).positionInMeasure();
        int left = Math.round(x - gap * .90f), right = Math.round(x + gap * .90f);
        int top = Math.round(staffBottom + gap * .16f), bottom = Math.round(staffBottom + gap * 1.90f);
        if (left < 0 || right >= width || top < 0 || bottom >= height) return null;
        var scan = RawNumeralComponents.capture(gray, width, height, left, top, right, bottom, 139, () -> {}, () -> {});
        RawNumeralComponents.Component result = null;
        for (var component : scan.components()) {
            int h = component.bottom - component.top + 1;
            if (component.left <= left || component.right >= right || component.top <= top
                    || component.bottom >= bottom || h < gap * .86f || h > gap * 1.42f
                    || Math.abs((component.left + component.right) * .5f - x) > gap * .54f
                    || !isIsolatedThree(component, width)) continue;
            var glyph = new Glyph(component.left, component.top, component.right, component.bottom);
            // A weak original-pixel join at the staff can split the darkest curve core.
            if (!staffJoinedFingeringParenthesis(gray, width, height, gap, glyph, closing, 165)) continue;
            int before = Math.round(barLeft + length * heads.get(first).positionInMeasure() - gap * .3f);
            int after = Math.round(barLeft + length * heads.get(first + 2).positionInMeasure() + gap * .3f);
            if (TupletBracketEvidence.bracketArm(gray, width, height, before, glyph.left() - 2,
                        glyph.top(), glyph.bottom(), gap * .25f)
                    && TupletBracketEvidence.bracketArm(gray, width, height, glyph.right() + 2, after,
                        glyph.top(), glyph.bottom(), gap * .25f))
                return null;
            if (result != null) return null;
            result = component;
        }
        return result;
    }

    private static boolean pairedFingeringRails(
            byte[] gray, int width, int height, float gap, float[] xs, float[] ys) {
        return pairedFingeringRails(gray, width, height, gap, xs, ys, 1);
    }

    private static boolean pairedFingeringRails(
            byte[] gray, int width, int height, float gap, float[] xs, float[] ys, int shaftDirection) {
        var budget = new PrintedBeamShafts.Budget(60_000);
        PrintedBeamShafts.Shaft last = null;
        for (int i = 0; i < xs.length; i++) {
            var choices = PrintedBeamShafts.at(gray, width, height, xs[i], ys[i], gap, budget);
            if (choices.size() != 1 || choices.get(0).direction() != shaftDirection) return false;
            var next = choices.get(0);
            if (last != null && !WrappedEighthTriplets.matchesBeamRails(gray, width, height, last, next, gap, 2))
                return false;
            last = next;
        }
        return true;
    }

    private static boolean fingeringAtOpposedBeamBoundary(byte[] gray, int width, int height, float gap,
            MeasureRegion region, Glyph numeral, List<ScoreNoteEvent> notes, List<Onset> groups,
            int position, int virtualStart, ScoreNoteEvent first) {
        if (position < 2 || position + 3 >= groups.size()) return false;
        var budget = new PrintedBeamShafts.Budget(45_000);
        PrintedBeamShafts.Shaft previous = null;
        float precedingX = 0;
        for (int slot = 0; slot < 6; slot++) {
            Onset onset = TripletOnsetOwnership.matching(groups.get(position - 2 + slot), notes, first);
            if (onset == null || onset.indices().size() != 1 || onset.indices().get(0) >= virtualStart)
                return false;
            var note = notes.get(onset.indices().get(0));
            int direction = slot < 4 ? 1 : -1;
            if (note.measureIndex() != first.measureIndex() || note.stemDirection() != direction
                    || note.beamCount() != 2 || note.augmentationDots() != 0
                    || note.tupletDivisor() != 1 || note.unbeamedDurationBeats() != 0
                    || note.leadingRestBeats() != 0 || note.followingRestBeats() != 0
                    || (note.articulations() & NoteOrnament.GRACE) != 0) return false;
            float x = (region.left() + onset.position() * (region.right() - region.left())) * width;
            float y = note.pageY() * height;
            var axes = PrintedBeamShafts.at(gray, width, height, x, y, gap, budget);
            if (axes.size() != 1 || axes.get(0).direction() != -direction) return false;
            var current = axes.get(0);
            if (previous != null && slot != 4 && !FingeringAnnotationFilter.pairedBeamRails(
                    gray, width, height, previous, current, gap)) return false;
            previous = current;
            if (slot == 2) precedingX = x;
        }
        int left = Math.max(0, Math.round(precedingX - gap * .80f));
        int right = Math.min(width - 1, Math.round(precedingX + gap * .80f));
        int top = Math.max(0, Math.round(numeral.top() + gap * .37f));
        int bottom = Math.min(height - 1, Math.round(numeral.bottom() + gap * 1.16f));
        var digits = RawNumeralComponents.capture(gray, width, height, left, top, right, bottom,
                () -> {}, () -> {});
        return digits.components().stream().anyMatch(digit -> digit.left > left && digit.right < right
                && digit.top > top && digit.bottom < bottom && fingerOne(gray, width, digit));
    }

    /** The middle 3 belongs to a fingering row when it repeats below an intact quartet. */
    private static boolean pairedFingersAroundOpeningBeam(byte[] gray, int width, int height,
            Glyph three, float gap, float[] xs, float[] ys) {
        int glyphHeight = three.bottom() - three.top() + 1;
        int upperTop = Math.round(three.top() - .66f * gap);
        int upperBottom = Math.round(three.bottom() + .59f * gap);
        int lowerTop = Math.round(ys[1] + 2.30f * gap);
        int lowerBottom = Math.round(ys[1] + 4.25f * gap);
        var left = detachedFingerNear(gray, width, height, xs[0], upperTop, upperBottom, glyphHeight, gap);
        var right = detachedFingerNear(gray, width, height, xs[2], upperTop, upperBottom, glyphHeight, gap);
        var repeat = detachedFingerNear(gray, width, height, xs[1], lowerTop, lowerBottom, glyphHeight, gap);
        return left != null && (fingerTwo(gray, width, left) || fingerOne(gray, width, left))
                && right != null && TupletNumeralShapes.looksLikeFingerFour(gray, width, right.size(),
                        right.left, right.right, right.top, right.bottom)
                && repeat != null && isIsolatedThree(repeat, width)
                && pairedFingeringRails(gray, width, height, gap, xs, ys, -1);
    }

    private static RawNumeralComponents.Component detachedFingerNear(byte[] gray, int width, int height,
            float x, int top, int bottom, int glyphHeight, float gap) {
        int left = Math.round(x - 1.08f * gap), right = Math.round(x + 1.08f * gap);
        if (left < 0 || right >= width || top < 0 || bottom >= height) return null;
        var ink = RawNumeralComponents.capture(gray, width, height, left, top, right, bottom, () -> {}, () -> {});
        RawNumeralComponents.Component found = null;
        for (var part : ink.components()) {
            int h = part.bottom - part.top + 1, w = part.right - part.left + 1;
            if (part.left <= left || part.right >= right || part.top <= top || part.bottom >= bottom
                    || Math.abs((part.left + part.right) * .5f - x) > .53f * gap
                    || h < glyphHeight * .74f || h > glyphHeight * 1.28f
                    || w < h * .25f || w > h * 1.05f) continue;
            if (found != null) return null;
            found = part;
        }
        return found;
    }

    /** A row of individually aligned fingers below a double beam can include repeated threes. */
    private static boolean lowerFingerRowOnFourBeams(
            byte[] gray, int width, int height, Glyph numeral, float gap,
            float x1, float y1, float x2, float y2, float x3, float y3, float extra, float extraY) {
        if (numeral.top() - Math.max(Math.max(y1, y2), Math.max(y3, extraY)) < 4.5f * gap
                || Math.abs((numeral.left() + numeral.right()) * .5f - x2) > .32f * gap) return false;
        float[] xs = extra < x1 ? new float[] {extra, x1, x2, x3} : new float[] {x1, x2, x3, extra};
        float[] ys = extra < x1 ? new float[] {extraY, y1, y2, y3} : new float[] {y1, y2, y3, extraY};
        int left = Math.round(xs[0] - .85f * gap), right = Math.round(xs[3] + .85f * gap);
        int top = Math.round(numeral.top() - .56f * gap), bottom = Math.round(numeral.bottom() + .56f * gap);
        if (left < 0 || right >= width || top < 0 || bottom >= height) return false;
        int glyphHeight = numeral.bottom() - numeral.top() + 1;
        var ink = RawNumeralComponents.capture(gray, width, height, left, top, right, bottom, () -> {}, () -> {});
        boolean hasDistinctFinger = false;
        for (float owner : xs) {
            if (owner == x2) continue;
            boolean found = false;
            for (var digit : ink.components()) {
                int h = digit.bottom - digit.top + 1, w = digit.right - digit.left + 1;
                if (digit.left <= left || digit.right >= right || digit.top <= top || digit.bottom >= bottom
                        || Math.abs((digit.left + digit.right) * .5f - owner) > .49f * gap
                        || Math.abs(digit.bottom - numeral.bottom()) > .39f * gap
                        || h < glyphHeight * .73f || h > glyphHeight * 1.27f
                        || w < h * .28f || w > h * .98f) continue;
                boolean otherFinger = TupletNumeralShapes.looksLikeTwo(gray, width, digit.size(), digit.left, digit.right,
                        digit.top, digit.bottom)
                        || TupletNumeralShapes.looksLikeFingerFour(gray, width, digit.size(), digit.left, digit.right,
                                digit.top, digit.bottom)
                        || fingerOne(gray, width, digit);
                if (!otherFinger && !isIsolatedThree(digit, width)) continue;
                if (found) return false;
                found = true;
                hasDistinctFinger |= otherFinger;
            }
            if (!found) return false;
        }
        return hasDistinctFinger && pairedFingeringRails(gray, width, height, gap, xs, ys);
    }

    private static boolean fingerSequence(
            byte[] gray,
            int width,
            int height,
            Glyph numeral,
            float gap,
            int stem,
            int digitSide,
            float a,
            float ay,
            float b,
            float by,
            float c,
            float cy,
            float extra,
            float extraY) {
        float[] xs = extra < a ? new float[] {extra, a, b, c} : new float[] {a, b, c, extra};
        float[] ys = extra < a ? new float[] {extraY, ay, by, cy} : new float[] {ay, by, cy, extraY};
        if (digitSide == -1 && stem == 1 && extra < a
                && beamSideFingerSequence(gray, width, height, numeral, gap, xs, ys))
            return true;
        int glyphHeight = numeral.bottom() - numeral.top() + 1;
        int left = Math.round(xs[0] - gap * .85f), right = Math.round(xs[3] + gap * .85f);
        int top = Math.round(numeral.top() - gap * 1.1f);
        int bottom = Math.round(numeral.bottom() + gap * 1.1f);
        if (left < 0 || right >= width || top < 0 || bottom >= height
                || (long) (right - left + 1) * (bottom - top + 1) > 16384) return false;
        var ink = RawNumeralComponents.capture(gray, width, height, left, top, right, bottom,
                () -> {}, () -> {});
        int otherDigits = 0;
        for (int i = 0; i < xs.length; i++) {
            if (i > 0 && !PrintedTupletBeamOwner.connectedHeads(gray, width, height,
                    xs[i - 1], ys[i - 1], xs[i], ys[i], gap, stem)) return false;
            if (xs[i] == b) continue;
            for (var component : ink.components()) {
                int cw = component.right - component.left + 1, ch = component.bottom - component.top + 1;
                float x = (component.left + component.right) * .5f;
                float y = (component.top + component.bottom) * .5f;
                if (component.left <= left
                        || component.right >= right
                        || component.top <= top
                        || component.bottom >= bottom
                        || Math.abs(x - xs[i]) > gap * .40f
                        || Math.abs(component.bottom - numeral.bottom()) > gap * .85f
                        || (ys[i] - y) * digitSide >= -gap
                        || ch < glyphHeight * .75f
                        || ch > glyphHeight * 1.25f
                        || cw < ch * .28f
                        || cw > ch * .9f) continue;
                if (TupletNumeralShapes.looksLikeTwo(gray, width, component.size(), component.left, component.right,
                                component.top, component.bottom)
                        || fingerOne(gray, width, component)) {
                    otherDigits++;
                    break;
                }
            }
        }
        return otherDigits >= 2;
    }

    /** A run of upper fingering digits may follow the shafts of an intact double beam. */
    private static boolean beamSideFingerSequence(
            byte[] gray, int width, int height, Glyph numeral, float gap, float[] xs, float[] ys) {
        int glyphHeight = numeral.bottom() - numeral.top() + 1;
        if (Math.abs((numeral.left() + numeral.right()) * .5f - xs[2]) > gap * .36f) return false;
        int left = Math.round(xs[0] - gap * .86f), right = Math.round(xs[3] + gap * 1.2f);
        int top = Math.round(numeral.top() - gap), bottom = Math.round(numeral.bottom() + gap * 1.15f);
        if (left < 0 || right >= width || top < 0 || bottom >= height
                || (long) (right - left + 1) * (bottom - top + 1) > 16384)
            return false;
        var ink = RawNumeralComponents.capture(gray, width, height, left, top, right, bottom,
                () -> {}, () -> {});
        var budget = new PrintedBeamShafts.Budget(80_000);
        PrintedBeamShafts.Shaft previous = null;
        boolean earlierDigit = false, terminalFour = false;
        for (int i = 0; i < xs.length; i++) {
            var shafts = PrintedBeamShafts.at(gray, width, height, xs[i], ys[i], gap, budget);
            if (shafts.size() != 1 || shafts.get(0).direction() != -1) return false;
            var shaft = shafts.get(0);
            if (previous != null
                    && !WrappedEighthTriplets.matchesBeamRails(gray, width, height, previous, shaft, gap, 2))
                return false;
            previous = shaft;
            if (i == 2) continue;
            for (var mark : ink.components()) {
                if (mark.left <= left || mark.right >= right || mark.top <= top || mark.bottom >= bottom)
                    continue;
                float x = (mark.left + mark.right) * .5f;
                int h = mark.bottom - mark.top + 1, w = mark.right - mark.left + 1;
                if (x < xs[i] - gap * .42f || x > shaft.right() + gap * .26f
                        || Math.abs(mark.bottom - numeral.bottom()) > gap
                        || shaft.endY() - mark.bottom < Math.round(gap * .12f)
                        || h < glyphHeight * .75f || h > glyphHeight * 1.25f
                        || w < h * .28f || w > h * .95f) continue;
                if (i < 2 && (fingerOne(gray, width, mark) || fingerTwo(gray, width, mark)))
                    earlierDigit = true;
                if (i == 3 && TupletNumeralShapes.looksLikeFingerFour(
                        gray, width, mark.size(), mark.left, mark.right, mark.top, mark.bottom))
                    terminalFour = true;
            }
        }
        return earlierDigit && terminalFour;
    }

    static boolean fingerOne(byte[] gray, int width, RawNumeralComponents.Component glyph) {
        int h = glyph.bottom - glyph.top + 1, w = glyph.right - glyph.left + 1;
        if (w > h * .65f) return false;
        int spine = 0;
        for (int x = glyph.left + 1; x < glyph.right; x++) {
            int ink = 0;
            for (int y = glyph.top + 1; y < glyph.bottom; y++)
                if ((gray[y * width + x] & 255) <= 165) ink++;
            spine = Math.max(spine, ink);
        }
        return spine >= h * .80f;
    }



    static boolean fingerTwo(byte[] gray, int width, RawNumeralComponents.Component glyph) {
        return TupletNumeralShapes.looksLikeTwo(gray, width, glyph.size(), glyph.left, glyph.right, glyph.top, glyph.bottom);
    }






    /** Shared optical identity only. No tuplet or fingering ownership follows from shape. */
    /** A detached numeral between bracket arms can be mislabeled as a ledger head. */
    private static boolean bracketDigitAlias(
            byte[] gray, int width, int height, float x, float y, float gap) {
        if (gray == null || gap < 6 || gap > 34) return false;
        int left = Math.max(0, Math.round(x - 2 * gap));
        int right = Math.min(width - 1, Math.round(x + 2 * gap));
        int top = Math.max(0, Math.round(y - 1.8f * gap));
        int bottom = Math.min(height - 1, Math.round(y + 1.65f * gap));
        for (int threshold : new int[] {135, 155, 165}) {
            var crop = RawNumeralComponents.capture(
                    gray, width, height, left, top, right, bottom, threshold, () -> {}, () -> {});
            for (var glyph : crop.components()) {
                int w = glyph.right - glyph.left + 1, h = glyph.bottom - glyph.top + 1;
                if (x < glyph.left || x > glyph.right || y < glyph.top || y > glyph.bottom
                        || glyph.left == left || glyph.right == right
                        || glyph.top == top || glyph.bottom == bottom
                        || w < gap * .55f || w > gap * 1.4f
                        || h < gap * .9f || h > gap * 1.8f || h <= w
                        || !isIsolatedThree(glyph, width)) continue;
                int reach = Math.round(gap * 1.5f);
                int needed = Math.max(4, Math.round(gap * .55f));
                int l0 = Math.max(0, glyph.left - reach), r1 = Math.min(width - 1, glyph.right + reach);
                for (int row = glyph.top; row <= glyph.bottom; row++)
                    if (thinArmRun(gray, width, height, l0, glyph.left - 2, row, gap) >= needed
                            && thinArmRun(gray, width, height, glyph.right + 2, r1, row, gap) >= needed)
                        return true;
            }
        }
        return false;
    }

    private static int thinArmRun(
            byte[] gray, int width, int height, int left, int right, int y, float gap) {
        int run = 0, longest = 0;
        for (int x = left; x <= right; x++) {
            run = (gray[y * width + x] & 255) < 165
                    && ShadedLedgerRule.thin(gray, width, height, x, y, gap) ? run + 1 : 0;
            longest = Math.max(longest, run);
        }
        return longest;
    }

    static boolean isIsolatedThree(RawNumeralComponents.Component glyph, int sourceWidth) {
        int w = glyph.right - glyph.left + 1, h = glyph.bottom - glyph.top + 1;
        byte[] pixels = new byte[w * h];
        java.util.Arrays.fill(pixels, (byte) 255);
        for (int i = 0; i < glyph.size(); i++) {
            int pixel = glyph.pixel(i);
            pixels[(pixel / sourceWidth - glyph.top) * w + pixel % sourceWidth - glyph.left] = 0;
        }
        return TupletNumeralShapes.looksLikeThree(pixels, w, 0, 0, w, h);
    }

    static boolean looksLikeThree(byte[] gray, int width, int left, int top, int w, int h) {
        return TupletNumeralShapes.looksLikeThree(gray, width, left, top, w, h);
    }





    private static boolean staffRuleBracket(
            byte[] gray,
            int width,
            int height,
            MeasureRegion region,
            Glyph numeral,
            float first,
            float middle,
            float last,
            float gap,
            PrintedStaffs printedStaffs) {
        // A digit centered on a head can borrow two segments of the same printed staff as
        // bracket arms. Keep actual arms that remain after accounting for the five staff rules.
        float center = (numeral.left() + numeral.right()) * .5f;
        if (gap < 10 || gap > 26 || Math.abs(center - middle) > .35f * gap) return false;
        float floor = region.bottom() * height - 2.1f * gap;
        if (numeral.bottom() < floor - .45f * gap || numeral.top() > floor + .25f * gap)
            return false;
        int left = Math.round(first - 1.35f * gap), right = Math.round(last + 1.35f * gap);
        if (left < region.left() * width || right > region.right() * width) return false;
        int[] rules = null;
        for (var staff : printedStaffs.detect(gray, width, height)) {
            if (Math.abs(staff.bottom() - floor) > .45f * gap
                    || Math.abs(staff.gap() - gap) > .22f * gap) continue;
            if (rules != null) return false;
            rules = staff.rows();
        }
        if (rules == null) return false;
        int top = Math.max(0, numeral.top() - Math.round(gap * .25f));
        int bottom = Math.min(height - 1, numeral.bottom() + Math.round(gap * .25f));
        return staffRuleArm(gray, width, rules, left, numeral.left() - 2, top, bottom, gap)
                && staffRuleArm(gray, width, rules, numeral.right() + 2, right, top, bottom, gap);
    }

    /** A large lower annotation can borrow both arms from one measured staff rule. */
    private static boolean ruledFingeringBracket(
            byte[] gray, int width, int height, float gap, MeasureRegion region, Glyph numeral,
            float x1, float x2, float x3, Onset a, Onset b, Onset c, Onset following,
            List<ScoreNoteEvent> notes, int virtualStart, PrintedStaffs printedStaffs) {
        if (gap < 10 || gap > 26 || Math.abs((numeral.left() + numeral.right()) * .5f - x2) > gap * .28f
                || following.indices().isEmpty())
            return false;
        var first = notes.get(a.indices().get(0));
        ScoreNoteEvent fourth = null;
        for (int index : following.indices()) {
            if (index >= virtualStart) continue;
            if (fourth != null) return false;
            fourth = notes.get(index);
        }
        if (fourth == null || !sameVoice(first, fourth) || fourth.beamCount() != 2 || fourth.tupletDivisor() != 1
                || fourth.stemDirection() != first.stemDirection() || fourth.augmentationDots() != 0
                || (fourth.articulations() & NoteOrnament.GRACE) != 0)
            return false;
        float x4 = (region.left() + fourth.positionInMeasure() * (region.right() - region.left())) * width;
        if (x4 - x3 < gap || x4 - x3 > gap * 2.9f) return false;
        int floor = -1;
        float estimatedFloor = region.bottom() * height - 2.1f * gap;
        for (var staff : printedStaffs.detect(gray, width, height)) {
            if (Math.abs(staff.bottom() - estimatedFloor) > gap * .45f
                    || Math.abs(staff.gap() - gap) > gap * .22f)
                continue;
            if (floor >= 0) return false;
            floor = Math.round(staff.bottom());
        }
        if (floor < 0 || numeral.top() > floor - gap * .24f
                || numeral.bottom() < floor + gap || numeral.bottom() - numeral.top() < gap * 1.8f)
            return false;
        int left = Math.max(0, Math.round(x1 - gap * .3f));
        int right = Math.min(width - 1, Math.round(x3 + gap * .3f));
        int pad = Math.round(gap * .125f);
        int top = Math.max(0, numeral.top() - pad);
        int bottom = Math.min(height - 1, numeral.bottom() + pad);
        int before = ruledBracketArm(gray, width, left, numeral.left() - 2, top, bottom, floor, gap);
        int after = ruledBracketArm(gray, width, numeral.right() + 2, right, top, bottom, floor, gap);
        if (before < 0 || after < 0 || before + after == 0)
            return false;
        float[] xs = {x1, x2, x3, x4};
        float[] ys = {a.top() * height, b.top() * height, c.top() * height, fourth.pageY() * height};
        var budget = new PrintedBeamShafts.Budget(70_000);
        PrintedBeamShafts.Shaft previous = null;
        for (int i = 0; i < xs.length; i++) {
            var shafts = PrintedBeamShafts.at(gray, width, height, xs[i], ys[i], gap, budget);
            if (shafts.size() != 1 || shafts.get(0).direction() != 1) return false;
            var shaft = shafts.get(0);
            if (previous != null
                    && !WrappedEighthTriplets.matchesBeamRails(gray, width, height, previous, shaft, gap, 2))
                return i < 3 && WrappedEighthTriplets.matchesRailBridge(
                        gray, width, height, previous, shaft, gap, false);
            previous = shaft;
        }
        return true;
    }

    // -1: no measured rule, 0: a rule plus independent support, 1: only the rule provides an arm.
    private static int ruledBracketArm(
            byte[] gray, int width, int left, int right, int top, int bottom, int rule, float gap) {
        int columns = right - left + 1;
        if (columns < gap * 1.15f) return -1;
        int ruleColumns = 0, otherColumns = 0;
        for (int x = left; x <= right; x++) {
            boolean onRule = false, other = false;
            for (int y = top; y <= bottom; y++) {
                if (!dark(gray, width, x, y)) continue;
                if (Math.abs(y - rule) <= gap * .19f) onRule = true;
                else other = true;
            }
            if (onRule) ruleColumns++;
            if (other) otherColumns++;
        }
        if (ruleColumns < columns * .93f) return -1;
        return otherColumns <= columns * .52f ? 1 : 0;
    }

    private static boolean staffRuleArm(
            byte[] gray,
            int width,
            int[] rules,
            int left,
            int right,
            int top,
            int bottom,
            float gap) {
        int columns = 1 + right - left;
        if (columns < 2 * gap) return false;
        int staffColumns = 0, independentColumns = 0;
        for (int x = left; x <= right; x++) {
            boolean ruled = false, independent = false;
            for (int y = top; y <= bottom; y++) {
                if (!dark(gray, width, x, y)) continue;
                boolean onRule = false;
                for (int row : rules) {
                    if (Math.abs(row - y) <= .18f * gap) onRule = true;
                }
                if (onRule) ruled = true;
                else independent = true;
            }
            if (ruled) staffColumns++;
            if (independent) independentColumns++;
        }
        return staffColumns >= .90f * columns && independentColumns <= .22f * columns;
    }



    static boolean dark(byte[] gray, int width, int x, int y) {
        return (gray[y * width + x] & 0xff) <= NUMERAL_INK_LIMIT;
    }

}
