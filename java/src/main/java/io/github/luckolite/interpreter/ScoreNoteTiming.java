// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Shared rhythmic clock for synthesized playback and its on-page note highlight. */
public final class ScoreNoteTiming {
    private static final ThreadLocal<TimingSession> SESSION = new ThreadLocal<>();

    private record TimingKey(ScoreNoteEvent note, double beats, double onset, boolean candidate) {}

    private record StaffKey(int staffIndex, int staffCount) {}

    private record MeasureKey(int measureIndex, int staffCount) {}

    private record MeasureStaffKey(int measureIndex, int staffIndex, int staffCount) {}

    record SystemProfile(float shift, java.util.Set<Integer> openingMeasures) {}

    private static final class ScoreIndex {
        final java.util.Map<MeasureKey, List<ScoreNoteEvent>> measures = new java.util.HashMap<>();
        final java.util.Map<MeasureStaffKey, List<ScoreNoteEvent>> voices =
                new java.util.HashMap<>();
        final java.util.Map<StaffKey, List<ScoreNoteEvent>> staves = new java.util.HashMap<>();

        ScoreIndex(List<ScoreNoteEvent> notes) {
            for (ScoreNoteEvent note : notes)
                if (note != null) {
                    measures.computeIfAbsent(
                                    new MeasureKey(note.measureIndex(), note.staffCount()),
                                    ignored -> new ArrayList<>())
                            .add(note);
                    voices.computeIfAbsent(
                                    new MeasureStaffKey(
                                            note.measureIndex(),
                                            note.staffIndex(),
                                            note.staffCount()),
                                    ignored -> new ArrayList<>())
                            .add(note);
                    if (Float.isFinite(note.positionInMeasure()))
                        staves.computeIfAbsent(
                                        new StaffKey(note.staffIndex(), note.staffCount()),
                                        ignored -> new ArrayList<>())
                                .add(note);
                }
            Comparator<ScoreNoteEvent> order =
                    Comparator.comparingInt(ScoreNoteEvent::measureIndex)
                            .thenComparingDouble(ScoreNoteEvent::positionInMeasure)
                            .thenComparingInt(ScoreNoteEvent::staffStep);
            voices.values().forEach(value -> value.sort(order));
            staves.values().forEach(value -> value.sort(order));
        }
    }

    record OpeningBassClock(java.util.Map<ScoreNoteEvent, Double> beats, double length) {}

    private static boolean literalOpeningAttack(ScoreNoteEvent note) {
        return note.boundaryTies() == 0 && regularOpeningAttack(note);
    }

