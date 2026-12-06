// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.ScoreNoteTiming.RhythmGroup;
import java.util.ArrayList;
import java.util.List;

import static io.github.luckolite.interpreter.ScoreNoteTiming.CROSS_STAFF_ONSET_POSITION;
import static io.github.luckolite.interpreter.ScoreNoteTiming.SAME_ONSET_POSITION;
import static io.github.luckolite.interpreter.ScoreNoteTiming.MAX_ORDINARY_MEASURE_INSET;

/** Places written attacks within an independently timed voice. */
final class ScoreWrittenAttackClock {
    private ScoreWrittenAttackClock() {}

    static double uncachedVoiceBeat(
            ScoreNoteEvent target, List<ScoreNoteEvent> notes, double safeBeats) {
        List<ScoreNoteEvent> voice = ScoreNoteTiming.measureVoice(target, notes);
        if (ScoreWrittenClockPolicy.KEEP_ANDROID_CLOCK_REPAIRS) {
            double unison = displacedUnisonOnset(target, voice, safeBeats);
            if (Double.isFinite(unison)) return unison;
        }
        double movingOnset = ScoreWrittenVoiceClocks.onsetUnderHeldTremolo(target, voice, safeBeats);
        if (Double.isFinite(movingOnset)) return movingOnset;
        List<RhythmGroup> groups = ScoreNoteTiming.rhythmGroups(voice);
        if (groups.isEmpty()) return ScoreNoteTiming.beatInMeasure(target, (float) safeBeats);
        double[] parallelClock = ScoreWrittenVoiceClocks.parallelWrittenClock(groups, safeBeats);
        if (parallelClock != null) {
            double onset = ScoreRhythmGeometry.leadingRest(groups);
            for (int i = 0; i < groups.size(); i++) {
                if (groups.get(i).contains(target)) return onset;
                onset += parallelClock[i] + ScoreRhythmGeometry.followingRest(groups.get(i));
            }
        }
        double pickupStart = openingPickupStart(target, notes, safeBeats);
        if (Double.isFinite(pickupStart)) {
            double onset = pickupStart;
            for (RhythmGroup group : groups) {
                if (group.contains(target)) return onset;
                onset += group.writtenDuration();
            }
        }
        // A half-note melody can overlap a short beamed tail in another voice on this same
        // staff. Its sounding length must not push that tail (or its tie) later in the bar.
        if (!ScoreNoteTiming.hasIndependentSustain(target)
                && groups.get(0).notes.stream().allMatch(ScoreNoteTiming::hasIndependentSustain)) {
            List<RhythmGroup> tail = ScoreWrittenClockPolicy.COLLECT_MUTABLE_TIMING_LISTS
                    ? groups.stream()
                            .filter(ScoreWrittenAttackClock::allNotesMove).collect(java.util.stream.Collectors.toList())
                    : groups.stream()
                            .filter(ScoreWrittenAttackClock::allNotesMove).toList();
            double[] written = tail.stream().mapToDouble(RhythmGroup::writtenDuration).toArray();
            boolean printedTail = ScoreRhythmGeometry.completePrintedRestRhythm(tail, safeBeats);
            double start =
                    printedTail
                            ? ScoreRhythmGeometry.leadingRest(tail)
                            : ScoreRhythmGeometry.contiguousTailRunStart(tail, written, safeBeats);
            if (Double.isFinite(start) && start < groups.get(0).writtenDuration() - .03125) {
                for (int i = 0; i < tail.size(); i++) {
                    if (tail.get(i).contains(target)) return start;
                    start += written[i] + (printedTail ? ScoreRhythmGeometry.followingRest(tail.get(i)) : 0);
                }
            }
        }
        if (ScoreRhythmGeometry.completePrintedRestRhythm(groups, safeBeats)
                || ScoreWrittenVoiceClocks.sharedShortRestRhythm(target, notes, groups, safeBeats)
                || repeatedParallelChordClock(target, notes, groups, safeBeats)) {
            double onset = ScoreRhythmGeometry.leadingRest(groups);
            for (RhythmGroup group : groups) {
                if (group.contains(target)) return onset;
                onset += group.writtenDuration() + ScoreRhythmGeometry.followingRest(group);
            }
        }
        double[] exactDotted = ScoreRhythmGeometry.implicitDottedTripletDurations(groups, safeBeats);
        if (exactDotted == null) exactDotted = ScoreRhythmGeometry.repeatedDottedSixteenths(groups, safeBeats);
        if (exactDotted != null) {
            double onset = 0;
            for (int i = 0; i < groups.size(); i++) {
                if (groups.get(i).contains(target)) return onset;
                onset += exactDotted[i];
            }
        }
        double[] durations = ScoreWrittenDurationRepair.stabilizedDurations(groups, safeBeats);
        double tailStart = ScoreRhythmGeometry.contiguousTailRunStart(groups, durations, safeBeats);
        if (Double.isFinite(tailStart)) {
            double onset = tailStart;
            for (int i = 0; i < groups.size(); i++) {
                if (groups.get(i).contains(target)) return onset;
                onset += durations[i];
            }
        }
        double grid = ScoreWrittenVoiceClocks.rhythmicGrid(voice);
        float systemHeaderShift = ScoreNoteTiming.systemHeaderShift(target, notes);
        float firstPosition = ScoreSystemGeometry.correctedSystemPosition(groups.get(0).position, systemHeaderShift);
        boolean startsAtBarline =
                ScoreWrittenVoiceClocks.startsAtBarline(target, notes, groups, durations, safeBeats, firstPosition);
        boolean fillsMeasure = ScoreRhythmGeometry.fillsMeasure(durations, safeBeats);
        boolean overfillsMeasure = ScoreRhythmGeometry.overfillsMeasure(durations, safeBeats);
        double firstSpatial = ScoreRhythmGeometry.quantize(firstPosition * safeBeats, grid);
        boolean missingWrittenTime = ScoreRhythmGeometry.underDetectedMeasure(
                groups, durations, safeBeats, grid, systemHeaderShift, startsAtBarline, firstSpatial);
        double denseBeamPulse = missingWrittenTime && startsAtBarline
                ? ScoreRhythmGeometry.denseBeamPositionPerBeat(groups, durations) : Double.NaN;
        double positionPerBeat = Double.isFinite(denseBeamPulse) ? denseBeamPulse
                : ScoreRhythmGeometry.learnedPositionPerBeat(groups, durations, safeBeats);
        boolean underDetectedMeasure = missingWrittenTime && !Double.isFinite(denseBeamPulse);
        // The final note may sustain through the barline, but every remaining attack must
        // begin before it. Reserve the written intervals up to that final attack.
        double[] timeToLastAttack = new double[groups.size()];
        for (int index = groups.size() - 2; index >= 0; index--)
            timeToLastAttack[index] = durations[index] + timeToLastAttack[index + 1];
        double previousOnset = 0, previousDuration = Double.NaN;
        double previousPosition = Double.NaN;
        for (int index = 0; index < groups.size(); index++) {
            RhythmGroup group = groups.get(index);
            double groupPosition = ScoreSystemGeometry.correctedSystemPosition(group.position, systemHeaderShift);
            double spatial = ScoreRhythmGeometry.quantize(groupPosition * safeBeats, grid);
            // Engraving padding shifts every note, not just the first one. Move the whole clock
            // to the barline so un-beamed notes do not begin late and then rush to catch up.
            // A genuine leading rest leaves startsAtBarline false and keeps its spatial onset.
            if (startsAtBarline) {
                // Remove the engraved left inset before quantizing. Quantizing the inset and
                // onset independently can erase one short-rest slot when both land on opposite
                // sides of a grid midpoint.
                spatial = ScoreRhythmGeometry.quantize(Math.max(0, groupPosition - firstPosition) * safeBeats, grid);
            }
            // An optically incomplete bar can still have a confidently read leading rest.
            double leading = ScoreRhythmGeometry.leadingRest(groups);
            double onset = index == 0 && leading < safeBeats ? Math.max(spatial, leading) : spatial;
            // A read leading rest already accounts for its silence. Small
            // engraving insets must not add a second, invented rest slot.
            if (index == 0
                    && leading > 0
                    && leading < safeBeats
                    && spatial - leading <= safeBeats * MAX_ORDINARY_MEASURE_INSET) onset = leading;
            if (index > 0 && Double.isFinite(previousDuration)) {
                double writtenRest = ScoreRhythmGeometry.followingRest(groups.get(index - 1));
                // A rest between attacks must leave room for the later written notes in this
                // measure. A misplaced whole-rest glyph cannot move them beyond the barline.
                if (writtenRest > 0
                        && previousOnset + previousDuration + writtenRest + timeToLastAttack[index]
                                >= safeBeats - .001) writtenRest = 0;
                double predicted = previousOnset + previousDuration + writtenRest;
                double positionGap =
                        Double.isFinite(previousPosition)
                                ? groupPosition - previousPosition
                                : Double.POSITIVE_INFINITY;
                double expectedPositionGap = previousDuration * positionPerBeat;
                double restBeats =
                        !fillsMeasure && writtenRest <= 0
                                ? ScoreRhythmGeometry.inferredShortRest(
                                        positionGap, previousDuration, positionPerBeat, grid)
                                : 0;
                boolean clearWrittenRest =
                        restBeats > 0 && predicted + restBeats <= safeBeats + grid * .5;
                // Once the symbols account for the complete measure, the horizontal engraving is
                // no longer timing evidence: every bar has the same beat count whether a publisher
                // draws it narrow, wide, or under a slur. In an incomplete optical measure, keep
                // geometry only for a conspicuously large gap that can represent a written rest.
                if (overfillsMeasure) {
                    // Corrupt values used to advance past beat four and then fall back to a
                    // smaller spatial onset. ActiveScoreNotes consequently treated distinct
                    // notes across the bar as one giant chord. In an overfull optical measure,
                    // symbol durations are self-contradictory, so geometry is the safer clock;
                    // retain strict reading order even when quantization lands twice on a slot.
                    double separation = Math.min(grid, safeBeats / groups.size());
                    onset = Math.max(spatial, previousOnset + separation);
                } else if (writtenRest > 0) onset = predicted;
                else if (underDetectedMeasure) onset = Math.max(predicted, spatial);
                else if (clearWrittenRest) onset = predicted + restBeats;
                else if (predicted < safeBeats
                        && (fillsMeasure
                                || spatial < predicted
                                || positionGap <= 0
                                || positionGap <= Math.max(.075, expectedPositionGap * 1.8)))
                    onset = predicted;

                // Every group is sorted in printed reading order. Conflicting dot/beam evidence
                // must never make a later group move backwards and merge several attacks into a
                // giant chord. If the clock is already at the bar's edge, share the remaining
                // fraction between this and the still-unvisited groups rather than crossing it.
                if (onset <= previousOnset) {
                    double remainingSlots = groups.size() - index + 1.0;
                    double separation =
                            Math.min(
                                    grid,
                                    Math.max(.001, (safeBeats - previousOnset) / remainingSlots));
                    onset = previousOnset + separation;
                }
            }
            if (group.contains(target)) return onset;
            previousOnset = onset;
            previousDuration = durations[index];
            previousPosition = groupPosition;
        }
        return ScoreNoteTiming.beatInMeasure(target, (float) safeBeats);
    }

