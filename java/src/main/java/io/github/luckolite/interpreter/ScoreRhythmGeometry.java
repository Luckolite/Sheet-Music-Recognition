// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.ScoreNoteTiming.RhythmGroup;
import static io.github.luckolite.interpreter.ScoreNoteTiming.SAME_ONSET_POSITION;
import java.util.ArrayList;
import java.util.List;

/** Written subdivisions, rest bounds, and optical spacing evidence used by the note clock. */
final class ScoreRhythmGeometry {
    private ScoreRhythmGeometry() {}

    static double followingRest(RhythmGroup group) {
        double rest = 0;
        for (ScoreNoteEvent note : group.attacks())
            rest = Math.max(rest, note.followingRestBeats());
        return rest;
    }

    static double leadingRest(List<RhythmGroup> groups) {
        if (groups.isEmpty()) return 0;
        List<ScoreNoteEvent> notes = groups.get(0).notes;
        double rest = Double.NEGATIVE_INFINITY;
        for (ScoreNoteEvent note : notes) rest = Math.max(rest, note.leadingRestBeats());
        return notes.isEmpty() ? 0 : rest;
    }

    /** A complete sequence of explicitly read values is an anchor even without rests. */
    static boolean completeWrittenRhythm(List<RhythmGroup> groups, double beats) {
        if (groups.isEmpty() || !Double.isFinite(beats)) return false;
        double total = leadingRest(groups);
        for (RhythmGroup group : groups) {
            double written = group.writtenDuration();
            if (!Double.isFinite(written) || written <= 0) return false;
            total += written + followingRest(group);
        }
        if (Math.abs(total - beats) >= .001) return false;
        // Four falsely unflagged short notes can coincidentally sum to a bar
        // while occupying only its opening. Require the written sequence to
        // span the bar before letting it override a neighbouring clock.
        double expectedSpan = (beats - groups.get(groups.size() - 1).writtenDuration()) / beats;
        double printedSpan = groups.get(groups.size() - 1).position - groups.get(0).position;
        return expectedSpan <= 0 || printedSpan >= expectedSpan * .8;
    }

    static boolean completePrintedRestRhythm(List<RhythmGroup> groups, double beats) {
        double total = leadingRest(groups), silence = total;
        for (RhythmGroup group : groups) {
            double rest = followingRest(group);
            silence += rest;
            total += group.writtenDuration() + rest;
        }
        return silence > 0
                && Double.isFinite(total)
                && Double.isFinite(beats)
                && Math.abs(total - beats) < .03125;
    }

    static double restBoundedSpan(List<RhythmGroup> groups) {
        if (groups.isEmpty() || followingRest(groups.get(groups.size() - 1)) <= 0)
            return Double.NaN;
        double span = leadingRest(groups);
        for (RhythmGroup group : groups) {
            double written = group.writtenDuration();
            if (!Double.isFinite(written) || written <= 0) return Double.NaN;
            span += written + followingRest(group);
        }
        return span;
    }

