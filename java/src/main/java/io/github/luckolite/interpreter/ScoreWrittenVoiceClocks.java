// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.ScoreNoteTiming.RhythmGroup;
import java.util.ArrayList;
import java.util.List;

import static io.github.luckolite.interpreter.ScoreNoteTiming.CROSS_STAFF_ONSET_POSITION;
import static io.github.luckolite.interpreter.ScoreNoteTiming.LEARNED_INSET_TOLERANCE;
import static io.github.luckolite.interpreter.ScoreNoteTiming.MAX_LEARNABLE_MEASURE_INSET;
import static io.github.luckolite.interpreter.ScoreNoteTiming.MAX_ORDINARY_MEASURE_INSET;
import static io.github.luckolite.interpreter.ScoreNoteTiming.SAME_ONSET_POSITION;

/** Printed rhythmic agreement between voices at attacks and closing rests. */
final class ScoreWrittenVoiceClocks {
    private ScoreWrittenVoiceClocks() {}

    /** A separately stemmed lower voice can fill the bar under a printed tied tremolo. */
    static double onsetUnderHeldTremolo(
            ScoreNoteEvent target, List<ScoreNoteEvent> voice, double beats) {
        if (voice.size() < 3 || !Double.isFinite(beats) || voice.get(0).positionInMeasure() > .22f)
            return Double.NaN;
        ScoreNoteEvent held = null;
        for (var note : voice) {
            if (note.positionInMeasure() > voice.get(0).positionInMeasure() + .045f) break;
            if (note.tiedFromPrevious() && note.stemDirection() == 0
                    && NoteOrnament.tremoloBeams(note.articulations()) > 0
                    && Math.abs(ScoreNoteTiming.advanceDurationBeats(note) - beats) < .001) {
                if (held != null) return Double.NaN;
                held = note;
            }
        }
        if (held == null || held.leadingRestBeats() != 0 || held.followingRestBeats() != 0)
            return Double.NaN;
        double total = 0, onset = target.equals(held) ? 0 : Double.NaN;
        float previous = -1;
        for (var note : voice) {
            if (note == held) continue;
            if (note.stemDirection() >= 0 || note.staffStep() >= held.staffStep()
                    || note.crossStaffBeam() || ScoreNoteTiming.grace(note) || note.tiedFromPrevious()
                    || note.leadingRestBeats() != 0 || note.followingRestBeats() != 0
                    || note.positionInMeasure() - previous <= SAME_ONSET_POSITION)
                return Double.NaN;
            double duration = ScoreNoteTiming.advanceDurationBeats(note);
            if (!Double.isFinite(duration) || duration <= 0) return Double.NaN;
            if (note.equals(target)) onset = total;
            total += duration;
            previous = note.positionInMeasure();
        }
        return Math.abs(total - beats) < .001 ? onset : Double.NaN;
    }

    static boolean uncachedIndependentDuration(
            ScoreNoteEvent note, List<ScoreNoteEvent> notes) {
        if (note.beamCount() > 0 && hasRepeatedDottedVoice(ScoreNoteTiming.rhythmGroups(notes))) return true;
        // Explicitly different tuplet values at one attack prove parallel rhythms.
        // The faster attack clock must not shorten the other voice's written value.
        for (ScoreNoteEvent other : notes)
            if (other.measureIndex() == note.measureIndex()
                    && other.staffIndex() == note.staffIndex()
                    && other.staffCount() == note.staffCount()
                    && Math.abs(other.positionInMeasure() - note.positionInMeasure())
                            <= SAME_ONSET_POSITION
                    && (other.tupletDivisor() != note.tupletDivisor()
                            || other.tupletNormalNotes() != note.tupletNormalNotes())) return true;
        if (note.beamCount() != 0 || note.unbeamedDurationBeats() < 1) return false;
        for (ScoreNoteEvent a : notes) {
            if (a.measureIndex() != note.measureIndex()
                    || a.staffIndex() != note.staffIndex()
                    || a.staffCount() != note.staffCount()
                    || a.beamCount() != 0
                    || a.unbeamedDurationBeats() < 1) continue;
            for (ScoreNoteEvent b : notes)
                if (b.measureIndex() == a.measureIndex()
                        && b.staffIndex() == a.staffIndex()
                        && b.staffCount() == a.staffCount()
                        && b.beamCount() > 0
                        && independentVoiceOnset(a, b, notes)
                        && ScoreNoteTiming.advanceDurationBeats(b) < ScoreNoteTiming.advanceDurationBeats(a)) return true;
        }
        return false;
    }