    private static boolean regularOpeningAttack(ScoreNoteEvent note) {
        return note.kind() == ScoreNoteEvent.Kind.PITCHED
                && note.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && !grace(note) && !note.crossStaffBeam() && !note.tiedFromPrevious()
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
                    || writtenDurationBeats(note) != .125) return null;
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
                    || (i < 2 && writtenDurationBeats(anchor) != .25)) return null;
        }

        var beats = new java.util.IdentityHashMap<ScoreNoteEvent, Double>();
        for (int i = 0; i < lower.size(); i++) beats.put(lower.get(i), i * .125);
        return new OpeningBassClock(beats, lower.size() * .125);
    }

    record OpeningDupleClock(java.util.Map<ScoreNoteEvent, Double> beats, double pickup) {}

    /** The complete bass half-note voice fixes the written pulse after a long printed header. */
    private static java.util.Map<ScoreNoteEvent, Double> openingCommonTimeClock(ScorePageInterpretation score) {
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
                || bass.stream().anyMatch(note -> writtenDurationBeats(note) != 2 || note.stemDirection() != 1))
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
                || ScoreWrittenVoiceClocks.uniformLiteralDuration(first) != 1 || ScoreWrittenVoiceClocks.uniformLiteralDuration(middle) != 1
                || last.notes.stream().noneMatch(note -> writtenDurationBeats(note) == 2)
                || last.notes.stream().anyMatch(note -> writtenDurationBeats(note) != 1
                        && writtenDurationBeats(note) != 2)) return java.util.Map.of();

        var onsets = new java.util.IdentityHashMap<ScoreNoteEvent, Double>();
        for (int i = 0; i < attacks.size(); i++)
            for (var note : attacks.get(i).notes) onsets.put(note, (double) i);
        return onsets;
    }

    /** The first two literal bass quarter columns pin the tied upper quarter to beat zero. */
    static ScoreNoteEvent openingTiedQuarter(ScorePageInterpretation score) {
        if (score.firstMeasureNumber() > 1 || score.openingPickup()) return null;
        var rests = score.rests().stream().filter(rest -> rest.measureIndex() == 0).toList();
        if (rests.size() != 1) return null;
        var rest = rests.get(0);
        if (rest.staffIndex() != 1 || rest.staffCount() != 2 || rest.isFullMeasure() || rest.durationBeats() != .5)
            return null;
        var order = Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure);
        var upper = score.notes().stream().filter(note -> note.measureIndex() == 0
                        && note.staffIndex() == 0 && !ScoreNoteTiming.grace(note)).sorted(order).limit(2).toList();
        if (upper.size() != 2) return null;
        var quarter = upper.get(0);
        var next = upper.get(1);
        if (!quarterColumn(quarter) || quarter.tiedFromPrevious()
                || quarter.followingRestBeats() != 0 || !next.tiedFromPrevious() || next.beamCount() != 4
                || next.kind() != ScoreNoteEvent.Kind.PITCHED || next.staffCount() != 2 || next.crossStaffBeam()
                || next.diatonicPitchIdentity() != quarter.diatonicPitchIdentity()
                || next.positionInMeasure() <= quarter.positionInMeasure()
                || next.positionInMeasure() >= rest.positionInMeasure()) return null;
        var bass = score.notes().stream().filter(note -> note.measureIndex() == 0 && note.staffIndex() == 1
                        && !ScoreNoteTiming.grace(note) && note.positionInMeasure() < rest.positionInMeasure()).toList();
        int atOpening = 0, atContinuation = 0;
        for (var note : bass) {
            if (!quarterColumn(note)) return null;
            if (Math.abs(note.positionInMeasure() - quarter.positionInMeasure()) <= .007
                    && note.followingRestBeats() == 0) atOpening++;
            else if (Math.abs(note.positionInMeasure() - next.positionInMeasure()) <= .007
                    && note.followingRestBeats() == .5) atContinuation++;
            else return null;
        }
        return atOpening >= 2 && atContinuation >= 2 ? quarter : null;
    }

    private static boolean quarterColumn(ScoreNoteEvent note) {
        return note.staffCount() == 2 && note.kind() == ScoreNoteEvent.Kind.PITCHED
                && note.visualSize() == ScoreNoteEvent.VisualSize.FULL && !note.crossStaffBeam()
                && note.beamCount() == 0 && note.unbeamedDurationBeats() == 1
                && note.augmentationDots() == 0 && note.tupletDivisor() == 1 && note.leadingRestBeats() == 0;
    }

    /** The printed value and the proportion of its independently bounded span stay distinct. */
    record BoundedBeamPulse(double onset, double duration, int beamCount, int actual, int normal) {}

    private static java.util.Map<ScoreNoteEvent, BoundedBeamPulse> openingBeamPulse(
            ScorePageInterpretation score, ScoreNoteEvent quarter, java.util.Map<ScoreNoteEvent, Double> terminal) {
        if (quarter == null) return java.util.Map.of();
        var end = terminal.entrySet().stream()
                .filter(entry -> entry.getKey().measureIndex() == 0 && entry.getValue() == 2)
                .map(java.util.Map.Entry::getKey).findFirst().orElse(null);
        if (end == null) return java.util.Map.of();

        var run = score.notes().stream().filter(note -> note.measureIndex() == 0
                        && note.staffIndex() == 0 && note.positionInMeasure() > quarter.positionInMeasure()
                        && note.positionInMeasure() < end.positionInMeasure())
                .sorted(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure)).toList();
        if (run.size() < 16) return java.util.Map.of();
        int total = 0, fourRails = 0;
        boolean taper = false;
        float prior = quarter.positionInMeasure();
        for (var note : run) {
            int beams = note.beamCount();
            float step = note.positionInMeasure() - prior;
            if (note.staffCount() != 2 || note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || note.visualSize() != ScoreNoteEvent.VisualSize.FULL || grace(note)
                    || note.tupletDivisor() != 1 || note.augmentationDots() != 0
                    || note.crossStaffBeam() || note.stemDirection() > 0
                    || note.leadingRestBeats() != 0 || note.followingRestBeats() != 0
                    || NoteOrnament.tremoloBeams(note.articulations()) != 0
                    || step < .005f || step > .075f
                    || !(beams == 2 || beams == 4 && !taper)) return java.util.Map.of();
            if (beams == 4) fourRails++;
            else taper = true;
            prior = note.positionInMeasure();
            total += 1 << (4 - beams);
        }
        if (!taper || fourRails < 16 || run.size() - fourRails > 4
                || end.positionInMeasure() - prior > .056f || total <= 16
                // Both score writers use this exact MusicXML division grid.
                || 10080 % total != 0) return java.util.Map.of();
        int divisor = Math.min(total, 16);
        while (total % divisor != 0 || 16 % divisor != 0) divisor--;
        var clock = new java.util.IdentityHashMap<ScoreNoteEvent, BoundedBeamPulse>();
        int elapsed = 0;
        for (var note : run) {
            int weight = 1 << (4 - note.beamCount());
            clock.put(note, new BoundedBeamPulse(1 + elapsed / (double) total,
                    weight / (double) total, note.beamCount(), total / divisor, 16 / divisor));
            elapsed += weight;
        }
        return clock;
    }

    static BoundedBeamPulse boundedBeamPulse(ScoreNoteEvent note, float meter) {
        var session = SESSION.get();
        return session == null || note == null || meter != 4 || session.tremoloAdvances.containsKey(note)
                ? null : session.boundedBeamPulses.get(note);
    }

    /** Bounded, thread-confined reuse while the caller resolves an unchanged score snapshot. */
    public static final class TimingSession implements AutoCloseable {
        private final TimingSession previous = SESSION.get();
        private final java.util.IdentityHashMap<
                        List<ScoreNoteEvent>, java.util.Map<TimingKey, Double>>
                values = new java.util.IdentityHashMap<>();
        private final java.util.IdentityHashMap<
                        List<ScoreNoteEvent>, java.util.Map<StaffKey, Float>>
                leadingInsets = new java.util.IdentityHashMap<>();
        private final java.util.IdentityHashMap<List<ScoreNoteEvent>, List<ScoreNoteEvent>>
                metricalNotes = new java.util.IdentityHashMap<>();
        private final java.util.IdentityHashMap<List<ScoreNoteEvent>, ScoreIndex> indexes =
                new java.util.IdentityHashMap<>();
        private final java.util.IdentityHashMap<List<ScoreNoteEvent>, List<RhythmGroup>>
                rhythmGroups = new java.util.IdentityHashMap<>();
        private final java.util.IdentityHashMap<
                        List<ScoreNoteEvent>, java.util.IdentityHashMap<ScoreNoteEvent, Boolean>>
                independentDurations = new java.util.IdentityHashMap<>();
        private final java.util.IdentityHashMap<
                        List<ScoreNoteEvent>, java.util.Map<StaffKey, SystemProfile>>
                systemProfiles = new java.util.IdentityHashMap<>();
        private final java.util.IdentityHashMap<List<ScoreNoteEvent>,
                        java.util.Map<ScoreNoteEvent, OpposedSixteenthVoice.Placement>> opposedSixteenths =
                new java.util.IdentityHashMap<>();
        private final java.util.IdentityHashMap<List<ScoreNoteEvent>,
                java.util.Map<ScoreNoteEvent, OpposedSixteenthVoice.Placement>> restLedSixteenths =
                new java.util.IdentityHashMap<>();
        private int leadingInsetCalculations;
        private int metricalListCalculations;
        private int scoreIndexCalculations;
        private int rhythmGroupCalculations;
        private int independentDurationCalculations;
        private int independentDurationCount;
        private int size;
        private boolean closed;

        private final java.util.IdentityHashMap<ScoreNoteEvent, Double> tremoloAdvances;
        private final java.util.Map<ScoreNoteEvent, ScoreNoteEvent> tremoloPredecessors;
        private OpeningDupleClock openingDuple;
        private java.util.Map<ScoreNoteEvent, Double> opposedThirtySecondOnsets = java.util.Map.of();
        private java.util.Map<ScoreNoteEvent, Double> repeatedTripleRailOnsets = java.util.Map.of();
        private java.util.Map<ScoreNoteEvent, Double> opposedDottedEighthOnsets = java.util.Map.of();
        private java.util.Map<ScoreNoteEvent, Double> opposedOpeningChordOnsets = java.util.Map.of();
        private java.util.Map<ScoreNoteEvent, Double> restLedMixedBeamOnsets = java.util.Map.of();
        private java.util.Map<ScoreNoteEvent, Double> restLedEighthChordOnsets = java.util.Map.of();
        private DottedOpeningLedgerRun.Clock dottedLedgerClock = DottedOpeningLedgerRun.Clock.empty();
        private OpeningBassClock openingBass;
        private java.util.Map<ScoreNoteEvent, Double> commonTimeOpeningOnsets = java.util.Map.of();
        private java.util.Map<ScoreNoteEvent, BoundedBeamPulse> boundedBeamPulses = java.util.Map.of();
        private ScoreNoteEvent anchoredOpeningQuarter;
        private java.util.Map<ScoreNoteEvent, Double> terminalQuintupletOnsets = java.util.Map.of();
        private java.util.Map<ScoreNoteEvent, Double> counterStaffOnsets = java.util.Map.of();
        private java.util.Map<ScoreNoteEvent, Double> shortSixteenthOnsets = java.util.Map.of();
        private java.util.Map<ScoreNoteEvent, Double> openingDyadQuartetOnsets = java.util.Map.of();
        private java.util.Map<ScoreNoteEvent, Double> restClosedTripletOnsets = java.util.Map.of();
        private java.util.Map<ScoreNoteEvent, Double> eighthRelayOnsets = java.util.Map.of();
        private java.util.Map<ScoreNoteEvent, Double> restLedEighthBassOnsets = java.util.Map.of();
        private java.util.Map<ScoreNoteEvent, Double> mixedDupleOnsets = java.util.Map.of();
        private java.util.Map<ScoreNoteEvent, Double> alternatingTripletOnsets = java.util.Map.of();

        double provedOpeningDuplePickup() {
            return openingDuple == null ? Double.NaN : openingDuple.pickup();
        }

        private TimingSession() {
            openingDuple = previous == null ? null : previous.openingDuple;
            openingBass = previous == null ? null : previous.openingBass;
            if (previous != null) {
                commonTimeOpeningOnsets = previous.commonTimeOpeningOnsets;
                opposedThirtySecondOnsets = previous.opposedThirtySecondOnsets;
                repeatedTripleRailOnsets = previous.repeatedTripleRailOnsets;
                opposedDottedEighthOnsets = previous.opposedDottedEighthOnsets;
                opposedOpeningChordOnsets = previous.opposedOpeningChordOnsets;
                restLedMixedBeamOnsets = previous.restLedMixedBeamOnsets;
                restLedEighthChordOnsets = previous.restLedEighthChordOnsets;
                dottedLedgerClock = previous.dottedLedgerClock;
                boundedBeamPulses = previous.boundedBeamPulses;
                anchoredOpeningQuarter = previous.anchoredOpeningQuarter;
                terminalQuintupletOnsets = previous.terminalQuintupletOnsets;
                counterStaffOnsets = previous.counterStaffOnsets;
                shortSixteenthOnsets = previous.shortSixteenthOnsets;
                openingDyadQuartetOnsets = previous.openingDyadQuartetOnsets;
                alternatingTripletOnsets = previous.alternatingTripletOnsets;
                restClosedTripletOnsets = previous.restClosedTripletOnsets;
            }
            tremoloAdvances =
                    previous == null ? new java.util.IdentityHashMap<>() : previous.tremoloAdvances;
            tremoloPredecessors = previous == null ? java.util.Map.of() : previous.tremoloPredecessors;
            SESSION.set(this);
        }

        private TimingSession(List<ScoreNoteEvent> notes, ScoreTremoloSource source) {
            tremoloAdvances = ScoreTremoloTiming.advances(notes, source);
            var predecessors = new java.util.IdentityHashMap<ScoreNoteEvent, ScoreNoteEvent>();
            if (!tremoloAdvances.isEmpty()) {
                for (var pair : source.performanceResolution().resolved()) {
                    var first = notes.get(pair.first().get(0));
                    for (int index : pair.second()) predecessors.put(notes.get(index), first);
                }
            }
            tremoloPredecessors = predecessors;
            SESSION.set(this);
        }

        private TimingSession(ScorePageInterpretation score) {
            this(score.notes(), score.tremoloSource());
            openingDuple = ScoreWrittenVoiceClocks.openingDupleClock(score);
            openingBass = openingDuple == null && tremoloAdvances.isEmpty()
                    ? openingBassClock(score) : null;
            commonTimeOpeningOnsets = openingCommonTimeClock(score);
            opposedThirtySecondOnsets = OpposedThirtySecondClock.onsets(score);
            repeatedTripleRailOnsets = RepeatedTripleRailBass.onsets(score);
            opposedDottedEighthOnsets = OpposedDottedEighthVoices.onsets(score, repeatedTripleRailOnsets);
            opposedOpeningChordOnsets = OpposedOpeningChordVoices.onsets(score);
            restLedMixedBeamOnsets = RestLedMixedBeamRun.onsets(score);
            restLedEighthChordOnsets = RestLedEighthChords.onsets(score);
            dottedLedgerClock = DottedOpeningLedgerRun.clock(score, repeatedTripleRailOnsets);
            terminalQuintupletOnsets = TerminalQuintuplet.clock(score);
            anchoredOpeningQuarter = openingTiedQuarter(score);
            boundedBeamPulses = openingBeamPulse(score, anchoredOpeningQuarter, terminalQuintupletOnsets);
            counterStaffOnsets = RepeatedBeamedTriplets.counterStaffOnsets(score);
            shortSixteenthOnsets = ShortSixteenthMeasure.onsets(score);
            openingDyadQuartetOnsets = OpeningDyadQuartets.onsets(score);
            eighthRelayOnsets = WrittenThreeBeatSpans.eighthRelayOnsets(score);
            restClosedTripletOnsets = WrittenThreeBeatSpans.restClosedTripletOnsets(score);
            restLedEighthBassOnsets = WrittenThreeBeatSpans.restLedEighthBassOnsets(score);
            mixedDupleOnsets = ShortSixteenthMeasure.mixedDupleOnsets(score);
            alternatingTripletOnsets = AlternatingRestLedTriplets.onsets(score);
        }

        private Double get(List<ScoreNoteEvent> notes, TimingKey key) {
            var map = values.get(notes);
            return map == null ? null : map.get(key);
        }

        private double put(List<ScoreNoteEvent> notes, TimingKey key, double value) {
            if (size >= 8192) {
                values.clear();
                size = 0;
            }
            var map = values.computeIfAbsent(notes, ignored -> new java.util.HashMap<>());
            if (map.put(key, value) == null) size++;
            return value;
        }

        private Float leadingInset(List<ScoreNoteEvent> notes, StaffKey key) {
            var map = leadingInsets.get(notes);
            return map == null ? null : map.get(key);
        }

        private float putLeadingInset(List<ScoreNoteEvent> notes, StaffKey key, float value) {
            leadingInsets
                    .computeIfAbsent(notes, ignored -> new java.util.HashMap<>())
                    .put(key, value);
            return value;
        }

        int leadingInsetCalculationCount() {
            return leadingInsetCalculations;
        }

        private ScoreIndex index(List<ScoreNoteEvent> notes) {
            ScoreIndex found = indexes.get(notes);
            if (found != null) return found;
            scoreIndexCalculations++;
            ScoreIndex result = new ScoreIndex(notes);
            indexes.put(notes, result);
            return result;
        }

        private List<ScoreNoteEvent> metrical(List<ScoreNoteEvent> notes) {
            List<ScoreNoteEvent> found = metricalNotes.get(notes);
            if (found != null) return found;
            metricalListCalculations++;
            boolean hasGrace = false;
            for (ScoreNoteEvent note : notes)
                if (grace(note)) {
                    hasGrace = true;
                    break;
                }
            if (!hasGrace) {
                metricalNotes.put(notes, notes);
                return notes;
            }
            List<ScoreNoteEvent> result = new ArrayList<>(notes.size());
            for (ScoreNoteEvent note : notes) if (metricalNote(note)) result.add(note);
            metricalNotes.put(notes, result);
            metricalNotes.put(result, result);
            return result;
        }

        int metricalListCalculationCount() {
            return metricalListCalculations;
        }

        int scoreIndexCalculationCount() {
            return scoreIndexCalculations;
        }

        private List<RhythmGroup> groups(List<ScoreNoteEvent> voice) {
            List<RhythmGroup> found = rhythmGroups.get(voice);
            if (found != null) return found;
            rhythmGroupCalculations++;
            List<RhythmGroup> result = ScoreWrittenAttackClock.buildRhythmGroups(voice);
            if (rhythmGroups.size() >= 8192) rhythmGroups.clear();
            rhythmGroups.put(voice, result);
            return result;
        }

        int rhythmGroupCalculationCount() {
            return rhythmGroupCalculations;
        }

        private boolean independentDuration(ScoreNoteEvent note, List<ScoreNoteEvent> notes) {
            var map = independentDurations.get(notes);
            Boolean found = map == null ? null : map.get(note);
            if (found != null) return found;
            independentDurationCalculations++;
            boolean result = ScoreWrittenVoiceClocks.uncachedIndependentDuration(note, measureVoice(note, notes));
            if (independentDurationCount >= 8192) {
                independentDurations.clear();
                independentDurationCount = 0;
            }
            independentDurations
                    .computeIfAbsent(notes, ignored -> new java.util.IdentityHashMap<>())
                    .put(note, result);
            independentDurationCount++;
            return result;
        }

        int independentDurationCalculationCount() {
            return independentDurationCalculations;
        }

        @Override
        public void close() {
            if (closed) return;
            if (SESSION.get() != this)
                throw new IllegalStateException("Timing sessions must close in nesting order");
            closed = true;
            values.clear();
            leadingInsets.clear();
            metricalNotes.clear();
            indexes.clear();
            rhythmGroups.clear();
            independentDurations.clear();
            systemProfiles.clear();
            if (previous == null) SESSION.remove();
            else SESSION.set(previous);
        }
    }

    public static TimingSession beginTimingSession() {
        return new TimingSession();
    }

    /** Bind proved pair ownership to this snapshot without changing printed note metadata. */
    public static TimingSession beginTimingSession(ScorePageInterpretation score) {
        return new TimingSession(java.util.Objects.requireNonNull(score));
    }

    public static TimingSession beginTimingSession(
            List<ScoreNoteEvent> notes, ScoreTremoloSource source) {
        if (source.noteOrigins().size() != notes.size())
            throw new IllegalArgumentException("Timing source ownership mismatch");
        return new TimingSession(notes, source);
    }

    static double advanceDurationBeats(ScoreNoteEvent note) {
        var session = SESSION.get();
        Double advance = session == null ? null : session.tremoloAdvances.get(note);
        return advance == null ? writtenDurationBeats(note) : advance;
    }

    static final float SAME_ONSET_POSITION = .018f;
    static final float CROSS_STAFF_ONSET_POSITION = .022f;
    static final float MAX_ORDINARY_MEASURE_INSET = .14f;
    static final float LEARNED_INSET_TOLERANCE = .045f;
    static final float MAX_LEARNABLE_MEASURE_INSET = .22f;

    static final class RhythmGroup {
        final float position;
        final List<ScoreNoteEvent> notes = new ArrayList<>();

        RhythmGroup(float position) {
            this.position = position;
        }

        private List<ScoreNoteEvent> attackNotes;
        // Group membership is fixed during timing queries. Reuse symbol evidence,
        // including unknown durations, and invalidate every property if a note is added.
        private int cachedBeams = -1, cachedDots = -1;
        private double cachedWritten;
        private boolean writtenReady, longReady, tupletReady, cachedLong, cachedTuplet;

        void add(ScoreNoteEvent note) {
            notes.add(note);
            attackNotes = null;
            cachedBeams = cachedDots = -1;
            writtenReady = longReady = tupletReady = false;
        }

        List<ScoreNoteEvent> attacks() {
            if (attackNotes == null) {
                List<ScoreNoteEvent> moving = null;
                for (ScoreNoteEvent note : notes)
                    if (!hasIndependentSustain(note)) {
                        if (moving == null) moving = new ArrayList<>(notes.size());
                        moving.add(note);
                    }
                attackNotes = moving == null ? notes : moving;
            }
            return attackNotes;
        }

        int beamCount() {
            if (cachedBeams < 0) cachedBeams = calculateBeamCount();
            return cachedBeams;
        }

        private int calculateBeamCount() {
            int result = 0;
            for (ScoreNoteEvent note : attacks())
                result = Math.max(result, ScoreRhythmGeometry.rhythmicBeamCount(note));
            return result;
        }

        int augmentationDots() {
            if (cachedDots < 0) cachedDots = calculateAugmentationDots();
            return cachedDots;
        }

        private int calculateAugmentationDots() {
            int result = 0;
            for (ScoreNoteEvent note : attacks())
                result = Math.max(result, note.augmentationDots());
            return result;
        }

        double writtenDuration() {
            if (!writtenReady) {
                cachedWritten = calculateWrittenDuration();
                writtenReady = true;
            }
            return cachedWritten;
        }

        private double calculateWrittenDuration() {
            var timing = SESSION.get();
            if (timing != null
                    && attacks().stream().anyMatch(timing.tremoloAdvances::containsKey)) {
                double explicit = 0;
                for (var note : attacks())
                    explicit = Math.max(explicit, advanceDurationBeats(note));
                return explicit;
            }
            int beams = beamCount();
            if (beams > 0 && hasTuplet()) {
                double shortest = Double.POSITIVE_INFINITY;
                for (ScoreNoteEvent note : attacks())
                    if (ScoreRhythmGeometry.rhythmicBeamCount(note) == beams)
                        shortest =
                                Math.min(
                                        shortest,
                                        ScoreRhythmGeometry.durationForBeam(beams, note.augmentationDots())
                                                * note.durationScale());
                return shortest;
            }
            if (beams > 0)
                return ScoreRhythmGeometry.durationForBeam(beams, augmentationDots()) * notes.get(0).durationScale();
            double result = Double.NaN;
            for (ScoreNoteEvent note : attacks()) {
                double written = advanceDurationBeats(note);
                if (Double.isFinite(written))
                    result = Double.isFinite(result) ? Math.max(result, written) : written;
            }
            return result;
        }

        boolean hasReliableLongDuration() {
            if (!longReady) {
                cachedLong = calculateReliableLongDuration();
                longReady = true;
            }
            return cachedLong;
        }

        private boolean calculateReliableLongDuration() {
            for (ScoreNoteEvent note : notes) {
                // The white center of a half/whole head is direct symbol evidence. Horizontal
                // spacing and neighbouring beams must not turn that sustained note into part of
                // a rapid run merely because the engraving happens to leave similar gaps.
                if (note.beamCount() == 0
                        && note.unbeamedDurationBeats() >= ScoreNoteEvent.DURATION_HALF)
                    return true;
            }
            return false;
        }

        boolean hasTuplet() {
            if (!tupletReady) {
                cachedTuplet = calculateHasTuplet();
                tupletReady = true;
            }
            return cachedTuplet;
        }

        private boolean calculateHasTuplet() {
            for (ScoreNoteEvent note : notes) if (note.tupletDivisor() > 1) return true;
            return false;
        }

        boolean contains(ScoreNoteEvent target) {
            return notes.contains(target);
        }
    }

    record MeasureLayout(int measureIndex, float firstPosition, float centerY) {}

    private ScoreNoteTiming() {}

    public static double beatInMeasure(ScoreNoteEvent note, float beatsPerMeasure) {
        if (note == null || !Float.isFinite(note.positionInMeasure())) return 0;
        double safeBeats = Math.max(.125, Math.min(128, beatsPerMeasure));
        double spatialBeat = Math.max(0, Math.min(1, note.positionInMeasure())) * safeBeats;
        return ScoreRhythmGeometry.quantize(spatialBeat, .25);
    }

    public static double absoluteBeat(ScoreNoteEvent note, float beatsPerMeasure) {
        if (note == null) return 0;
        double safeBeats = Math.max(.125, Math.min(128, beatsPerMeasure));
        return Math.max(0, note.measureIndex()) * safeBeats + beatInMeasure(note, beatsPerMeasure);
    }

    static boolean grace(ScoreNoteEvent note) {
        return note != null && (note.articulations() & NoteOrnament.GRACE) != 0;
    }

    private static boolean metricalNote(ScoreNoteEvent note) {
        boolean marked = grace(note);
        if (marked && note.kind() == ScoreNoteEvent.Kind.UNPITCHED)
            throw new IllegalArgumentException(
                    "Unpitched grace ownership requires an explicit realization");
        return !marked;
    }

    private record GracePlayback(
            List<ScoreNoteEvent> metrical,
            ScoreNoteEvent principal,
            int index,
            int attack,
            int count,
            int members,
            boolean trailing,
            boolean bothSides) {
        private GracePlayback {
            if (count > 0 && principal != null && principal.kind() == ScoreNoteEvent.Kind.UNPITCHED)
                throw new IllegalArgumentException(
                        "Unpitched grace ownership requires an explicit realization");
        }
    }

    private static GracePlayback gracePlayback(ScoreNoteEvent target, List<ScoreNoteEvent> notes) {
        if (target == null || notes == null) return null;
        TimingSession session = SESSION.get();
        if (session == null && notes.stream().noneMatch(ScoreNoteTiming::grace)) return null;
        List<ScoreNoteEvent> metrical =
                session == null
                        ? notes.stream().filter(ScoreNoteTiming::metricalNote).toList()
                        : session.metrical(notes);
        if (metrical == notes) return null;
        List<ScoreNoteEvent> prefix = new ArrayList<>();
        ScoreNoteEvent prior = null;
        GracePlayback prefixContext = null;
        for (ScoreNoteEvent note : measureVoice(target, notes)) {
            if (grace(note)) {
                prefix.add(note);
                continue;
            }
            if (!prefix.isEmpty()
                    && (Math.abs(note.positionInMeasure() - target.positionInMeasure())
                                            <= SAME_ONSET_POSITION
                                    && !grace(target)
                            || prefix.contains(target)))
                prefixContext =
                        graceGroup(metrical, note, prefix, target, false);
            prefix.clear();
            prior = note;
        }
        if (!prefix.isEmpty()
                && prior != null
                && (prefix.contains(target) || prior.equals(target))) {
            if (prefixContext != null && prior.equals(target))
                return new GracePlayback(metrical, prior, -1, -1, prefixContext.count, 1, false, true);
            return graceGroup(metrical, prior, prefix, target, true);
        }
        return prefixContext != null
                ? prefixContext
                : new GracePlayback(metrical, null, -1, -1, 0, 1, false, false);
    }

    /** Chord members share a grace attack while retaining distinct source ordinals. */
    private static GracePlayback graceGroup(List<ScoreNoteEvent> metrical, ScoreNoteEvent principal,
            List<ScoreNoteEvent> prefix, ScoreNoteEvent target, boolean trailing) {
        int index = prefix.indexOf(target), attack = -1, count = 0, members = 1;
        for (int first = 0; first < prefix.size(); count++) {
            int end = first + 1;
            while (end < prefix.size() && sameGraceColumn(prefix.get(end - 1), prefix.get(end))) end++;
            if (first <= index && index < end) {
                attack = count;
                members = end - first;
            }
            first = end;
        }
        return new GracePlayback(metrical, principal, index, attack, count, members, trailing, false);
    }

    static boolean sameGraceColumn(ScoreNoteEvent a, ScoreNoteEvent b) {
        return grace(a) && grace(b) && a.measureIndex() == b.measureIndex()
                && a.staffIndex() == b.staffIndex() && a.staffCount() == b.staffCount()
                && a.positionInMeasure() == b.positionInMeasure() && a.staffStep() != b.staffStep()
                && a.beamCount() == b.beamCount() && a.augmentationDots() == b.augmentationDots()
                && a.unbeamedDurationBeats() == b.unbeamedDurationBeats()
                && a.tupletDivisor() == b.tupletDivisor()
                && a.tupletNormalNotes() == b.tupletNormalNotes();
    }

    private static double graceBudget(GracePlayback context, float beats) {
        double principal = resolvedWrittenDurationBeats(context.principal, context.metrical, beats);
        return Double.isFinite(principal) && principal > 0 ? Math.min(.25, principal * .25) : .125;
    }

    /** Written engraving clock; grace values do not consume the principal's metric duration. */
    public record WrittenPlacement(
            double onsetBeats,
            double durationBeats,
            int principalIndex,
            int ordinal,
            boolean afterGrace,
            double stealPercent) {
        public boolean grace() {
            return principalIndex >= 0;
        }
    }

    /** Unknown grace ownership stays unresolved rather than acquiring a geometric beat. */
    public static java.util.Optional<WrittenPlacement> writtenPlacement(
            ScoreNoteEvent target, List<ScoreNoteEvent> notes, float beats) {
        if (target == null || notes == null || !Float.isFinite(beats) || beats <= 0)
            return java.util.Optional.empty();
        if (notes.stream().noneMatch(n -> n == target)) return java.util.Optional.empty();
        TimingSession session = SESSION.get();
        var metrical =
                session == null
                        ? notes.stream().filter(ScoreNoteTiming::metricalNote).toList()
                        : session.metrical(notes);
        GracePlayback context = grace(target) ? gracePlayback(target, notes) : null;
        int principal = -1, ordinal = -1;
        boolean after = false;
        double onset, duration, steal = 0;
        if (grace(target)) {
            if (context == null || context.principal == null || context.index < 0)
                return java.util.Optional.empty();
            for (int i = 0; i < notes.size(); i++)
                if (notes.get(i) == context.principal) {
                    principal = i;
                    break;
                }
            if (principal < 0) return java.util.Optional.empty();
            onset = metricalBeatAfterGrace(context.principal, notes, metrical, beats);
            double principalDuration =
                    resolvedWrittenDurationBeats(context.principal, metrical, beats);
            if (!Double.isFinite(principalDuration) || principalDuration <= 0)
                return java.util.Optional.empty();
            after = context.trailing;
            ordinal = context.index;
            if (after) onset += principalDuration;
            duration = advanceDurationBeats(target);
            steal = 100 * graceBudget(context, beats) / context.count / context.members / principalDuration;
        } else {
            onset = metricalBeatAfterGrace(target, notes, metrical, beats);
            duration = resolvedWrittenDurationBeats(target, metrical, beats);
        }
        if (!Double.isFinite(onset) || onset < 0 || !Double.isFinite(duration) || duration <= 0)
            return java.util.Optional.empty();
        return java.util.Optional.of(
                new WrittenPlacement(onset, duration, principal, ordinal, after, steal));
    }

    private static double metricalBeatAfterGrace(ScoreNoteEvent target,
            List<ScoreNoteEvent> notes, List<ScoreNoteEvent> metrical, float beats) {
        if (target.staffCount() == 1 && notes != metrical) {
            var voice = measureVoice(target, notes);
            if (!voice.isEmpty() && grace(voice.get(0)) && voice.get(0).leadingRestBeats() > 0) {
                double placed = closedGracePrefixBeat(target, voice, measureVoice(target, metrical), beats);
                if (Double.isFinite(placed)) return placed;
            }
        }
        return beatInMeasure(target, metrical, beats);
    }

    /** A printed rest belongs to the entire opening grace group and precedes its principal. */
    private static double closedGracePrefixBeat(ScoreNoteEvent target,
            List<ScoreNoteEvent> voice, List<ScoreNoteEvent> metricVoice, float beats) {
        double time = voice.get(0).leadingRestBeats();
        if (time >= beats || metricVoice.size() < 2) return Double.NaN;
        var first = metricVoice.get(0);
        if (first.leadingRestBeats() != 0 || Math.abs(first.positionInMeasure() - time / beats) > .20f)
            return Double.NaN;
        for (int i = 0; i < voice.size(); i++) {
            var note = voice.get(i);
            if (note.kind() != ScoreNoteEvent.Kind.PITCHED || note.crossStaffBeam()
                    || i > 0 && note.leadingRestBeats() != 0
                    || grace(note) && (note.positionInMeasure() >= first.positionInMeasure()
                            || note.followingRestBeats() != 0)) return Double.NaN;
        }
        var groups = rhythmGroups(metricVoice);
        double onset = Double.NaN;
        for (var group : groups) {
            double written = group.writtenDuration();
            if (!Double.isFinite(written) || written <= 0) return Double.NaN;
            if (group.contains(target)) onset = time;
            time += written + ScoreRhythmGeometry.followingRest(group);
        }
        return Math.abs(time - beats) < .001 ? onset : Double.NaN;
    }

    private static Double sourceThirtySecondOnset(TimingSession timing, ScoreNoteEvent target,
            float beatsPerMeasure) {
        if (timing == null || timing.tremoloAdvances.containsKey(target)) return null;
        if (beatsPerMeasure >= RepeatedTripleRailBass.WRITTEN_SPAN) {
            Double onset = timing.repeatedTripleRailOnsets.get(target);
            if (onset != null) return onset;
        }
        Double onset = timing.opposedThirtySecondOnsets.get(target);
        return onset != null && onset + .125 <= beatsPerMeasure ? onset : null;
    }

    /** Uses written beam/dot values to correct close onsets that spatial spacing compresses. */
    public static double beatInMeasure(
            ScoreNoteEvent target, List<ScoreNoteEvent> notes, float beatsPerMeasure) {
        var sharedFlag = sharedClosingFlagClock(target, notes, beatsPerMeasure);
        if (sharedFlag != null) return sharedFlag.onset();
        if (target == null || notes == null || notes.isEmpty())
            return beatInMeasure(target, beatsPerMeasure);
        TimingSession timing = SESSION.get();
        var bounded = boundedBeamPulse(target, beatsPerMeasure);
        if (bounded != null) return bounded.onset();
        if (timing != null && beatsPerMeasure == 4) {
            if (target == timing.anchoredOpeningQuarter && !timing.tremoloAdvances.containsKey(target)) return 0;
            Double anchored = timing.terminalQuintupletOnsets.get(target);
            if (anchored != null && !timing.tremoloAdvances.containsKey(target)) return anchored;
        }
        if (timing != null && timing.openingDuple != null) {
            Double anchored = timing.openingDuple.beats().get(target);
            if (anchored != null && anchored < beatsPerMeasure) return anchored;
        }
        if (timing != null && beatsPerMeasure == 4 && !timing.tremoloAdvances.containsKey(target)) {
            Double anchored = timing.commonTimeOpeningOnsets.get(target);
            if (anchored != null) return anchored;
        }
        if (timing != null && timing.openingBass != null
                && timing.openingBass.length() <= .78 * beatsPerMeasure) {
            Double anchored = timing.openingBass.beats().get(target);
            if (anchored != null) return anchored;
        }
        Double thirtySecond = sourceThirtySecondOnset(timing, target, beatsPerMeasure);
        if (thirtySecond != null) return thirtySecond;
        if (timing != null && beatsPerMeasure >= RepeatedTripleRailBass.WRITTEN_SPAN) {
            Double anchored = timing.dottedLedgerClock.onsets().get(target);
            if (anchored != null) return anchored;
        }
        if (timing != null && beatsPerMeasure >= RestLedEighthChords.SPAN) {
            Double anchored = timing.restLedEighthChordOnsets.get(target);
            if (anchored != null) return anchored;
        }
        if (timing != null && beatsPerMeasure >= RestLedMixedBeamRun.SPAN) {
            Double anchored = timing.restLedMixedBeamOnsets.get(target);
            if (anchored != null) return anchored;
        }
        if (timing != null && beatsPerMeasure >= 1.25f) {
            Double anchored = timing.opposedOpeningChordOnsets.get(target);
            if (anchored != null) return anchored;
        }
        if (timing != null && beatsPerMeasure >= RepeatedTripleRailBass.WRITTEN_SPAN) {
            Double anchored = timing.opposedDottedEighthOnsets.get(target);
            if (anchored != null) return anchored;
        }
        if (timing != null && beatsPerMeasure >= 3) {
            Double anchored = timing.counterStaffOnsets.get(target);
            if (anchored != null && !timing.tremoloAdvances.containsKey(target)) return anchored;
        }
        if (timing != null && beatsPerMeasure >= 2) {
            Double anchored = timing.shortSixteenthOnsets.get(target);
            if (anchored == null) anchored = timing.mixedDupleOnsets.get(target);
            if (anchored == null && beatsPerMeasure == 2) anchored = timing.openingDyadQuartetOnsets.get(target);
            if (anchored != null && !timing.tremoloAdvances.containsKey(target)) return anchored;
        }
        if (timing != null && beatsPerMeasure == 3) {
            Double anchored = timing.alternatingTripletOnsets.get(target);
            if (anchored == null) anchored = timing.restClosedTripletOnsets.get(target);
            if (anchored == null) anchored = timing.eighthRelayOnsets.get(target);
            if (anchored == null) anchored = timing.restLedEighthBassOnsets.get(target);
            if (anchored != null && !timing.tremoloAdvances.containsKey(target)) return anchored;
        }
        var earlierEndpoint = timing == null ? null : timing.tremoloPredecessors.get(target);
        if (earlierEndpoint != null && !timing.tremoloPredecessors.containsKey(earlierEndpoint)
                && measureVoice(target, notes).contains(earlierEndpoint)) {
            // A validated pair shares one span. Engraved spacing alone cannot insert silence
            // between its two endpoints.
            double onset = beatInMeasure(earlierEndpoint, notes, beatsPerMeasure)
                    + advanceDurationBeats(earlierEndpoint);
            if (onset + advanceDurationBeats(target) <= beatsPerMeasure + 1e-7) return onset;
        }
        GracePlayback grace = gracePlayback(target, notes);
        if (grace != null) {
            if (grace.principal == null)
                return metricalBeatAfterGrace(target, notes, grace.metrical, beatsPerMeasure);
            double onset = metricalBeatAfterGrace(grace.principal, notes, grace.metrical, beatsPerMeasure);
            double budget = graceBudget(grace, beatsPerMeasure);
            if (grace.trailing) {
                if (grace.index < 0) return onset;
                double duration =
                        resolvedWrittenDurationBeats(
                                grace.principal, grace.metrical, beatsPerMeasure);
                return onset + duration - budget + budget * grace.attack / grace.count;
            }
            return onset + (grace.index < 0 ? budget : budget * grace.attack / grace.count);
        }
        double safeBeats = Math.max(.125, Math.min(128, beatsPerMeasure));
        var sixteenths = opposedSixteenthPlacement(target, notes, safeBeats);
        if (sixteenths != null) return sixteenths.onset();
        var opposedGrid = restLedSixteenthPlacement(target, notes, safeBeats);
        if (opposedGrid != null) return opposedGrid.onset();
        var repeated = repeatedRhythm(target, notes, safeBeats);
        if (repeated != null) return repeated.onset();
        if (hasIndependentSustain(target)
                && target.leadingRestBeats() == 0
                && (target.positionInMeasure() <= MAX_LEARNABLE_MEASURE_INSET
                        || measureVoice(target, notes).stream()
                                .noneMatch(
                                        n ->
                                                n.positionInMeasure()
                                                        < target.positionInMeasure()
                                                                - SAME_ONSET_POSITION))
                && Math.abs(advanceDurationBeats(target) - safeBeats) < .001) return 0;
        if (safeBeats == 3 && target.staffCount() == 2) {
            var measure = measureNotes(target, notes);
            var opposedBass = WrittenThreeBeatSpans.opposedBassBar(measure);
            if (opposedBass != null) {
                double onset = opposedBass.onset(target);
                if (Double.isFinite(onset)) return onset;
            }
            if (target.staffIndex() == 1) {
                var dottedDyadBass = WrittenThreeBeatSpans.dottedDyadBassBar(measure);
                if (dottedDyadBass != null) {
                    double onset = dottedDyadBass.onset(target);
                    if (Double.isFinite(onset)) return onset;
                }
                var quarterBass = WrittenThreeBeatSpans.opposedQuarterBass(measure);
                if (quarterBass != null) {
                    double onset = quarterBass.onset(target);
                    if (Double.isFinite(onset)) return onset;
                }
            }
            var halfChord = WrittenThreeBeatSpans.splitHalfChordBar(measure);
            if (halfChord != null) {
                double onset = halfChord.onset(target);
                if (Double.isFinite(onset)) return onset;
            }
        }
        var parallelTriplets =
                ParallelTripletClock.find(target, measureNotes(target, notes), safeBeats);
        if (parallelTriplets != null) {
            double onset = parallelTriplets.onset(target, measureNotes(target, notes));
            if (Double.isFinite(onset)) return onset;
        }
        List<ScoreNoteEvent> crossStaff = ScoreCrossStaffClock.crossStaffPhrase(target, notes, safeBeats);
        if (!crossStaff.isEmpty()) {
            double onset = 0;
            float tolerance = crossStaffOnsetTolerance(crossStaff, safeBeats);
            for (int i = 0; i < crossStaff.size(); ) {
                ScoreNoteEvent first = crossStaff.get(i);
                int next = i;
                double advance = Double.POSITIVE_INFINITY;
                while (next < crossStaff.size()
                        && Math.abs(
                                        crossStaff.get(next).positionInMeasure()
                                                - first.positionInMeasure())
                                <= tolerance) {
                    ScoreNoteEvent note = crossStaff.get(next++);
                    if (note.equals(target)
                            || hasIndependentSustain(target)
                                    && Math.abs(
                                                    note.positionInMeasure()
                                                            - target.positionInMeasure())
                                            <= tolerance) return onset;
                    advance = Math.min(advance, ScoreCrossStaffClock.crossStaffDuration(note, crossStaff, safeBeats));
                }
                onset += advance;
                i = next;
            }
        }
        double voiceOnset = voiceBeatInMeasure(target, notes, safeBeats);
        return ScoreCrossStaffAttackClock.alignedCrossStaffOnset(target, notes, safeBeats, voiceOnset);
    }


    /** A printed sixteenth rest and opposed stems can prove the complete four-beat attack grid. */
    private static OpposedSixteenthVoice.Placement restLedSixteenthPlacement(
            ScoreNoteEvent target, List<ScoreNoteEvent> notes, double beats) {
        if (target == null || notes == null || beats != 4) return null;
        var voice = measureVoice(target, notes);
        var session = SESSION.get();
        var placements = session == null ? OpposedSixteenthVoice.restLedSixteenthClock(voice)
                : session.restLedSixteenths.computeIfAbsent(voice, OpposedSixteenthVoice::restLedSixteenthClock);
        return placements.get(target);
    }

    private static OpposedSixteenthVoice.Placement opposedSixteenthPlacement(
            ScoreNoteEvent target, List<ScoreNoteEvent> notes, double beats) {
        if (target == null || notes == null || beats != 2 || target.staffCount() != 2)
            return null;
        var voice = measureVoice(target, notes);
        var session = SESSION.get();
        return session == null ? opposedSixteenthClock(voice).get(target)
                : session.opposedSixteenths.computeIfAbsent(voice, ScoreNoteTiming::opposedSixteenthClock).get(target);
    }

    private static java.util.Map<ScoreNoteEvent, OpposedSixteenthVoice.Placement> opposedSixteenthClock(
            List<ScoreNoteEvent> voice) {
        if (voice.isEmpty()) return java.util.Map.of();
        if (voice.get(0).staffIndex() == 1) {
            var clock = OpposedSixteenthVoice.find(voice);
            return clock == null ? OpposedRestLedDuple.bassPlacements(voice) : clock.placements();
        }
        var flagged = OpposedSixteenthVoice.eighthQuarterOverQuartets(voice, false);
        if (flagged != null) return flagged.placements();
        var clock = OpposedSixteenthVoice.eighthsOverSixteenths(voice);
        if (clock == null) {
            var ending = OpposedSixteenthVoice.eighthAroundQuarter(voice, -1);
            return ending == null ? java.util.Map.of() : ending.downstemPlacements();
        }
        var placements = new java.util.IdentityHashMap<ScoreNoteEvent, OpposedSixteenthVoice.Placement>();
        for (var note : voice) placements.put(note, clock.placement(note));
        return placements;
    }


    /** Builds the rhythmic clock for one staff without recursively applying cross-staff anchors. */
    static double voiceBeatInMeasure(
            ScoreNoteEvent target, List<ScoreNoteEvent> notes, double safeBeats) {
        var session = SESSION.get();
        if (session == null) return ScoreWrittenAttackClock.uncachedVoiceBeat(target, notes, safeBeats);
        var key = new TimingKey(target, safeBeats, 0, false);
        Double found = session.get(notes, key);
        return found != null
                ? found
                : session.put(notes, key, ScoreWrittenAttackClock.uncachedVoiceBeat(target, notes, safeBeats));
    }

    static double candidateCrossStaffOnset(
            ScoreNoteEvent target,
            List<ScoreNoteEvent> allNotes,
            double beatsPerMeasure,
            double voiceOnset) {
        var session = SESSION.get();
        if (session == null)
            return ScoreCrossStaffAttackClock.uncachedCrossStaffCandidate(target, allNotes, beatsPerMeasure, voiceOnset);
        var key = new TimingKey(target, beatsPerMeasure, voiceOnset, true);
        Double found = session.get(allNotes, key);
        return found != null
                ? found
                : session.put(
                        allNotes,
                        key,
                        ScoreCrossStaffAttackClock.uncachedCrossStaffCandidate(target, allNotes, beatsPerMeasure, voiceOnset));
    }

    /** Corrects one missing or over-counted beam inside an otherwise even written run. */
    public static double resolvedWrittenDurationBeats(
            ScoreNoteEvent target, List<ScoreNoteEvent> notes) {
        return resolvedWrittenDurationBeats(target, notes, Float.NaN);
    }

    public static double resolvedWrittenDurationBeats(
            ScoreNoteEvent target, List<ScoreNoteEvent> notes, float beatsPerMeasure) {
        if (notes != null && ScoreWrittenVoiceClocks.sharedOpeningFlagCandidate(target)
                && ScoreWrittenVoiceClocks.sharedOpeningFlagDuration(target, measureVoice(target, notes)))
            return advanceDurationBeats(target);
        var sharedFlag = sharedClosingFlagClock(target, notes, beatsPerMeasure);
        if (sharedFlag != null) return sharedFlag.duration();
        var bounded = boundedBeamPulse(target, beatsPerMeasure);
        if (bounded != null) return bounded.duration();
        var pairedSession = SESSION.get();
        if (pairedSession != null && beatsPerMeasure == 4 && target != null && target == pairedSession.anchoredOpeningQuarter
                && !pairedSession.tremoloAdvances.containsKey(target)) return 1;
        if (pairedSession != null && beatsPerMeasure == 4
                && pairedSession.terminalQuintupletOnsets.containsKey(target)
                && !pairedSession.tremoloAdvances.containsKey(target)) return TerminalQuintuplet.WRITTEN_DURATION;
        if (pairedSession != null && pairedSession.openingDuple != null
                && Double.isFinite(pairedSession.openingDuple.pickup())
                && pairedSession.openingDuple.beats().containsKey(target))
            return pairedSession.openingDuple.pickup();
        if (pairedSession != null && beatsPerMeasure >= RestLedEighthChords.SPAN
                && pairedSession.restLedEighthChordOnsets.containsKey(target)) return .5;
        if (sourceThirtySecondOnset(pairedSession, target, beatsPerMeasure) != null)
            return target.crossStaffBeam() ? writtenDurationBeats(target) : .125;
        if (pairedSession != null && beatsPerMeasure >= RepeatedTripleRailBass.WRITTEN_SPAN) {
            Double duration = pairedSession.dottedLedgerClock.sharedDurations().get(target);
            if (duration != null) return duration;
        }
        if (pairedSession != null && beatsPerMeasure >= 3
                && pairedSession.counterStaffOnsets.containsKey(target)
                && !pairedSession.tremoloAdvances.containsKey(target)) return writtenDurationBeats(target);
        if (pairedSession != null && beatsPerMeasure >= 2 && pairedSession.mixedDupleOnsets.containsKey(target)
                && !pairedSession.tremoloAdvances.containsKey(target)) return writtenDurationBeats(target);
        if (pairedSession != null && beatsPerMeasure == 3
                && pairedSession.restClosedTripletOnsets.containsKey(target)
                && !pairedSession.tremoloAdvances.containsKey(target)) return writtenDurationBeats(target);
        if (pairedSession != null && beatsPerMeasure == 3 && pairedSession.eighthRelayOnsets.containsKey(target)
                && !pairedSession.tremoloAdvances.containsKey(target)) return .5;
        if (pairedSession != null && beatsPerMeasure == 3
                && pairedSession.alternatingTripletOnsets.containsKey(target)
                && !pairedSession.tremoloAdvances.containsKey(target)) return writtenDurationBeats(target);
        if (pairedSession != null && pairedSession.tremoloAdvances.containsKey(target))
            return pairedSession.tremoloAdvances.get(target);
        GracePlayback grace = gracePlayback(target, notes);
        if (grace != null) {
            if (grace.principal == null)
                return resolvedWrittenDurationBeats(target, grace.metrical, beatsPerMeasure);
            double budget = graceBudget(grace, beatsPerMeasure);
            return grace.index < 0
                    ? resolvedWrittenDurationBeats(target, grace.metrical, beatsPerMeasure)
                            - budget * (grace.bothSides ? 2 : 1)
                    : budget / grace.count;
        }
        var sixteenths = opposedSixteenthPlacement(target, notes, beatsPerMeasure);
        if (sixteenths != null) return sixteenths.duration();
        var opposedGrid = restLedSixteenthPlacement(target, notes, beatsPerMeasure);
        if (opposedGrid != null) return opposedGrid.duration();
        if (beatsPerMeasure == 2 && target != null && notes != null && target.staffCount() == 2
                && target.staffIndex() == 0 && target.beamCount() == 1 && target.positionInMeasure() <= .20f) {
            var rhythm = OpposedSixteenthVoice.eighthAroundQuarter(measureVoice(target, notes));
            if (rhythm != null && rhythm.opening().equals(target)) return .5;
        }
        var repeated = repeatedRhythm(target, notes, beatsPerMeasure);
        if (repeated != null) return repeated.duration();
        if (target != null && notes != null && Float.isFinite(beatsPerMeasure)) {
            var parallelTriplets =
                    ParallelTripletClock.find(target, measureNotes(target, notes), beatsPerMeasure);
            if (parallelTriplets != null) return parallelTriplets.duration(target);
        }
        // A hollow notehead may share an onset/staff with a faster independent voice.
        // Group rhythm repairs describe the attack clock, not that note's sounding length.
        if (target != null && notes != null && Float.isFinite(beatsPerMeasure)) {
            var groups = rhythmGroups(measureVoice(target, notes));
            double[] dotted = ScoreRhythmGeometry.repeatedDottedSixteenths(groups, beatsPerMeasure);
            if (dotted != null)
                for (int i = 0; i < groups.size(); i++)
                    if (groups.get(i).contains(target)) return dotted[i];
        }
        if (beatsPerMeasure == 3 && target != null && target.staffCount() == 2 && notes != null) {
            var halfChord = WrittenThreeBeatSpans.splitHalfChordBar(measureNotes(target, notes));
            if (halfChord != null && Double.isFinite(halfChord.onset(target))) return writtenDurationBeats(target);
        }
        if (hasIndependentDuration(target, notes)) return advanceDurationBeats(target);
        if (target == null || notes == null || notes.isEmpty()) return advanceDurationBeats(target);
        List<ScoreNoteEvent> phrase = ScoreCrossStaffClock.crossStaffPhrase(target, notes, beatsPerMeasure);
        if (!phrase.isEmpty()) return ScoreCrossStaffClock.crossStaffDuration(target, phrase, beatsPerMeasure);
        List<RhythmGroup> groups = rhythmGroups(measureVoice(target, notes));
        double safeBeats =
                Float.isFinite(beatsPerMeasure)
                        ? Math.max(.125, Math.min(128, beatsPerMeasure))
                        : Double.NaN;
        if (ScoreWrittenVoiceClocks.parallelWrittenClock(groups, safeBeats) != null) return advanceDurationBeats(target);
        if (ScoreRhythmGeometry.completePrintedRestRhythm(groups, safeBeats)
                || ScoreWrittenVoiceClocks.sharedShortRestRhythm(target, notes, groups, safeBeats))
            return advanceDurationBeats(target);
        double[] durations = ScoreRhythmGeometry.implicitDottedTripletDurations(groups, safeBeats);
        if (durations == null) durations = ScoreWrittenDurationRepair.stabilizedDurations(groups, safeBeats);
        for (int index = 0; index < groups.size(); index++)
            if (groups.get(index).contains(target)) return durations[index];
        return advanceDurationBeats(target);
    }

    public static boolean hasIndependentSustain(ScoreNoteEvent note) {
        return note != null
                && note.beamCount() == 0
                && note.unbeamedDurationBeats() >= ScoreNoteEvent.DURATION_HALF;
    }

    /** Mixed written values at one chord onset prove parallel voices on this stave.
     * Their quarter notes may overlap the other voice's eighth-note attacks too. */
    public static boolean hasIndependentDuration(
            ScoreNoteEvent note, List<ScoreNoteEvent> notes, float beats) {
        return hasIndependentDuration(note, notes)
                || note != null && notes != null && note.staffCount() == 2 && Float.isFinite(beats)
                        && ParallelTripletClock.provesIndependentCrossedVoices(
                                note, measureNotes(note, notes), beats);
    }

    public static boolean hasIndependentDuration(ScoreNoteEvent note, List<ScoreNoteEvent> notes) {
        if (hasIndependentSustain(note)) return true;
        if (note == null || notes == null) return false;
        // A physical opposed-stem beam carries one voice between staves. Faster
        // attacks on the destination stave do not shorten its written duration.
        if (note.crossStaffBeam() && CrossStaffBeamDetector.opposedSingleBeamValue(note))
            for (ScoreNoteEvent other : notes)
                if (other != note
                        && other.crossStaffBeam()
                        && CrossStaffBeamDetector.opposedSingleBeamPair(note, other)) return true;
        // Every check below is confined to this bar/staff. Reuse the session index
        // instead of rescanning the whole piece (including a nested all-note scan).
        TimingSession session = SESSION.get();
        return session == null
                ? ScoreWrittenVoiceClocks.uncachedIndependentDuration(note, measureVoice(note, notes))
                : session.independentDuration(note, notes);
    }

    private static boolean uncachedIndependentDuration(
            ScoreNoteEvent note, List<ScoreNoteEvent> notes) {
        if (note.beamCount() > 0 && hasRepeatedDottedVoice(rhythmGroups(notes))) return true;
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
                        && advanceDurationBeats(b) < advanceDurationBeats(a)) return true;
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
                            && advanceDurationBeats(moving) < advanceDurationBeats(dotted)
                            && independentVoiceOnset(dotted, moving, voice)) different = true;
                }
            }
            if (different && ++mixed >= 2) return true;
        }
        return false;
    }

    /** Sounding length belongs to each voice. The shortest coincident value advances
     * the moving attack clock only when every symbol/rest exactly fills this meter. */
    private static double[] parallelWrittenClock(List<RhythmGroup> groups, double beats) {
        if (!Double.isFinite(beats) || !hasRepeatedDottedVoice(groups)) return null;
        double[] result = new double[groups.size()];
        double total = ScoreRhythmGeometry.leadingRest(groups);
        for (int i = 0; i < groups.size(); i++) {
            double shortest = Double.POSITIVE_INFINITY;
            for (ScoreNoteEvent note : groups.get(i).notes)
                shortest = Math.min(shortest, advanceDurationBeats(note));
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
                    && !grace(n)) positions.add(n.positionInMeasure());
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

    /** Only a proved beam bridge and a complete single phrase can share a cross-staff clock.
     * Parallel voices, chords, sustained melody and rests keep their independent timing. */
    private static List<ScoreNoteEvent> crossStaffPhrase(
            ScoreNoteEvent target, List<ScoreNoteEvent> notes, double beats) {
        if (target.staffCount() != 2 || !Double.isFinite(beats)) return List.of();
        List<ScoreNoteEvent> phrase = new ArrayList<>();
        int bridges = 0;
        for (ScoreNoteEvent note : measureNotes(target, notes)) {
            // A held melody/bass is a separate voice; it does not break a proved moving beam.
            if (hasIndependentSustain(note)) continue;
            if (note.followingRestBeats() > 0 || note.leadingRestBeats() > 0) return List.of();
            phrase.add(note);
            if (note.crossStaffBeam()) bridges++;
        }
        if (bridges < 2 || phrase.size() < 3) return List.of();
        phrase.sort(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure));
        if (phrase.get(0).positionInMeasure() > .22f) return List.of();
        double sum = crossStaffClockBeats(phrase, beats);
        if (Double.isFinite(sum) && Math.abs(sum - beats) < .03125) return phrase;
        if (implicitCrossStaffTriplets(phrase, beats)) return phrase;
        // An overlapping dotted held head can contaminate the first moving head's dot/beam.
        // Accept exactly one repair only when the beam, adjacent slots, and total bar agree.
        ScoreNoteEvent first = phrase.get(0), next = phrase.get(1);
        double gap = next.positionInMeasure() - first.positionInMeasure();
        double following = phrase.get(2).positionInMeasure() - next.positionInMeasure();
        if (next.beamCount() > 0
                && first.beamCount() <= next.beamCount()
                && first.tupletDivisor() == next.tupletDivisor()
                && first.tupletNormalNotes() == next.tupletNormalNotes()
                && gap >= following * .75
                && gap <= following * 1.32) {
            double repaired = ScoreRhythmGeometry.durationForBeam(ScoreRhythmGeometry.rhythmicBeamCount(next), 0) * first.durationScale();
            if (Double.isFinite(sum)
                    && Math.abs(sum - advanceDurationBeats(first) + repaired - beats) < .03125)
                return phrase;
        }
        return List.of();
    }

    /** Coincident voices share an attack; the shorter value advances the moving line. */
    /** Opposed head sides can place a printed pair farther apart than ordinary chord heads. */
    static final float CROSS_STAFF_SIXTEENTH_PAIR = .043f;

    private static float crossStaffOnsetTolerance(List<ScoreNoteEvent> phrase, double beats) {
        if (beats != 2 || phrase.size() != 16) return SAME_ONSET_POSITION;
        for (int i = 0; i < 8; i++) {
            var a = phrase.get(i * 2);
            var b = phrase.get(i * 2 + 1);
            var high = a.pageY() < b.pageY() ? a : b;
            var low = high == a ? b : a;
            boolean crossed = i % 4 == 1;
            if (high.crossStaffBeam() != crossed || low.crossStaffBeam()
                    || high.staffIndex() != (crossed ? 1 : 0) || low.staffIndex() != 1
                    || high.stemDirection() != 1 || low.stemDirection() != -1
                    || advanceDurationBeats(high) != .25 || advanceDurationBeats(low) != .25
                    || b.positionInMeasure() - a.positionInMeasure() > CROSS_STAFF_SIXTEENTH_PAIR
                    || i > 0 && a.positionInMeasure() - phrase.get(i * 2 - 2).positionInMeasure() < .065f)
                return SAME_ONSET_POSITION;
        }
        return CROSS_STAFF_SIXTEENTH_PAIR;
    }

    private static double crossStaffClockBeats(List<ScoreNoteEvent> phrase, double beats) {
        float tolerance = crossStaffOnsetTolerance(phrase, beats);
        double total = 0;
        for (int i = 0; i < phrase.size(); ) {
            float position = phrase.get(i).positionInMeasure();
            double advance = Double.POSITIVE_INFINITY;
            do {
                advance = Math.min(advance, advanceDurationBeats(phrase.get(i++)));
            } while (i < phrase.size()
                    && Math.abs(phrase.get(i).positionInMeasure() - position)
                            <= tolerance);
            total += advance;
        }
        return total;
    }

    private static double crossStaffDuration(
            ScoreNoteEvent note, List<ScoreNoteEvent> phrase, double beats) {
        if (implicitCrossStaffTriplets(phrase, beats)) return advanceDurationBeats(note) * 2 / 3;
        double sum = crossStaffClockBeats(phrase, beats);
        if (note.equals(phrase.get(0)) && Math.abs(sum - beats) >= .03125)
            return advanceDurationBeats(note) + beats - sum;
        return advanceDurationBeats(note);
    }

    private static boolean implicitCrossStaffTriplets(List<ScoreNoteEvent> phrase, double beats) {
        List<RhythmGroup> groups = rhythmGroups(phrase);
        double[] values = new double[groups.size()];
        for (int i = 0; i < values.length; i++) values[i] = groups.get(i).writtenDuration();
        return ScoreRhythmGeometry.implicitTriplets(groups, values, beats, true);
    }

    public static double absoluteBeat(
            ScoreNoteEvent note, List<ScoreNoteEvent> notes, float beatsPerMeasure) {
        if (note == null) return 0;
        double safeBeats = Math.max(.125, Math.min(128, beatsPerMeasure));
        return Math.max(0, note.measureIndex()) * safeBeats
                + beatInMeasure(note, notes, beatsPerMeasure);
    }

    /** Quarter-note beats encoded by flags/beams and one or two augmentation dots. */
    public static double writtenDurationBeats(ScoreNoteEvent note) {
        if (note == null) return Double.NaN;
        double base =
                ScoreRhythmGeometry.rhythmicBeamCount(note) > 0
                        ? 1.0 / (1 << ScoreRhythmGeometry.rhythmicBeamCount(note))
                        : note.unbeamedDurationBeats() > 0
                                ? note.unbeamedDurationBeats()
                                : note.augmentationDots() > 0 ? 1.0 : Double.NaN;
        if (!Double.isFinite(base)) return Double.NaN;
        return base * ScoreRhythmGeometry.dotMultiplier(note.augmentationDots()) * note.durationScale();
    }

    private record RepeatedRhythm(double onset, double duration) {}

    /** Two adjacent complete readings can repair a clipped secondary beam and opening rest. */
    private static RepeatedRhythm repeatedRhythm(
            ScoreNoteEvent target, List<ScoreNoteEvent> notes, double beats) {
        if (target == null || notes == null || beats != 4 || target.staffCount() != 1) return null;
        var bar = measureVoice(target, notes);
        if (bar.size() < 5 || bar.size() > 16 || bar.get(0).leadingRestBeats() != 0
                || !bar.get(bar.size() - 1).tiedFromPrevious()) return null;
        int repairedIndex = -1;
        for (int offset = 1; offset <= 2; offset++) {
            var reference = measureVoice(target.measureIndex() + offset, target, notes);
            if (reference.size() != bar.size() || reference.get(0).leadingRestBeats() != .25f
                    || Math.abs(reference.get(0).positionInMeasure()
                            - bar.get(0).positionInMeasure()) > .035f) return null;
            double total = .25;
            int missingBeam = -1;
            for (int i = 0; i < bar.size(); i++) {
                var actual = bar.get(i);
                var model = reference.get(i);
                if (!metricalNote(actual) || !metricalNote(model)
                        || actual.tupletDivisor() != 1 || model.tupletDivisor() != 1
                        || actual.augmentationDots() != model.augmentationDots()
                        || actual.tiedFromPrevious() != model.tiedFromPrevious()
                        || actual.followingRestBeats() != 0 || model.followingRestBeats() != 0
                        || (i != 0 && (actual.leadingRestBeats() != 0 || model.leadingRestBeats() != 0)))
                    return null;
                double value = writtenDurationBeats(model);
                if (actual.beamCount() != model.beamCount() || writtenDurationBeats(actual) != value) {
                    if (missingBeam >= 0 || actual.beamCount() != 1 || model.beamCount() != 2
                            || writtenDurationBeats(actual) != .5 || value != .25) return null;
                    missingBeam = i;
                }
                if (i > 0) {
                    float gap = actual.positionInMeasure() - bar.get(i - 1).positionInMeasure();
                    float referenceGap = model.positionInMeasure() - reference.get(i - 1).positionInMeasure();
                    if (gap < .04f || Math.abs(gap - referenceGap) > .015f) return null;
                }
                total += value;
            }
            if (missingBeam < 0 || Math.abs(total - beats) > .001
                    || offset == 2 && repairedIndex != missingBeam) return null;
            repairedIndex = missingBeam;
        }
        double onset = .25;
        for (int i = 0; i < bar.size(); i++) {
            var note = bar.get(i);
            double duration = i == repairedIndex ? .25 : writtenDurationBeats(note);
            if (note.equals(target)) return new RepeatedRhythm(onset, duration);
            onset += duration;
        }
        return null;
    }

    private record SharedFlagPlacement(double onset, double duration) {}

    /** The dotted eighth closes compound triple time while its shared sixteenth begins the last pulse. */
    private static SharedFlagPlacement sharedClosingFlagClock(ScoreNoteEvent target,
            List<ScoreNoteEvent> notes, double beats) {
        if (target == null || notes == null || beats != 2.25 || target.staffCount() != 2
                || target.staffIndex() != 0 || target.positionInMeasure() < .60f
                || !ordinarySharedVoiceValue(target)) return null;
        var voice = measureVoice(target, notes);
        for (var flag : voice) {
            float position = flag.positionInMeasure();
            if (position < .60f || position > .74f || flag.beamCount() != 1 || flag.stemDirection() != -1
                    || flag.augmentationDots() != 1 || flag.staffStep() < -5 || flag.staffStep() > -3
                    || !ordinarySharedVoiceValue(flag)) continue;
            ScoreNoteEvent shared = null, following = null;
            for (var beam : voice) {
                if (beam.beamCount() != 2 || beam.stemDirection() != 1 || beam.augmentationDots() != 0
                        || !ordinarySharedVoiceValue(beam)) continue;
                float spacing = beam.positionInMeasure() - position;
                if (spacing == 0 && beam.pageY() == flag.pageY() && beam.staffStep() == flag.staffStep()
                        && beam.clefBottomDiatonic() == flag.clefBottomDiatonic()
                        && beam.writtenAccidental() == flag.writtenAccidental()
                        && beam.octaveShift() == flag.octaveShift()) shared = beam;
                if (spacing >= .07f && spacing <= .16f
                        && (following == null || beam.positionInMeasure() < following.positionInMeasure()))
                    following = beam;
            }
            if (shared == null || following == null) continue;
            double start = beats - advanceDurationBeats(flag);
            if (target == flag || target == shared) return new SharedFlagPlacement(start, advanceDurationBeats(target));
            if (target == following) return new SharedFlagPlacement(start + advanceDurationBeats(shared), .25);
        }
        return null;
    }

    private static boolean ordinarySharedVoiceValue(ScoreNoteEvent note) {
        return note.kind() == ScoreNoteEvent.Kind.PITCHED && note.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && note.beamCount() > 0 && note.unbeamedDurationBeats() == 0 && note.tupletDivisor() == 1
                && !note.crossStaffBeam() && note.leadingRestBeats() == 0 && note.followingRestBeats() == 0
                && !note.tiedFromPrevious() && note.boundaryTies() == 0 && note.articulations() == 0;
    }

    static List<ScoreNoteEvent> measureVoice(
            ScoreNoteEvent target, List<ScoreNoteEvent> notes) {
        return measureVoice(target.measureIndex(), target, notes);
    }

    static List<ScoreNoteEvent> measureVoice(
            int measureIndex, ScoreNoteEvent target, List<ScoreNoteEvent> notes) {
        TimingSession session = SESSION.get();
        if (session != null)
            return session.index(notes)
                    .voices
                    .getOrDefault(
                            new MeasureStaffKey(
                                    measureIndex,
                                    target.staffIndex(),
                                    target.staffCount()),
                            List.of());
        List<ScoreNoteEvent> voice = new ArrayList<>();
        for (ScoreNoteEvent note : notes)
            if (note != null
                    && note.measureIndex() == measureIndex
                    && note.staffIndex() == target.staffIndex()
                    && note.staffCount() == target.staffCount()) voice.add(note);
        voice.sort(
                Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure)
                        .thenComparingInt(ScoreNoteEvent::staffStep));
        return voice;
    }

    static List<ScoreNoteEvent> measureNotes(
            ScoreNoteEvent target, List<ScoreNoteEvent> notes) {
        TimingSession session = SESSION.get();
        if (session != null)
            return session.index(notes)
                    .measures
                    .getOrDefault(
                            new MeasureKey(target.measureIndex(), target.staffCount()), List.of());
        List<ScoreNoteEvent> result = new ArrayList<>();
        for (ScoreNoteEvent note : notes)
            if (note != null
                    && note.measureIndex() == target.measureIndex()
                    && note.staffCount() == target.staffCount()) result.add(note);
        return result;
    }

    static List<RhythmGroup> rhythmGroups(List<ScoreNoteEvent> voice) {
        TimingSession session = SESSION.get();
        return session == null ? ScoreWrittenAttackClock.buildRhythmGroups(voice) : session.groups(voice);
    }

    static boolean hasImplicitDottedTriplet(
            ScoreNoteEvent note, List<ScoreNoteEvent> notes, float beats) {
        if (grace(note) || note.beamCount() == 0 || note.tupletDivisor() != 1) return false;
        List<RhythmGroup> groups = rhythmGroups(measureVoice(note, notes));
        return ScoreRhythmGeometry.implicitDottedTripletDurations(groups, beats) != null;
    }

    /**
     * The first measure on a new printed system can retain clef/key/time-signature width.
     * Learn that shared horizontal shift from the page's systems and remove only the header;
     * extra distance beyond it remains available for a real leading rest.
     */
    static float systemHeaderShift(ScoreNoteEvent target, List<ScoreNoteEvent> allNotes) {
        TimingSession session = SESSION.get();
        StaffKey staffKey = new StaffKey(target.staffIndex(), target.staffCount());
        if (session != null) {
            var profiles =
                    session.systemProfiles.computeIfAbsent(
                            allNotes, ignored -> new java.util.HashMap<>());
            SystemProfile profile = profiles.get(staffKey);
            if (profile == null) {
                profile =
                        ScoreSystemGeometry.systemProfile(
                                session.index(allNotes).staves.getOrDefault(staffKey, List.of()));
                profiles.put(staffKey, profile);
            }
            return profile.openingMeasures().contains(target.measureIndex()) ? profile.shift() : 0;
        }
        List<ScoreNoteEvent> sameStaff = new ArrayList<>();
        for (ScoreNoteEvent note : allNotes)
            if (note != null
                    && note.staffIndex() == target.staffIndex()
                    && note.staffCount() == target.staffCount()
                    && Float.isFinite(note.positionInMeasure())
                    && Float.isFinite(note.pageY())) sameStaff.add(note);
        sameStaff.sort(
                Comparator.comparingInt(ScoreNoteEvent::measureIndex)
                        .thenComparingDouble(ScoreNoteEvent::positionInMeasure));
        SystemProfile profile = ScoreSystemGeometry.systemProfile(sameStaff);
        return profile.openingMeasures().contains(target.measureIndex()) ? profile.shift() : 0;
    }

    /** Lower-quartile first-note position estimates normal barline padding without allowing
     * measures that genuinely begin with rests to pull the learned inset to the right. */
    static float learnedLeadingInset(ScoreNoteEvent target, List<ScoreNoteEvent> allNotes) {
        TimingSession session = SESSION.get();
        StaffKey key = new StaffKey(target.staffIndex(), target.staffCount());
        if (session != null) {
            Float cached = session.leadingInset(allNotes, key);
            if (cached != null) return cached;
            session.leadingInsetCalculations++;
        }
        List<ScoreNoteEvent> sameStaff;
        if (session == null) {
            sameStaff = new ArrayList<>();
            for (ScoreNoteEvent note : allNotes)
                if (note != null
                        && note.staffIndex() == target.staffIndex()
                        && note.staffCount() == target.staffCount()
                        && Float.isFinite(note.positionInMeasure())) sameStaff.add(note);
            sameStaff.sort(
                    Comparator.comparingInt(ScoreNoteEvent::measureIndex)
                            .thenComparingDouble(ScoreNoteEvent::positionInMeasure));
        } else sameStaff = session.index(allNotes).staves.getOrDefault(key, List.of());
        List<Float> firstPositions = new ArrayList<>();
        int previousMeasure = Integer.MIN_VALUE;
        for (ScoreNoteEvent note : sameStaff) {
            if (note.measureIndex() == previousMeasure) continue;
            firstPositions.add(note.positionInMeasure());
            previousMeasure = note.measureIndex();
        }
        if (firstPositions.isEmpty())
            return session == null ? Float.NaN : session.putLeadingInset(allNotes, key, Float.NaN);
        firstPositions.sort(Float::compare);
        float result = firstPositions.get((firstPositions.size() - 1) / 4);
        return session == null ? result : session.putLeadingInset(allNotes, key, result);
    }
}