    /** Two complete printed groups can establish a repeated, unnumbered beamed tail. */
    static double[] continuedPrintedTuplets(
            List<RhythmGroup> groups, double[] raw, double beats) {
        if (!Double.isFinite(beats)
                || beats < 2
                || beats > 8
                || groups.size() < 10
                || groups.get(0).position > .18f
                || groups.get(groups.size() - 1).position < .8f) return null;
        int start = 0;
        double prefix = 0;
        while (start < groups.size() && groups.get(start).beamCount() == 0) {
            var group = groups.get(start);
            if (group.hasTuplet()
                    || group.augmentationDots() != 0
                    || raw[start] < 1
                    || raw[start] > 4) return null;
            for (var n : group.notes)
                if (n.leadingRestBeats() > 0
                        || n.followingRestBeats() > 0
                        || n.crossStaffBeam()
                        || ScoreNoteTiming.grace(n)
                        || n.tiedFromPrevious()
                        || Math.abs(ScoreNoteTiming.advanceDurationBeats(n) - raw[start]) > .001) return null;
            prefix += raw[start++];
        }
        int count = groups.size() - start;
        if (start == 0 || count < 9 || count % 3 != 0) return null;
        int beams = groups.get(start).beamCount();
        if (beams != 1 && beams != 2) return null;
        double unit = beams == 1 ? .5 : .25;
        if (Math.abs(prefix + count * unit * 2 / 3 - beats) > .001) return null;
        int printed = 0;
        boolean tail = false;
        float smallest = Float.MAX_VALUE, largest = 0;
        double[] result = raw.clone();
        for (int i = start; i < groups.size(); i++) {
            var group = groups.get(i);
            int ratio = 0, direction = 0;
            if (group.beamCount() != beams || group.augmentationDots() != 0) return null;
            for (var n : group.notes) {
                int thisRatio =
                        n.tupletDivisor() == 3 && n.tupletNormalNotes() == 2
                                ? 3
                                : n.tupletDivisor() == 1 && n.tupletNormalNotes() == 1 ? 1 : 0;
                if (thisRatio == 0
                        || ratio != 0 && ratio != thisRatio
                        || n.beamCount() != beams
                        || n.unbeamedDurationBeats() != 0
                        || n.augmentationDots() != 0
                        || n.leadingRestBeats() > 0
                        || n.followingRestBeats() > 0
                        || n.crossStaffBeam()
                        || ScoreNoteTiming.grace(n)
                        || n.tiedFromPrevious()
                        || n.stemDirection() == 0
                        || direction != 0 && direction != n.stemDirection()) return null;
                ratio = thisRatio;
                direction = n.stemDirection();
            }
            if ((i - start) % 3 != 0) {
                var previous = groups.get(i - 1).notes.get(0);
                if (previous.stemDirection() != direction || previous.tupletDivisor() != ratio)
                    return null;
            }
            if (ratio == 3) {
                if (tail) return null;
                printed++;
            } else {
                if (printed < 6 || printed % 3 != 0) return null;
                tail = true;
                result[i] = unit * 2 / 3;
            }
            if (i > start) {
                float gap = group.position - groups.get(i - 1).position;
                smallest = Math.min(smallest, gap);
                largest = Math.max(largest, gap);
            }
        }
        return tail && smallest > SAME_ONSET_POSITION && largest <= smallest * 2.4f ? result : null;
    }

    /**
     * A repeated dotted-eighth, sixteenth, eighth figure can occupy one quarter beat
     * with an implicit 3:2 ratio. Require a complete lane of independently read figures.
     */
    static double[] implicitDottedTripletDurations(List<RhythmGroup> groups, double beats) {
        int count = groups.size();
        if (count < 6
                || count % 3 != 0
                || count / 3 != beats
                || groups.get(0).position > .18f
                || groups.get(count - 1).position < .8f) return null;
        int stem = 0;
        float smallestGap = Float.MAX_VALUE, largestGap = 0;
        for (int i = 0; i < count; i++) {
            RhythmGroup group = groups.get(i);
            // A new beamed figure can reverse direction. Its own three
            // attacks still have to share a stem direction.
            if (i % 3 == 0) stem = group.notes.get(0).stemDirection();
            int beams = i % 3 == 1 ? 2 : 1;
            int dots = i % 3 == 0 ? 1 : 0;
            for (ScoreNoteEvent note : group.notes) {
                if (note.beamCount() != beams
                        || note.augmentationDots() != dots
                        || note.stemDirection() != stem
                        || note.tupletDivisor() != 1
                        || note.tiedFromPrevious()
                        || note.crossStaffBeam()
                        || ScoreNoteTiming.grace(note)
                        || note.leadingRestBeats() > 0
                        || note.followingRestBeats() > 0) return null;
            }
            if (i > 0) {
                float gap = group.position - groups.get(i - 1).position;
                smallestGap = Math.min(smallestGap, gap);
                largestGap = Math.max(largestGap, gap);
            }
        }
        if (smallestGap <= 0 || largestGap > smallestGap * 2.4f) return null;
        double[] durations = new double[count];
        for (int i = 0; i < count; i++) durations[i] = groups.get(i).writtenDuration() * 2 / 3;
        return durations;
    }