    /** Repeated coincident dotted/shorter values prove two beamed rhythms, rather than
     * one isolated missing chord dot. Keep the existing dense-onset spacing guard. */
    private static boolean hasRepeatedDottedVoice(List<RhythmGroup> groups) {
        int mixed = 0;
        List<ScoreNoteEvent> voice = new ArrayList<>();
        for (RhythmGroup group : groups) voice.addAll(group.notes);
        for (RhythmGroup group : groups) {
            boolean different = false;
            for (ScoreNoteEvent dotted : group.notes) {
                if (dotted.beamCount() == 0 || dotted.augmentationDots() == 0) continue;
                for (ScoreNoteEvent moving : group.notes) {
                    if (moving.beamCount() > 0
                            && moving.augmentationDots() == 0
                            && ScoreNoteTiming.advanceDurationBeats(moving) < ScoreNoteTiming.advanceDurationBeats(dotted)
                            && independentVoiceOnset(dotted, moving, voice)) different = true;
                }
            }
            if (different && ++mixed >= 2) return true;
        }
        return false;
    }

    /** Sounding length belongs to each voice. The shortest coincident value advances
     * the moving attack clock only when every symbol/rest exactly fills this meter. */
    static double[] parallelWrittenClock(List<RhythmGroup> groups, double beats) {
        if (!Double.isFinite(beats) || !hasRepeatedDottedVoice(groups)) return null;
        double[] result = new double[groups.size()];
        double total = ScoreRhythmGeometry.leadingRest(groups);
        for (int i = 0; i < groups.size(); i++) {
            double shortest = Double.POSITIVE_INFINITY;
            for (ScoreNoteEvent note : groups.get(i).notes)
                shortest = Math.min(shortest, ScoreNoteTiming.advanceDurationBeats(note));
            if (!Double.isFinite(shortest) || shortest <= 0) return null;
            result[i] = shortest;
            total += shortest + ScoreRhythmGeometry.followingRest(groups.get(i));
        }
        return Math.abs(total - beats) < .001 ? result : null;
    }

    /** In a dense passage, the fixed onset tolerance can span successive attacks.
     * A mixed-value pair must be closer than half the ordinary attack spacing. */
    private static boolean independentVoiceOnset(
            ScoreNoteEvent a, ScoreNoteEvent b, List<ScoreNoteEvent> notes) {
        float distance = Math.abs(a.positionInMeasure() - b.positionInMeasure());
        if (distance > SAME_ONSET_POSITION) return false;
        if (distance < .00001f) return true;
        List<Float> positions = new ArrayList<>();
        for (ScoreNoteEvent n : notes)
            if (n.measureIndex() == a.measureIndex()
                    && n.staffIndex() == a.staffIndex()
                    && n.staffCount() == a.staffCount()
                    && !ScoreNoteTiming.grace(n)) positions.add(n.positionInMeasure());
        positions.sort(Float::compare);
        List<Float> gaps = new ArrayList<>();
        for (int i = 1; i < positions.size(); i++) {
            float gap = positions.get(i) - positions.get(i - 1);
            if (gap > .00001f) gaps.add(gap);
        }
        if (gaps.size() < 7) return true;
        gaps.sort(Float::compare);
        // Weight gaps by horizontal span so several slightly offset chord heads
        // cannot outvote the spaces between their actual attacks.
        float span = 0;
        for (float gap : gaps) span += gap;
        float accumulated = 0, ordinary = gaps.get(gaps.size() - 1);
        for (float gap : gaps) {
            accumulated += gap;
            if (accumulated >= span * .5f) {
                ordinary = gap;
                break;
            }
        }
        return distance < ordinary * .5f;
    }

    /** Matching explicit closing silence on every stave proves a shorter written bar.
     * Its engraving may fill a nominal full-bar width, so positions cannot add beats. */
    static boolean sharedShortRestRhythm(
            ScoreNoteEvent target,
            List<ScoreNoteEvent> notes,
            List<RhythmGroup> groups,
            double beats) {
        if (target.staffCount() < 2 || !Double.isFinite(beats) || groups.isEmpty()) return false;
        double span = ScoreRhythmGeometry.restBoundedSpan(groups);
        if (Double.isNaN(span)) return sharedTerminalChordClock(target, notes, groups, beats);
        if (!Double.isFinite(span) || span <= 0 || span >= beats - .03125) return false;
        for (int staff = 0; staff < target.staffCount(); staff++)
            if (staff != target.staffIndex()) {
                var voice = new ArrayList<ScoreNoteEvent>();
                for (ScoreNoteEvent note : notes)
                    if (note.measureIndex() == target.measureIndex()
                            && note.staffIndex() == staff
                            && note.staffCount() == target.staffCount()
                            && !ScoreNoteTiming.grace(note)) voice.add(note);
                double other = ScoreRhythmGeometry.restBoundedSpan(ScoreNoteTiming.rhythmGroups(voice));
                if (!Double.isFinite(other) || Math.abs(other - span) >= .03125) return false;
            }
        return true;
    }