    /** Opposed unison stems can put written simultaneous heads side by side. */
    static double displacedUnisonOnset(
            ScoreNoteEvent target, List<ScoreNoteEvent> voice, double beats) {
        if (beats != 4 || target.staffCount() != 2 || voice.size() != 10) return Double.NaN;
        var moving = new ArrayList<ScoreNoteEvent>(8);
        var held = new ArrayList<ScoreNoteEvent>(2);
        for (var note : voice) {
            if (note.kind() != ScoreNoteEvent.Kind.PITCHED || note.visualSize() != ScoreNoteEvent.VisualSize.FULL
                    || ScoreNoteTiming.grace(note) || note.crossStaffBeam() || note.tupletDivisor() != 1
                    || note.augmentationDots() != 0 || note.tiedFromPrevious() || note.boundaryTies() != 0
                    || note.leadingRestBeats() != 0 || note.followingRestBeats() != 0) return Double.NaN;
            if (note.beamCount() == 1 && note.unbeamedDurationBeats() == 0 && note.stemDirection() == 1)
                moving.add(note);
            else if (note.beamCount() == 0 && note.unbeamedDurationBeats() == 2 && note.stemDirection() == -1)
                held.add(note);
            else return Double.NaN;
        }
        if (moving.size() != 8 || held.size() != 2) return Double.NaN;
        if (moving.get(0).positionInMeasure() > .18f || moving.get(7).positionInMeasure() < .8f)
            return Double.NaN;
        for (int i = 1; i < moving.size(); i++)
            if (moving.get(i).positionInMeasure() - moving.get(i - 1).positionInMeasure()
                    <= SAME_ONSET_POSITION) return Double.NaN;
        float half = moving.get(4).positionInMeasure() - moving.get(0).positionInMeasure();
        if (half < .35f || half > .65f) return Double.NaN;
        for (int i = 0; i < 2; i++) {
            var eighth = moving.get(i * 4);
            var sustain = held.get(i);
            float step = moving.get(i * 4 + 1).positionInMeasure() - eighth.positionInMeasure();
            float inset = sustain.positionInMeasure() - eighth.positionInMeasure();
            if (inset < step * .2f || inset > step * .7f
                    || sustain.staffStep() != eighth.staffStep()
                    || sustain.clefBottomDiatonic() != eighth.clefBottomDiatonic()
                    || sustain.writtenAccidental() != eighth.writtenAccidental()
                    || Math.abs(sustain.pageY() - eighth.pageY()) > .003f)
                return Double.NaN;
        }
        int index = moving.indexOf(target);
        if (index >= 0) return index * .5;
        index = held.indexOf(target);
        return index >= 0 ? index * 2 : Double.NaN;
    }