    /**
     * Repeated dotted sixteenths and thirty-seconds provide an exact binary clock.
     * Require independent witnesses for both subdivisions and account for the entire
     * bar, including a printed terminal quarter when present. Incomplete
     * beam/dot reads may support the attack clock without changing the decoded glyphs.
     */
    static double[] repeatedDottedSixteenths(List<RhythmGroup> groups, double beats) {
        int count = groups.size();
        RhythmGroup ending = groups.isEmpty() ? null : groups.get(groups.size() - 1);
        boolean terminalQuarter = ending != null && ending.notes.stream().allMatch(note ->
                note.beamCount() == 0 && note.augmentationDots() == 0
                        && note.unbeamedDurationBeats() == 1 && note.tupletDivisor() == 1
                        && note.leadingRestBeats() == 0 && note.followingRestBeats() == 0
                        && !note.crossStaffBeam() && !note.tiedFromPrevious() && !ScoreNoteTiming.grace(note));
        if (terminalQuarter) count--;
        if (count < 12
                || count % 2 != 0
                || count != (beats - (terminalQuarter ? 1 : 0)) * 4
                || groups.get(0).position > .18f
                || groups.get(count - 1).position < .8f) return null;
        int dotted = 0, shortNotes = 0, stem = 0, overreadDottedColumns = 0, strayShortDots = 0;
        for (int i = 0; i < count; i++) {
            RhythmGroup group = groups.get(i);
            boolean longSlot = i % 2 == 0;
            int direction = 0;
            for (ScoreNoteEvent note : group.notes) {
                if (note.stemDirection() != 0) {
                    if (direction != 0 && note.stemDirection() != direction) return null;
                    direction = note.stemDirection();
                }
                if (note.crossStaffBeam()
                        || note.tupletDivisor() != 1
                        || note.leadingRestBeats() > 0
                        || note.followingRestBeats() > 0
                        || note.tiedFromPrevious()
                        || ScoreNoteTiming.grace(note)
                        || (terminalQuarter && note.beamCount() < 1)
                        || note.beamCount() > 3
                        || (longSlot && note.beamCount() == 3 && note.augmentationDots() != 1)
                        || note.augmentationDots() > 1
                        || (!longSlot && note.augmentationDots() == 1 && note.beamCount() != 3)
                        || note.unbeamedDurationBeats() > 1) return null;
            }
            // The two attacks in a dotted pair share a direction. A new pair can
            // reverse it. A chord head with no stem read can use its own column's direction.
            if (direction == 0) return null;
            if (longSlot) stem = direction;
            else if (direction != stem) return null;
            if (longSlot && group.beamCount() == 3 && ++overreadDottedColumns > 1) return null;
            if (longSlot && group.beamCount() == 2 && group.augmentationDots() == 1) dotted++;
            if (!longSlot && group.augmentationDots() == 1) {
                if (++strayShortDots > 1) return null;
            } else if (!longSlot && group.beamCount() == 3) shortNotes++;
        }
        // A single dotted short column needs an otherwise complete long-slot dot
        // pattern and two independently undotted three-beam short witnesses.
        if (strayShortDots != 0 && (dotted * 2 != count || shortNotes < 2)) return null;
        if (terminalQuarter) {
            if (dotted * 2 != count || shortNotes < 2) return null;
        } else {
            int threeBeamColumns = shortNotes + strayShortDots;
            if (dotted * 8 < count * 3 || threeBeamColumns < 3 || threeBeamColumns * 6 < count)
                return null;
        }
        double[] durations = new double[groups.size()];
        for (int i = 0; i < count; i++) durations[i] = i % 2 == 0 ? .375 : .125;
        if (terminalQuarter) durations[count] = 1;
        return durations;
    }

