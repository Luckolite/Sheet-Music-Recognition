// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.ScoreNoteTiming.OpeningBassClock;
import io.github.luckolite.interpreter.ScoreNoteTiming.OpeningDupleClock;
import io.github.luckolite.interpreter.ScoreNoteTiming.RhythmGroup;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static io.github.luckolite.interpreter.ScoreNoteTiming.CROSS_STAFF_ONSET_POSITION;
import static io.github.luckolite.interpreter.ScoreNoteTiming.LEARNED_INSET_TOLERANCE;
import static io.github.luckolite.interpreter.ScoreNoteTiming.MAX_LEARNABLE_MEASURE_INSET;
import static io.github.luckolite.interpreter.ScoreNoteTiming.MAX_ORDINARY_MEASURE_INSET;
import static io.github.luckolite.interpreter.ScoreNoteTiming.SAME_ONSET_POSITION;

/** Printed rhythmic agreement between voices at openings, attacks, and closing rests. */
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

    /** One printed head can own an independent unbeamed flag and an opposing double beam. */
    static boolean sharedOpeningFlagCandidate(ScoreNoteEvent note) {
        return note != null && note.staffIndex() == 0 && note.staffCount() == 2
                && note.stemDirection() == 1 && note.beamCount() == 0
                && note.unbeamedDurationBeats() == .5f && note.augmentationDots() == 0
                && note.tupletDivisor() == 1 && !note.crossStaffBeam()
                && note.leadingRestBeats() == 0 && note.positionInMeasure() <= .20f;
    }

    static boolean sharedOpeningFlagDuration(ScoreNoteEvent note, List<ScoreNoteEvent> voice) {
        if (!sharedOpeningFlagCandidate(note)) return false;
        for (var other : voice) {
            if (other.measureIndex() == note.measureIndex() && other.staffIndex() == note.staffIndex()
                    && other.positionInMeasure() == note.positionInMeasure() && other.pageY() == note.pageY()
                    && other.staffStep() == note.staffStep() && other.writtenAccidental() == note.writtenAccidental()
                    && other.stemDirection() == -1 && other.beamCount() == 2
                    && other.augmentationDots() == 0 && other.tupletDivisor() == 1 && !other.crossStaffBeam())
                return true;
        }
        return false;
    }

    static boolean uncachedIndependentDuration(
            ScoreNoteEvent note, List<ScoreNoteEvent> notes) {
        if (sharedOpeningFlagDuration(note, notes)) return true;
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
        int mixed = 0, opposed = 0;
        List<ScoreNoteEvent> voice = new ArrayList<>();
        for (RhythmGroup group : groups) voice.addAll(group.notes);
        for (RhythmGroup group : groups) {
            boolean different = false, counterChord = false;
            for (ScoreNoteEvent dotted : group.notes) {
                if (dotted.beamCount() == 0 || dotted.augmentationDots() == 0) continue;
                int counterEighths = 0, lowerHeads = 0;
                boolean upperDottedSixteenth = dotted.stemDirection() == 1
                        && dotted.beamCount() == 2 && dotted.augmentationDots() == 1;
                for (ScoreNoteEvent moving : group.notes) {
                    boolean lower = upperDottedSixteenth && dotted.staffStep() > moving.staffStep();
                    boolean shorter = moving.beamCount() > 0 && moving.augmentationDots() == 0
                            && ScoreNoteTiming.advanceDurationBeats(moving)
                                    < ScoreNoteTiming.advanceDurationBeats(dotted);
                    if (!(lower || shorter) || !independentVoiceOnset(dotted, moving, voice)) continue;
                    if (lower) {
                        lowerHeads++;
                        if (moving.stemDirection() == -1 && moving.beamCount() == 1
                                && moving.augmentationDots() == 0) counterEighths++;
                    }
                    different |= shorter;
                }
                counterChord |= counterEighths >= 2 && counterEighths == lowerHeads;
            }
            if (different) mixed++;
            if (counterChord) opposed++;
            if (mixed >= 2 || opposed >= 2) return true;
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

    static double uniformLiteralDuration(RhythmGroup group) {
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

    private static boolean literalOpeningAttack(ScoreNoteEvent note) {
        return note.boundaryTies() == 0 && regularOpeningAttack(note);
    }

    private static boolean regularOpeningAttack(ScoreNoteEvent note) {
        return note.kind() == ScoreNoteEvent.Kind.PITCHED
                && note.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && !ScoreNoteTiming.grace(note) && !note.crossStaffBeam() && !note.tiedFromPrevious()
                && note.leadingRestBeats() == 0
                && note.followingRestBeats() == 0 && note.augmentationDots() == 0
                && note.tupletDivisor() == 1 && note.tupletNormalNotes() == 1
                && Float.isFinite(note.positionInMeasure());
    }

    /** A dense written bass line can span the whole image of an unrecognized opening meter. */
    static OpeningBassClock openingBassClock(ScorePageInterpretation score) {
        if (score.firstMeasureNumber() > 1 || score.openingPickup() || score.measures().isEmpty()
                || score.measures().get(0).cadenceQuarterBeats() != 0
                || score.meterChanges().stream().anyMatch(meter -> meter.measureIndex() == 0)
                || score.rests().stream().anyMatch(rest -> rest.measureIndex() == 0
                        && (rest.staffIndex() != 0 || rest.staffCount() != 2))) return null;
        var upper = new ArrayList<ScoreNoteEvent>();
        var lower = new ArrayList<ScoreNoteEvent>();
        for (var note : score.notes()) {
            if (note.measureIndex() != 0) continue;
            if (note.staffCount() != 2) return null;
            if (note.staffIndex() == 0) {
                upper.add(note);
                continue;
            }
            if (note.staffIndex() != 1 || !literalOpeningAttack(note)
                    || note.stemDirection() != -1 || note.beamCount() != 3
                    || ScoreNoteTiming.writtenDurationBeats(note) != .125) return null;
            lower.add(note);
        }
        if (lower.size() < 12) return null;
        lower.sort(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure));
        double first = lower.get(0).positionInMeasure();
        double last = lower.get(lower.size() - 1).positionInMeasure();
        double step = (last - first) / (lower.size() - 1);
        if (first < 0 || last > 1 || step <= 0 || first > 1.3 * step || 1 - last > 1.3 * step)
            return null;
        for (int i = 1; i < lower.size(); i++) {
            double gap = lower.get(i).positionInMeasure() - lower.get(i - 1).positionInMeasure();
            if (gap < .80 * step || gap > 1.20 * step) return null;
        }

        // Independent upper-staff columns confirm two consecutive sixteenth pulses.
        // A shared beam count in the bass alone cannot prove consecutive slots.
        double tolerance = .25 * step;
        double fourthSlot = lower.get(4).positionInMeasure();
        if (score.rests().stream().anyMatch(rest -> rest.measureIndex() == 0
                && rest.staffIndex() == 0 && rest.positionInMeasure() >= first - tolerance
                && rest.positionInMeasure() <= fourthSlot + tolerance)) return null;
        var anchors = upper.stream()
                .filter(note -> note.positionInMeasure() >= first - tolerance
                        && note.positionInMeasure() <= fourthSlot + tolerance)
                .sorted(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure))
                .toList();
        if (anchors.size() != 3 || anchors.get(0).stemDirection() == 0
                || anchors.get(0).stemDirection() != anchors.get(1).stemDirection()) return null;
        for (int i = 0; i < anchors.size(); i++) {
            var anchor = anchors.get(i);
            if (!literalOpeningAttack(anchor)
                    || Math.abs(anchor.positionInMeasure() - lower.get(2 * i).positionInMeasure())
                            > tolerance
                    || (i < 2 && ScoreNoteTiming.writtenDurationBeats(anchor) != .25)) return null;
        }

        var beats = new java.util.IdentityHashMap<ScoreNoteEvent, Double>();
        for (int i = 0; i < lower.size(); i++) beats.put(lower.get(i), i * .125);
        return new OpeningBassClock(beats, lower.size() * .125);
    }

    /** Printed 2/4 can align both opening staves even when its header shifts the playable edge. */
    static OpeningDupleClock openingDupleClock(ScorePageInterpretation score) {
        if (score.firstMeasureNumber() > 1 || score.measures().isEmpty()
                || !score.meterChanges().contains(new ScoreMeterChange(0, 2, 4))
                || score.rests().stream().anyMatch(rest -> rest.measureIndex() == 0)) return null;
        var upper = new ArrayList<ScoreNoteEvent>();
        var lower = new ArrayList<ScoreNoteEvent>();
        for (var note : score.notes()) {
            if (note.measureIndex() != 0) continue;
            if (note.staffCount() != 2 || note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || ScoreNoteTiming.grace(note) || note.crossStaffBeam() || note.tiedFromPrevious()
                    || note.leadingRestBeats() > 0 || note.followingRestBeats() > 0) return null;
            (note.staffIndex() == 0 ? upper : lower).add(note);
        }
        Comparator<ScoreNoteEvent> byPosition = Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure);
        upper.sort(byPosition);
        lower.sort(byPosition);
        var a = ScoreWrittenAttackClock.buildRhythmGroups(upper);
        var b = ScoreWrittenAttackClock.buildRhythmGroups(lower);
        if (a.isEmpty() || a.size() != b.size() || a.size() > 2) return null;
        var first = a.get(0);
        var otherFirst = b.get(0);
        if (first.notes.size() < 2 || otherFirst.notes.size() < 2) return null;
        double separation = Math.abs(first.position - otherFirst.position);
        double pickup = Double.NaN;
        if (a.size() == 1) {
            if (separation > .025f || first.position < .30f || first.position > .72f
                    || !(uniformLiteralDuration(first) == .5 && supportsEighthPickup(otherFirst)
                            || uniformLiteralDuration(otherFirst) == .5 && supportsEighthPickup(first))
                    || !narrowOpeningBar(score.measures())) return null;
            pickup = .5;
        } else {
            var second = a.get(1);
            var otherSecond = b.get(1);
            if (separation > .085f || Math.max(first.position, otherFirst.position) > .40f
                    || Math.min(second.position, otherSecond.position) < .58f
                    || Math.max(second.position, otherSecond.position) > .86f
                    || Math.abs(second.position - otherSecond.position) > .045f) return null;
            boolean lowerClock = uniformLiteralDuration(otherFirst) == 1 && uniformLiteralDuration(otherSecond) == 1;
            boolean upperClock = uniformLiteralDuration(first) == 1 && uniformLiteralDuration(second) == 1;
            if (!(lowerClock && hasQuarterChord(first) && hasQuarterChord(second)
                    || upperClock && hasQuarterChord(otherFirst) && hasQuarterChord(otherSecond))) return null;
        }
        var beats = new java.util.IdentityHashMap<ScoreNoteEvent, Double>();
        for (int attack = 0; attack < a.size(); attack++) {
            for (var note : a.get(attack).notes) beats.put(note, (double) attack);
            for (var note : b.get(attack).notes) beats.put(note, (double) attack);
        }
        return new OpeningDupleClock(beats, pickup);
    }

    /** The complete bass half-note voice fixes the written pulse after a long printed header. */
    static java.util.Map<ScoreNoteEvent, Double> openingCommonTimeClock(ScorePageInterpretation score) {
        if (score.firstMeasureNumber() > 1 || score.openingPickup() || score.measures().isEmpty()
                || !score.meterChanges().contains(new ScoreMeterChange(0, 4, 4))
                || score.rests().stream().anyMatch(rest -> rest.measureIndex() == 0)) return java.util.Map.of();

        var upper = new ArrayList<ScoreNoteEvent>();
        var bass = new ArrayList<ScoreNoteEvent>();
        for (var note : score.notes()) {
            if (note.measureIndex() != 0) continue;
            // A boundary hint without a proved tie does not move a first-bar attack.
            if (!regularOpeningAttack(note) || note.staffCount() != 2
                    || note.clefBottomDiatonic() == ScoreNoteEvent.CLEF_UNKNOWN
                    || note.stemDirection() < 0 || note.beamCount() != 0) return java.util.Map.of();
            (note.staffIndex() == 0 ? upper : bass).add(note);
        }
        if (upper.size() != 6 || bass.size() != 2
                || bass.stream().anyMatch(note -> ScoreNoteTiming.writtenDurationBeats(note) != 2 || note.stemDirection() != 1))
            return java.util.Map.of();

        var order = Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure);
        upper.sort(order);
        bass.sort(order);
        var attacks = ScoreWrittenAttackClock.buildRhythmGroups(upper);
        if (attacks.size() != 3 || attacks.stream().anyMatch(group -> group.notes.size() != 2
                || group.notes.stream().noneMatch(note -> note.stemDirection() == 1))) return java.util.Map.of();
        var first = attacks.get(0);
        var middle = attacks.get(1);
        var last = attacks.get(2);
        double left = middle.position - first.position, right = last.position - middle.position;
        if (first.position < .16 || first.position > .43 || last.position < .60
                || Math.abs(first.position - bass.get(0).positionInMeasure()) > .035
                || Math.abs(last.position - bass.get(1).positionInMeasure()) > .035
                || Math.min(left, right) < .12 || Math.max(left, right) > 1.35 * Math.min(left, right)
                || uniformLiteralDuration(first) != 1 || uniformLiteralDuration(middle) != 1
                || last.notes.stream().noneMatch(note -> ScoreNoteTiming.writtenDurationBeats(note) == 2)
                || last.notes.stream().anyMatch(note -> ScoreNoteTiming.writtenDurationBeats(note) != 1
                        && ScoreNoteTiming.writtenDurationBeats(note) != 2)) return java.util.Map.of();

        var onsets = new java.util.IdentityHashMap<ScoreNoteEvent, Double>();
        for (int i = 0; i < attacks.size(); i++)
            for (var note : attacks.get(i).notes) onsets.put(note, (double) i);
        return onsets;
    }

    private static boolean supportsEighthPickup(RhythmGroup chord) {
        boolean flagged = false;
        for (var note : chord.notes) {
            double duration = ScoreNoteTiming.writtenDurationBeats(note);
            if (duration == .5) flagged = true;
            else if (duration != 1 || note.stemDirection() != 0 || note.beamCount() != 0) return false;
        }
        return flagged;
    }

    private static boolean hasQuarterChord(RhythmGroup chord) {
        long quarters = chord.notes.stream().filter(note -> ScoreNoteTiming.writtenDurationBeats(note) == 1).count();
        return quarters >= 2 && quarters * 3 >= chord.notes.size() * 2;
    }

    private static boolean narrowOpeningBar(List<MeasureRegion> measures) {
        if (measures.size() < 3) return false;
        var first = measures.get(0);
        var next = measures.get(1);
        var following = measures.get(2);
        float firstWidth = first.right() - first.left();
        float tolerance = (first.bottom() - first.top()) * .20f;
        return first.right() < next.left() && next.right() < following.left()
                && Math.abs(first.top() - next.top()) < tolerance
                && Math.abs(first.top() - following.top()) < tolerance
                && firstWidth <= Math.min(next.right() - next.left(), following.right() - following.left()) * .50f;
    }
}