    /** Groups are read-only after assembly; reuse them only for an unchanged session snapshot. */
    /** Nearby two-staff chord patterns can prove an opening when detection shifts the bar edge. */
    private static boolean repeatedParallelChordClock(
            ScoreNoteEvent target, List<ScoreNoteEvent> notes, List<RhythmGroup> groups, double beats) {
        if (target.staffCount() != 2 || target.measureIndex() < 2 || groups.size() != 2
                || groups.get(0).position <= MAX_ORDINARY_MEASURE_INSET
                || groups.get(0).position > .21f) return false;
        double first = ScoreWrittenVoiceClocks.uniformLiteralDuration(groups.get(0));
        double last = ScoreWrittenVoiceClocks.uniformLiteralDuration(groups.get(1));
        if (!Double.isFinite(first + last) || first + last >= beats - .25) return false;
        ScoreNoteEvent opposite = null;
        for (var note : ScoreNoteTiming.measureNotes(target, notes)) {
            if (note.staffIndex() != target.staffIndex() && !ScoreNoteTiming.grace(note)) {
                opposite = note;
                break;
            }
        }
        if (opposite == null
                || !parallelChordPair(groups, ScoreNoteTiming.rhythmGroups(ScoreNoteTiming.measureVoice(opposite, notes)), first, last))
            return false;
        int anchors = 0;
        for (int bar = target.measureIndex() - 1; bar >= Math.max(0, target.measureIndex() - 3); bar--) {
            var near = ScoreNoteTiming.rhythmGroups(ScoreNoteTiming.measureVoice(bar, target, notes));
            var other = ScoreNoteTiming.rhythmGroups(ScoreNoteTiming.measureVoice(bar, opposite, notes));
            if (!parallelChordPair(near, other, first, last)) continue;
            if (near.get(0).position <= MAX_ORDINARY_MEASURE_INSET
                    && other.get(0).position <= MAX_ORDINARY_MEASURE_INSET && ++anchors == 2)
                return true;
        }
        return false;
    }