    static boolean implicitTriplets(
            List<RhythmGroup> groups, double[] values, double beats) {
        return implicitTriplets(groups, values, beats, false);
    }

    static boolean implicitTriplets(
            List<RhythmGroup> groups, double[] values, double beats, boolean sharedPhrase) {
        if (!Double.isFinite(beats)
                || beats < 2
                || beats > 4
                || groups.size() < 6
                || groups.size() % 3 != 0
                || groups.get(0).position > .18f
                || groups.get(groups.size() - 1).position < .8f) return false;
        double unit = values[0];
        if (unit != .5 && unit != .25 || Math.abs(unit * groups.size() * 2 / 3 - beats) > .001)
            return false;
        float smallest = Float.MAX_VALUE, largest = 0;
        for (int i = 0; i < groups.size(); i++) {
            var group = groups.get(i);
            if (values[i] != unit || group.hasTuplet() || group.augmentationDots() != 0)
                return false;
            for (var n : group.notes)
                if (n.beamCount() < 1
                        || n.leadingRestBeats() > 0
                        || n.followingRestBeats() > 0
                        || n.crossStaffBeam() && !sharedPhrase
                        || n.tiedFromPrevious()
                        || ScoreNoteTiming.grace(n)) return false;
            if (i > 0) {
                float distance = group.position - groups.get(i - 1).position;
                smallest = Math.min(smallest, distance);
                largest = Math.max(largest, distance);
            }
        }
        return smallest > 0 && largest <= smallest * 2.4f;
    }

    /** A complete, evenly engraved short-note tail after a leading rest ends at the barline. */
    static double contiguousTailRunStart(
            List<RhythmGroup> groups, double[] durations, double beats) {
        if (groups.size() < 3
                || groups.get(0).position < .22f
                || groups.get(groups.size() - 1).position < .88f) return Double.NaN;
        double total = 0, minGap = Double.MAX_VALUE, maxGap = 0;
        int beams = groups.get(0).beamCount();
        if (beams <= 0) return Double.NaN;
        for (int i = 0; i < groups.size(); i++) {
            if (groups.get(i).beamCount() != beams
                    || groups.get(i).augmentationDots() != 0
                    || !Double.isFinite(durations[i])
                    || Math.abs(durations[i] - durations[0]) > .0001) return Double.NaN;
            total += durations[i];
            if (i > 0) {
                double gap = groups.get(i).position - groups.get(i - 1).position;
                minGap = Math.min(minGap, gap);
                maxGap = Math.max(maxGap, gap);
            }
        }
        if (minGap <= SAME_ONSET_POSITION
                || maxGap > minGap * 1.30
                || 1 - groups.get(groups.size() - 1).position > minGap * .90
                || total >= beats
                || total < beats * .25) return Double.NaN;
        double start = beats - total;
        // Only correct modest engraving padding; never fill large missing-note/rest slots.
        return Math.abs(start - groups.get(0).position * beats) <= .35 ? start : Double.NaN;
    }