    /** A literal rest sequence and an adjacent attack sequence can prove the same chord clock.
     * Allow a longer nominal meter when the two written timelines independently agree. */
    private static boolean sharedTerminalChordClock(
            ScoreNoteEvent target,
            List<ScoreNoteEvent> notes,
            List<RhythmGroup> groups,
            double beats) {
        if (target.staffCount() != 2 || !terminalClockLane(groups)) return false;
        ScoreNoteEvent opposite = null;
        for (ScoreNoteEvent note : ScoreNoteTiming.measureNotes(target, notes)) {
            if (note.staffIndex() != target.staffIndex() && !ScoreNoteTiming.grace(note)) {
                opposite = note;
                break;
            }
        }
        if (opposite == null) return false;
        List<RhythmGroup> other = ScoreNoteTiming.rhythmGroups(ScoreNoteTiming.measureVoice(opposite, notes));
        if (!terminalClockLane(other) || (groups.size() == 1) == (other.size() == 1)) return false;
        List<RhythmGroup> rested = groups.size() == 1 ? groups : other;
        List<RhythmGroup> moving = groups.size() == 1 ? other : groups;
        RhythmGroup restAnchor = rested.get(0);
        RhythmGroup terminal = moving.get(moving.size() - 1);
        if (Math.abs(restAnchor.position - terminal.position) > CROSS_STAFF_ONSET_POSITION)
            return false;
        double anchorDuration = uniformLiteralDuration(restAnchor);
        double terminalDuration = uniformLiteralDuration(terminal);
        if (!Double.isFinite(anchorDuration)
                || !Double.isFinite(terminalDuration)
                || Math.abs(anchorDuration - terminalDuration) >= .001)
            return false;
        double arrival = 0;
        for (int i = 0; i < moving.size() - 1; i++) arrival += uniformLiteralDuration(moving.get(i));
        double span = arrival + terminalDuration;
        return Double.isFinite(arrival)
                && Math.abs(arrival - ScoreRhythmGeometry.leadingRest(rested)) < .001
                && span < beats - .03125
                && ScoreRhythmGeometry.completeWrittenRhythm(moving, span);
    }

    private static boolean terminalClockLane(List<RhythmGroup> groups) {
        return groups.size() == 1
                ? ScoreRhythmGeometry.leadingRest(groups) > 0
                : groups.size() >= 3 && groups.get(0).position <= MAX_ORDINARY_MEASURE_INSET
                        && ScoreRhythmGeometry.leadingRest(groups) == 0;
    }

    private static double uniformLiteralDuration(RhythmGroup group) {
        double duration = group.writtenDuration();
        if (!Double.isFinite(duration) || duration <= 0) return Double.NaN;
        for (ScoreNoteEvent note : group.notes) {
            double written = ScoreNoteTiming.writtenDurationBeats(note);
            if (ScoreNoteTiming.grace(note) || note.crossStaffBeam() || note.followingRestBeats() != 0
                    || !Double.isFinite(written) || Math.abs(written - duration) >= .001)
                return Double.NaN;
        }
        return duration;
    }

    /** Finest written subdivision in one staff/measure, capped at the ordinary 16th-note grid. */
    static double rhythmicGrid(List<ScoreNoteEvent> voice) {
        double grid = .25;
        double minimum = .0625;
        if (voice == null) return grid;
        for (ScoreNoteEvent note : voice) {
            if (note.tupletDivisor() == 3 || note.tupletDivisor() == 6)
                grid = Math.min(grid, 1.0 / 12.0);
            if (note.tupletDivisor() == 5) {
                grid = Math.min(grid, 1.0 / 20.0);
                minimum = Math.min(minimum, 1.0 / 20.0);
            }
            if (note.tupletDivisor() == 7) {
                grid = Math.min(grid, 1.0 / 28.0);
                minimum = 1.0 / 28.0;
            }
            double written = ScoreNoteTiming.advanceDurationBeats(note);
            if (Double.isFinite(written))
                grid =
                        Math.min(
                                grid,
                                ScoreRhythmGeometry.rhythmicBeamCount(note) <= 0
                                        ? .25
                                        : 1.0 / (1 << ScoreRhythmGeometry.rhythmicBeamCount(note)));
        }
        return Math.max(minimum, grid);
    }

    static boolean startsAtBarline(
            ScoreNoteEvent target,
            List<ScoreNoteEvent> allNotes,
            List<RhythmGroup> groups,
            double[] durations,
            double beatsPerMeasure,
            float correctedFirstPosition) {
        if (groups.isEmpty()) return false;
        // A fully written measure cannot also contain a leading rest without overflowing.
        if (ScoreRhythmGeometry.fillsMeasure(durations, beatsPerMeasure)) return true;

        float learnedInset = ScoreNoteTiming.learnedLeadingInset(target, allNotes);
        float ordinaryLimit = MAX_ORDINARY_MEASURE_INSET;
        if (Float.isFinite(learnedInset) && learnedInset <= MAX_LEARNABLE_MEASURE_INSET)
            ordinaryLimit = Math.max(ordinaryLimit, learnedInset + LEARNED_INSET_TOLERANCE);
        return correctedFirstPosition <= ordinaryLimit;
    }
}