    private static boolean parallelChordPair(
            List<RhythmGroup> left, List<RhythmGroup> right, double first, double last) {
        if (left.size() != 2 || right.size() != 2
                || left.get(0).position > .21f || right.get(0).position > .21f
                || left.get(1).position < .55f || right.get(1).position < .55f
                || ScoreRhythmGeometry.leadingRest(left) != 0 || ScoreRhythmGeometry.leadingRest(right) != 0) return false;
        for (int i = 0; i < 2; i++) {
            var one = left.get(i);
            var two = right.get(i);
            double duration = i == 0 ? first : last;
            if (Math.abs(one.position - two.position) > CROSS_STAFF_ONSET_POSITION
                    || one.notes.size() + two.notes.size() < 3
                    || !(Math.abs(ScoreWrittenVoiceClocks.uniformLiteralDuration(one) - duration) < .001)
                    || !(Math.abs(ScoreWrittenVoiceClocks.uniformLiteralDuration(two) - duration) < .001)) return false;
        }
        return true;
    }

    static List<RhythmGroup> buildRhythmGroups(List<ScoreNoteEvent> voice) {
        List<RhythmGroup> groups = new ArrayList<>();
        for (ScoreNoteEvent note : voice) {
            RhythmGroup group = groups.isEmpty() ? null : groups.get(groups.size() - 1);
            float tolerance;
            if (ScoreWrittenClockPolicy.KEEP_ANDROID_CLOCK_REPAIRS)
                tolerance = note.isDensePrintedTuplet() ? .002f : SAME_ONSET_POSITION;
            if (group == null || note.positionInMeasure() - group.position
                    > (ScoreWrittenClockPolicy.KEEP_ANDROID_CLOCK_REPAIRS ? tolerance : SAME_ONSET_POSITION)) {
                group = new RhythmGroup(note.positionInMeasure());
                groups.add(group);
            }
            group.add(note);
        }
        return groups;
    }