    /**
     * If attacks visibly demonstrate a regular subdivision, one fragmented optical beam must not
     * make a tone shorter than that unit. This fixes the common pattern where the attack clock is
     * correct but a 16th is released as a 32nd. A written rest still remains silent because gaps
     * larger than the smallest ordinary slot are never filled.
     */
    static void raiseToGeometricSubdivisionFloor(
            List<RhythmGroup> groups, double[] durations, double beatsPerMeasure) {
        if (groups == null
                || groups.size() < 4
                || durations == null
                || durations.length != groups.size()
                || !Double.isFinite(beatsPerMeasure)) return;
        if (groups.get(groups.size() - 1).position - groups.get(0).position < .68f) return;
        List<Double> gaps = new ArrayList<>();
        for (int index = 0; index + 1 < groups.size(); index++) {
            double gap = groups.get(index + 1).position - groups.get(index).position;
            if (gap > SAME_ONSET_POSITION) gaps.add(gap);
        }
        if (gaps.size() < 3) return;
        gaps.sort(Double::compare);
        double representative = gaps.get((gaps.size() - 1) / 4) * beatsPerMeasure;
        double floor = nearestWrittenSubdivision(representative);
        if (!Double.isFinite(floor)) return;
        // Require actual matching symbols, not solely a page-width calculation. In particular,
        // a mostly-sixteenth passage must not become all eighths because it is widely engraved.
        int support = 0;
        for (RhythmGroup group : groups)
            if (group.beamCount() > 0
                    && !group.hasTuplet()
                    && sameDuration(group.writtenDuration(), floor)) support++;
        if (support < 2) return;
        double proposed = 0;
        for (int index = 0; index < groups.size(); index++) {
            RhythmGroup group = groups.get(index);
            double value = durations[index];
            if (group.augmentationDots() == 0
                    && !group.hasReliableLongDuration()
                    && !group.hasTuplet()
                    && Double.isFinite(value)
                    && value > 0
                    && value < floor) value = floor;
            proposed += value;
        }
        if (Double.isFinite(proposed) && proposed > beatsPerMeasure + .001) return;
        for (int index = 0; index < groups.size(); index++) {
            RhythmGroup group = groups.get(index);
            if (group.augmentationDots() > 0
                    || group.hasReliableLongDuration()
                    || group.hasTuplet()) continue;
            if (Double.isFinite(durations[index])
                    && durations[index] > 0
                    && durations[index] < floor) durations[index] = floor;
        }
    }

    private static double nearestWrittenSubdivision(double beats) {
        if (!Double.isFinite(beats) || beats <= 0) return Double.NaN;
        double[] values = {.125, .25, .5, 1, 2, 4};
        double best = values[0], error = Double.MAX_VALUE;
        for (double value : values) {
            double candidateError = Math.abs(Math.log(beats / value) / Math.log(2));
            if (candidateError < error) {
                error = candidateError;
                best = value;
            }
        }
        return best;
    }

    /**
     * Printed notes that own the same horizontal slot normally have the same subdivision even
     * when a slur, staff-line crossing, or beam angle damages one optical beam count. A previous
     * immediate-neighbour vote could create a checkerboard: 1,3,1 made the middle note 1 while
     * its neighbour saw 3,1,3 and became 3. Vote across every comparable slot in the measure and
     * prefer the longer value on an exact tie; synthesis is still capped at the next attack, so
     * this avoids audible holes without allowing overlap.
     */
    static void stabilizeEqualSpacingRuns(
            List<RhythmGroup> groups, double[] raw, double[] result) {
        if (groups == null || groups.size() < 3) return;
        for (int index = 0; index < groups.size(); index++) {
            RhythmGroup current = groups.get(index);
            if (current.augmentationDots() > 0
                    || current.hasReliableLongDuration()
                    || current.hasTuplet()
                    || hasEngravedQuarterSlot(groups, index)) continue;
            double slot = ownedPositionGap(groups, index);
            if (!Double.isFinite(slot) || slot <= 0) continue;
            int[] votes = new int[4];
            int comparable = 0;
            for (int candidate = 0; candidate < groups.size(); candidate++) {
                double candidateSlot = ownedPositionGap(groups, candidate);
                if (!similarGap(slot, candidateSlot)) continue;
                int beams = groups.get(candidate).beamCount();
                if (beams <= 0
                        || beams >= votes.length
                        || groups.get(candidate).augmentationDots() > 0
                        || groups.get(candidate).hasTuplet()) continue;
                votes[beams]++;
                comparable++;
            }
            if (comparable < 3) continue;
            int consensusBeams = 1;
            for (int beams = 2; beams < votes.length; beams++)
                if (votes[beams] > votes[consensusBeams]) consensusBeams = beams;
            if (votes[consensusBeams] < 2) continue;
            result[index] = durationForBeam(consensusBeams, 0);
        }
    }

    private static double ownedPositionGap(List<RhythmGroup> groups, int index) {
        if (groups == null || groups.size() < 2 || index < 0 || index >= groups.size())
            return Double.NaN;
        // The gap before the final attack belongs to the previous note/rest, not the final
        // note's written value. Without a following slot there is no independent spacing vote.
        if (index + 1 >= groups.size()) return Double.NaN;
        return groups.get(index + 1).position - groups.get(index).position;
    }

    /**
     * Protects an isolated written quarter between two matching beamed figures. The optical pass
     * deliberately reports a filled, unbeamed head as a quarter; ordinarily the stabilizer may
     * reinterpret that as one missed beam in an even run. Here the following engraved slot is
     * about twice the surrounding beamed-note spacing, which is independent evidence that the
     * quarter really owns a full beat. Collapsing it to an eighth leaves the second half silent
     * even though the next attack remains correctly positioned.
     */
    static boolean hasEngravedQuarterSlot(List<RhythmGroup> groups, int index) {
        if (groups == null || index <= 0 || index + 1 >= groups.size()) return false;
        RhythmGroup current = groups.get(index);
        RhythmGroup previous = groups.get(index - 1);
        RhythmGroup next = groups.get(index + 1);
        if (current.beamCount() != 0
                || current.augmentationDots() != 0
                || !sameDuration(current.writtenDuration(), ScoreNoteEvent.DURATION_QUARTER))
            return false;
        int surroundingBeams = previous.beamCount();
        if (surroundingBeams <= 0 || next.beamCount() != surroundingBeams) return false;

        double incoming = current.position - previous.position;
        double ownedSlot = next.position - current.position;
        double nextFastSlot;
        if (index + 2 < groups.size()) {
            RhythmGroup afterNext = groups.get(index + 2);
            if (afterNext.beamCount() != surroundingBeams) return false;
            nextFastSlot = afterNext.position - next.position;
        } else {
            // A quarter before the final eighth still owns its following slot. At this edge,
            // use the preceding proved pair instead of requiring a note beyond the barline.
            if (index < 2 || groups.get(index - 2).beamCount() != surroundingBeams) return false;
            nextFastSlot = previous.position - groups.get(index - 2).position;
        }
        if (incoming <= 0 || ownedSlot <= 0 || nextFastSlot <= 0) return false;
        double fastSlot = (incoming + nextFastSlot) * .5;
        return Math.max(incoming, nextFastSlot) / Math.min(incoming, nextFastSlot) <= 1.48
                && ownedSlot >= fastSlot * (index + 2 < groups.size() ? 1.55 : 1.50)
                && ownedSlot <= fastSlot * 2.65;
    }

    static boolean denseMissingBeam(List<RhythmGroup> groups, int index) {
        double left = groups.get(index).position - groups.get(index - 1).position;
        double right = groups.get(index + 1).position - groups.get(index).position;
        if (left <= 0 || right <= 0) return false;
        return Math.max(left, right) <= .18
                && Math.max(left, right) / Math.min(left, right) <= 3.25;
    }

    static void recoverEdgeBeam(
            List<RhythmGroup> groups, double[] raw, double[] result, int index, int neighbor) {
        RhythmGroup current = groups.get(index);
        int beams = groups.get(neighbor).beamCount();
        if (current.beamCount() > 0
                || current.hasReliableLongDuration()
                || current.hasTuplet()
                || groups.get(neighbor).hasTuplet()
                || beams <= 0) return;
        double gap = Math.abs(current.position - groups.get(neighbor).position);
        double ordinary = ordinaryPositionGap(groups);
        if (!Double.isFinite(ordinary) || gap > ordinary * 1.45) return;
        if (index == groups.size() - 1 && neighbor == index - 1 && neighbor > 0 && beams == 2
                && current.writtenDuration() == 1 && current.augmentationDots() == 0
                && groups.get(neighbor).augmentationDots() == 0) {
            // A dotted first attack and its short closing hook form their own pair.
            // The short rail has no equal-valued neighbour that could continue to the quarter.
            RhythmGroup lead = groups.get(neighbor - 1);
            if (lead.beamCount() == 1 && lead.augmentationDots() > 0 && !lead.hasTuplet()
                    && gap <= (groups.get(neighbor).position - lead.position) * .68) return;
        }
        raw[index] = result[index] = durationForBeam(beams, recoveredBeamDots(groups, index));
    }