    private static double openingPickupStart(
            ScoreNoteEvent target, List<ScoreNoteEvent> notes, double beats) {
        if (!target.compactOpening()) return Double.NaN;
        List<ScoreNoteEvent> opening = ScoreWrittenClockPolicy.COLLECT_MUTABLE_TIMING_LISTS
                    ? ScoreNoteTiming.measureNotes(target, notes).stream()
                        .filter(ScoreWrittenAttackClock::isMetrical).collect(java.util.stream.Collectors.toList())
                    : ScoreNoteTiming.measureNotes(target, notes).stream()
                        .filter(ScoreWrittenAttackClock::isMetrical).toList();
        if (opening.isEmpty()
                || opening.stream()
                        .anyMatch(
                                n ->
                                        !n.compactOpening()
                                                || n.leadingRestBeats() > 0
                                                || n.followingRestBeats() > 0
                                                || n.tiedFromPrevious())) return Double.NaN;
        double span = 0;
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (ScoreNoteEvent note : opening) {
            if (!seen.add(note.staffIndex() + ":" + note.staffCount())) continue;
            double voice = 0;
            for (RhythmGroup group : ScoreNoteTiming.rhythmGroups(ScoreNoteTiming.measureVoice(note, opening))) {
                double duration = group.writtenDuration();
                if (!Double.isFinite(duration) || duration <= 0) return Double.NaN;
                voice += duration;
            }
            // Every printed part must account for the same pickup span. Otherwise an omitted
            // rest or a separate voice still needs resolving before changing the shared clock.
            if (span > 0 && Math.abs(span - voice) > .0001) return Double.NaN;
            span = voice;
        }
        return span > 0 && span < beats - .0001 ? beats - span : Double.NaN;
    }

    private static boolean allNotesMove(RhythmGroup group) {
        return group.notes.stream().noneMatch(ScoreNoteTiming::hasIndependentSustain);
    }

    private static boolean isMetrical(ScoreNoteEvent note) {
        return !ScoreNoteTiming.grace(note);
    }
}