    static int recoveredBeamDots(List<RhythmGroup> groups, int index) {
        int dots = groups.get(index).augmentationDots();
        if (dots <= 0 || index + 1 >= groups.size()) return dots;
        double nextGap = groups.get(index + 1).position - groups.get(index).position;
        double ordinary = ordinaryPositionGap(groups);
        // A real dotted value normally reserves a visibly longer following slot. This check is
        // deliberately limited to notes whose beam was already proven missing by neighbours.
        return Double.isFinite(ordinary) && nextGap <= ordinary * 1.32 ? 0 : dots;
    }

    private static double ordinaryPositionGap(List<RhythmGroup> groups) {
        List<Double> gaps = new ArrayList<>();
        for (int index = 1; index < groups.size(); index++) {
            double gap = groups.get(index).position - groups.get(index - 1).position;
            if (gap > .001) gaps.add(gap);
        }
        if (gaps.isEmpty()) return Double.NaN;
        gaps.sort(Double::compare);
        return gaps.get((gaps.size() - 1) / 2);
    }

    /** The optical decoder requires four complete, independently aligned ink cores
     * before emitting a fourth beam. Preserve that proved 64th-note value here. */
    static int rhythmicBeamCount(ScoreNoteEvent note) {
        return note == null ? 0 : Math.max(0, Math.min(4, note.beamCount()));
    }

    static double durationForBeam(int beams, int dots) {
        return 1.0 / (1 << Math.max(1, Math.min(4, beams))) * dotMultiplier(dots);
    }

    static double dotMultiplier(int dots) {
        return dots >= 2 ? 1.75 : dots == 1 ? 1.5 : 1.0;
    }

    static boolean fillsMeasure(double[] durations, double beatsPerMeasure) {
        if (durations == null || durations.length == 0) return false;
        double writtenBeats = 0;
        for (double duration : durations) {
            if (!Double.isFinite(duration)) return false;
            writtenBeats += duration;
        }
        return writtenBeats >= beatsPerMeasure - .25 && writtenBeats <= beatsPerMeasure + .5;
    }

    static boolean overfillsMeasure(double[] durations, double beatsPerMeasure) {
        if (durations == null || durations.length == 0) return false;
        double writtenBeats = 0;
        for (double duration : durations) {
            if (!Double.isFinite(duration)) return false;
            writtenBeats += duration;
        }
        return writtenBeats > beatsPerMeasure + .5;
    }

    /** If only a small amount of written rhythm was recognized but those notes visibly occupy
     * most of the measure, some fast heads were missed. Preserve their empty rhythmic slots by
     * using normalized in-measure geometry instead of packing every surviving note at the front. */
    static boolean underDetectedMeasure(
            List<RhythmGroup> groups,
            double[] durations,
            double beatsPerMeasure,
            double grid,
            float systemHeaderShift,
            boolean startsAtBarline,
            double firstSpatial) {
        if (groups == null
                || groups.size() < 3
                || durations == null
                || durations.length != groups.size()) return false;
        double written = 0;
        for (double duration : durations) {
            if (!Double.isFinite(duration) || duration <= 0) return false;
            written += duration;
        }
        double lastPosition =
                ScoreSystemGeometry.correctedSystemPosition(groups.get(groups.size() - 1).position, systemHeaderShift);
        double lastSpatial = quantize(lastPosition * beatsPerMeasure, grid);
        if (startsAtBarline) lastSpatial = Math.max(0, lastSpatial - firstSpatial);
        // Dense passages with repeated short rests can contain three quarters of a measure in
        // sounding notes while the remaining quarter is distributed between them. Packing a
        // 75%-full optical measure moves every rest to the tail (the Humoresque regression).
        // Preserve geometry through that narrow incomplete range when the final note still
        // visibly reaches the end of the bar.
        return written <= beatsPerMeasure * .78
                && lastSpatial >= beatsPerMeasure * .68
                && lastSpatial >= written + grid * .75;
    }

    /** Regularly spaced thirty-seconds use their local pulse, even if the bar reads short. */
    static double denseBeamPositionPerBeat(List<RhythmGroup> groups, double[] durations) {
        int count = groups.size() - 1;
        if (count < 12 || leadingRest(groups) != 0) return Double.NaN;
        double[] spacing = new double[count - 1];
        for (int i = 0; i < count; i++) {
            var group = groups.get(i);
            if (group.beamCount() != 3 || group.writtenDuration() != .125
                    || durations[i] != .125 || followingRest(group) != 0) return Double.NaN;
            if (i > 0) spacing[i - 1] = group.position - groups.get(i - 1).position;
        }
        java.util.Arrays.sort(spacing);
        double ordinary = spacing[spacing.length / 2];
        if (!(ordinary > 0)) return Double.NaN;
        // Larger gaps remain visible to the local missing-slot inference, but they
        // cannot spread every intact interval evenly across the inferred meter.
        int regular = 0;
        for (double gap : spacing)
            if (gap >= .72 * ordinary && gap <= 1.45 * ordinary) regular++;
        return regular >= spacing.length * .80 ? ordinary / .125 : Double.NaN;
    }

    /** Learns this engraved measure's ordinary horizontal space per written beat. The lower
     * quartile ignores deliberately enlarged rest gaps and makes the estimate independent of the
     * absolute measure width chosen by the publisher. */
    static double learnedPositionPerBeat(
            List<RhythmGroup> groups, double[] durations, double beatsPerMeasure) {
        List<Double> ratios = new ArrayList<>();
        for (int index = 0; index + 1 < groups.size() && index < durations.length; index++) {
            double duration = durations[index];
            double gap = groups.get(index + 1).position - groups.get(index).position;
            if (!Double.isFinite(duration) || duration <= 0 || gap <= 0) continue;
            double ratio = gap / duration;
            if (Double.isFinite(ratio) && ratio >= .006 && ratio <= 2) ratios.add(ratio);
        }
        if (ratios.isEmpty()) return 1.0 / Math.max(.125, beatsPerMeasure);
        ratios.sort(Double::compare);
        return ratios.get((ratios.size() - 1) / 4);
    }

    /** Reads silent rhythmic slots from relative engraving rather than absolute measure width.
     * One missing 16th is a .25-beat slot and one missing eighth is .5 beats. */
    static double inferredShortRest(
            double positionGap, double previousDuration, double positionPerBeat, double grid) {
        if (!Double.isFinite(positionGap)
                || !Double.isFinite(previousDuration)
                || !Double.isFinite(positionPerBeat)
                || positionGap <= 0
                || previousDuration <= 0
                || positionPerBeat <= 0) return 0;
        double engravedBeats = positionGap / positionPerBeat;
        double missing = engravedBeats - previousDuration;
        double ordinaryGap = previousDuration * positionPerBeat;
        if (!Double.isFinite(missing) || missing < grid * .68 || positionGap < ordinaryGap * 1.88)
            return 0;
        double quantized = quantize(missing, grid);
        // This optical inference is intentionally scoped to short rests. Larger gaps remain
        // spatial evidence because they can be line-layout padding, lyrics, or an OMR omission.
        return quantized >= grid && quantized <= 1.0 + grid * .25 ? quantized : 0;
    }

    private static boolean sameDuration(double first, double second) {
        return Double.isFinite(first)
                && Double.isFinite(second)
                && Math.abs(first - second) <= .0001;
    }

    private static boolean similarGap(double first, double second) {
        if (!Double.isFinite(first) || !Double.isFinite(second) || first <= 0 || second <= 0)
            return false;
        return Math.max(first, second) / Math.min(first, second) <= 1.65;
    }

    static double quantize(double beat, double grid) {
        return Math.round(beat / grid) * grid;
    }
}
