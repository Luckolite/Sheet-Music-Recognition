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

    private record SystemProfile(float shift, java.util.Set<Integer> openingMeasures) {}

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

    private record OpeningBassClock(java.util.Map<ScoreNoteEvent, Double> beats, double length) {}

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
    private static OpeningBassClock openingBassClock(ScorePageInterpretation score) {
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

    private record OpeningDupleClock(java.util.Map<ScoreNoteEvent, Double> beats, double pickup) {}

    /** Printed 2/4 can align both opening staves even when its header shifts the playable edge. */
    private static OpeningDupleClock openingDupleClock(ScorePageInterpretation score) {
        if (score.firstMeasureNumber() > 1 || score.measures().isEmpty()
                || !score.meterChanges().contains(new ScoreMeterChange(0, 2, 4))
                || score.rests().stream().anyMatch(rest -> rest.measureIndex() == 0)) return null;
        var upper = new ArrayList<ScoreNoteEvent>();
        var lower = new ArrayList<ScoreNoteEvent>();
        for (var note : score.notes()) {
            if (note.measureIndex() != 0) continue;
            if (note.staffCount() != 2 || note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || grace(note) || note.crossStaffBeam() || note.tiedFromPrevious()
                    || note.leadingRestBeats() > 0 || note.followingRestBeats() > 0) return null;
            (note.staffIndex() == 0 ? upper : lower).add(note);
        }
        Comparator<ScoreNoteEvent> byPosition = Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure);
        upper.sort(byPosition);
        lower.sort(byPosition);
        var a = buildRhythmGroups(upper);
        var b = buildRhythmGroups(lower);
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
        var attacks = buildRhythmGroups(upper);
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
                || last.notes.stream().noneMatch(note -> writtenDurationBeats(note) == 2)
                || last.notes.stream().anyMatch(note -> writtenDurationBeats(note) != 1
                        && writtenDurationBeats(note) != 2)) return java.util.Map.of();

        var onsets = new java.util.IdentityHashMap<ScoreNoteEvent, Double>();
        for (int i = 0; i < attacks.size(); i++)
            for (var note : attacks.get(i).notes) onsets.put(note, (double) i);
        return onsets;
    }

    private static boolean supportsEighthPickup(RhythmGroup chord) {
        boolean flagged = false;
        for (var note : chord.notes) {
            double duration = writtenDurationBeats(note);
            if (duration == .5) flagged = true;
            else if (duration != 1 || note.stemDirection() != 0 || note.beamCount() != 0) return false;
        }
        return flagged;
    }

    private static boolean hasQuarterChord(RhythmGroup chord) {
        long quarters = chord.notes.stream().filter(note -> writtenDurationBeats(note) == 1).count();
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
        private OpeningBassClock openingBass;
        private java.util.Map<ScoreNoteEvent, Double> commonTimeOpeningOnsets = java.util.Map.of();
        private java.util.Map<ScoreNoteEvent, Double> counterStaffOnsets = java.util.Map.of();
        private java.util.Map<ScoreNoteEvent, Double> shortSixteenthOnsets = java.util.Map.of();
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
                counterStaffOnsets = previous.counterStaffOnsets;
                shortSixteenthOnsets = previous.shortSixteenthOnsets;
                alternatingTripletOnsets = previous.alternatingTripletOnsets;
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
            openingDuple = openingDupleClock(score);
            openingBass = openingDuple == null && tremoloAdvances.isEmpty()
                    ? openingBassClock(score) : null;
            commonTimeOpeningOnsets = openingCommonTimeClock(score);
            opposedThirtySecondOnsets = OpposedThirtySecondClock.onsets(score);
            counterStaffOnsets = RepeatedBeamedTriplets.counterStaffOnsets(score);
            shortSixteenthOnsets = ShortSixteenthMeasure.onsets(score);
            eighthRelayOnsets = WrittenThreeBeatSpans.eighthRelayOnsets(score);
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
            List<RhythmGroup> result = buildRhythmGroups(voice);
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
            boolean result = uncachedIndependentDuration(note, measureVoice(note, notes));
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

    private static final float SAME_ONSET_POSITION = .018f;
    private static final float CROSS_STAFF_ONSET_POSITION = .022f;
    private static final float MAX_ORDINARY_MEASURE_INSET = .14f;
    private static final float LEARNED_INSET_TOLERANCE = .045f;
    private static final float MAX_LEARNABLE_MEASURE_INSET = .22f;
    private static final float SYSTEM_CHANGE_Y = .06f;
    private static final float MIN_SYSTEM_HEADER_SHIFT = .035f;
    private static final float MAX_SYSTEM_HEADER_SHIFT = .30f;

    private static final class RhythmGroup {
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
                result = Math.max(result, rhythmicBeamCount(note));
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
                    if (rhythmicBeamCount(note) == beams)
                        shortest =
                                Math.min(
                                        shortest,
                                        durationForBeam(beams, note.augmentationDots())
                                                * note.durationScale());
                return shortest;
            }
            if (beams > 0)
                return durationForBeam(beams, augmentationDots()) * notes.get(0).durationScale();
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

    private record MeasureLayout(int measureIndex, float firstPosition, float centerY) {}

    private ScoreNoteTiming() {}

    public static double beatInMeasure(ScoreNoteEvent note, float beatsPerMeasure) {
        if (note == null || !Float.isFinite(note.positionInMeasure())) return 0;
        double safeBeats = Math.max(.125, Math.min(128, beatsPerMeasure));
        double spatialBeat = Math.max(0, Math.min(1, note.positionInMeasure())) * safeBeats;
        return quantize(spatialBeat, .25);
    }

    public static double absoluteBeat(ScoreNoteEvent note, float beatsPerMeasure) {
        if (note == null) return 0;
        double safeBeats = Math.max(.125, Math.min(128, beatsPerMeasure));
        return Math.max(0, note.measureIndex()) * safeBeats + beatInMeasure(note, beatsPerMeasure);
    }

    private static boolean grace(ScoreNoteEvent note) {
        return note != null && (note.articulations() & NoteOrnament.GRACE) != 0;
    }

    /** Discard provisional grace marks whose optical owner cannot supply a pitched clock. */
    static List<ScoreNoteEvent> retainSupportedOpticalGrace(List<ScoreNoteEvent> notes) {
        if (notes.stream().noneMatch(ScoreNoteTiming::grace)
                || notes.stream().noneMatch(n -> n.kind() == ScoreNoteEvent.Kind.UNPITCHED))
            return notes;
        List<ScoreNoteEvent> retained = new ArrayList<>(notes);
        try (var timing = beginTimingSession()) {
            for (int index = 0; index < notes.size(); index++) {
                var target = notes.get(index);
                if (!grace(target)) continue;
                ScoreNoteEvent principal = null;
                if (target.kind() != ScoreNoteEvent.Kind.UNPITCHED) {
                    boolean afterTarget = false;
                    for (var event : measureVoice(target, notes)) {
                        if (event == target) afterTarget = true;
                        if (grace(event) && event.kind() != ScoreNoteEvent.Kind.UNPITCHED) continue;
                        principal = event;
                        if (afterTarget) break;
                    }
                }
                if (target.kind() == ScoreNoteEvent.Kind.UNPITCHED
                        || principal != null && principal.kind() == ScoreNoteEvent.Kind.UNPITCHED)
                    retained.set(index, target.withArticulations(target.articulations() & ~NoteOrnament.GRACE));
            }
        }
        return List.copyOf(retained);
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
            int count,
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
                        new GracePlayback(
                                metrical,
                                note,
                                prefix.indexOf(target),
                                prefix.size(),
                                false,
                                false);
            prefix.clear();
            prior = note;
        }
        if (!prefix.isEmpty()
                && prior != null
                && (prefix.contains(target) || prior.equals(target))) {
            if (prefixContext != null && prior.equals(target))
                return new GracePlayback(metrical, prior, -1, prefixContext.count, false, true);
            return new GracePlayback(
                    metrical, prior, prefix.indexOf(target), prefix.size(), true, false);
        }
        return prefixContext != null
                ? prefixContext
                : new GracePlayback(metrical, null, -1, 0, false, false);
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
            onset = beatInMeasure(context.principal, metrical, beats);
            double principalDuration =
                    resolvedWrittenDurationBeats(context.principal, metrical, beats);
            if (!Double.isFinite(principalDuration) || principalDuration <= 0)
                return java.util.Optional.empty();
            after = context.trailing;
            ordinal = context.index;
            if (after) onset += principalDuration;
            duration = advanceDurationBeats(target);
            steal = 100 * graceBudget(context, beats) / context.count / principalDuration;
        } else {
            onset = beatInMeasure(target, metrical, beats);
            duration = resolvedWrittenDurationBeats(target, metrical, beats);
        }
        if (!Double.isFinite(onset) || onset < 0 || !Double.isFinite(duration) || duration <= 0)
            return java.util.Optional.empty();
        return java.util.Optional.of(
                new WrittenPlacement(onset, duration, principal, ordinal, after, steal));
    }

    /** Uses written beam/dot values to correct close onsets that spatial spacing compresses. */
    public static double beatInMeasure(
            ScoreNoteEvent target, List<ScoreNoteEvent> notes, float beatsPerMeasure) {
        if (target == null || notes == null || notes.isEmpty())
            return beatInMeasure(target, beatsPerMeasure);
        TimingSession timing = SESSION.get();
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
        if (timing != null && !timing.tremoloAdvances.containsKey(target)) {
            Double onset = timing.opposedThirtySecondOnsets.get(target);
            if (onset != null && onset + .125 <= beatsPerMeasure) return onset;
        }
        if (timing != null && beatsPerMeasure >= 3) {
            Double anchored = timing.counterStaffOnsets.get(target);
            if (anchored != null && !timing.tremoloAdvances.containsKey(target)) return anchored;
        }
        if (timing != null && beatsPerMeasure >= 2) {
            Double anchored = timing.shortSixteenthOnsets.get(target);
            if (anchored == null) anchored = timing.mixedDupleOnsets.get(target);
            if (anchored != null && !timing.tremoloAdvances.containsKey(target)) return anchored;
        }
        if (timing != null && beatsPerMeasure == 3) {
            Double anchored = timing.alternatingTripletOnsets.get(target);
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
                return beatInMeasure(target, grace.metrical, beatsPerMeasure);
            double onset = beatInMeasure(grace.principal, grace.metrical, beatsPerMeasure);
            double budget = graceBudget(grace, beatsPerMeasure);
            if (grace.trailing) {
                if (grace.index < 0) return onset;
                double duration =
                        resolvedWrittenDurationBeats(
                                grace.principal, grace.metrical, beatsPerMeasure);
                return onset + duration - budget + budget * grace.index / grace.count;
            }
            return onset + (grace.index < 0 ? budget : budget * grace.index / grace.count);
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
        List<ScoreNoteEvent> crossStaff = crossStaffPhrase(target, notes, safeBeats);
        if (!crossStaff.isEmpty()) {
            double onset = 0;
            for (int i = 0; i < crossStaff.size(); ) {
                ScoreNoteEvent first = crossStaff.get(i);
                int next = i;
                double advance = Double.POSITIVE_INFINITY;
                while (next < crossStaff.size()
                        && Math.abs(
                                        crossStaff.get(next).positionInMeasure()
                                                - first.positionInMeasure())
                                <= SAME_ONSET_POSITION) {
                    ScoreNoteEvent note = crossStaff.get(next++);
                    if (note.equals(target)
                            || hasIndependentSustain(target)
                                    && Math.abs(
                                                    note.positionInMeasure()
                                                            - target.positionInMeasure())
                                            <= SAME_ONSET_POSITION) return onset;
                    advance = Math.min(advance, crossStaffDuration(note, crossStaff, safeBeats));
                }
                onset += advance;
                i = next;
            }
        }
        double voiceOnset = voiceBeatInMeasure(target, notes, safeBeats);
        return alignedCrossStaffOnset(target, notes, safeBeats, voiceOnset);
    }


    /** A printed sixteenth rest and opposed stems can prove the complete four-beat attack grid. */
    private static OpposedSixteenthVoice.Placement restLedSixteenthPlacement(
            ScoreNoteEvent target, List<ScoreNoteEvent> notes, double beats) {
        if (target == null || notes == null || beats != 4) return null;
        var voice = measureVoice(target, notes);
        var session = SESSION.get();
        var placements = session == null ? restLedSixteenthClock(voice)
                : session.restLedSixteenths.computeIfAbsent(voice, ScoreNoteTiming::restLedSixteenthClock);
        return placements.get(target);
    }

    private static java.util.Map<ScoreNoteEvent, OpposedSixteenthVoice.Placement> restLedSixteenthClock(
            List<ScoreNoteEvent> voice) {
        if (voice.size() < 16 || voice.size() > 30) return java.util.Map.of();
        var groups = rhythmGroups(voice);
        int count = groups.size();
        if (count != 15 || leadingRest(groups) != .25) return java.util.Map.of();
        float first = groups.get(0).position, last = groups.get(count - 1).position;
        float step = (last - first) / (count - 1);
        if (step < .045f || last < .90f || 1 - last > 1.4f * step) return java.util.Map.of();

        int held = -1;
        ScoreNoteEvent dotted = null;
        for (int i = 0; i < count; i++) {
            var group = groups.get(i);
            if (Math.abs(group.position - (first + i * step)) > .55f * step
                    || i > 0 && group.position - groups.get(i - 1).position < .60f * step)
                return java.util.Map.of();
            for (var note : group.notes) {
                if (note.kind() != ScoreNoteEvent.Kind.PITCHED || grace(note)
                        || note.visualSize() != ScoreNoteEvent.VisualSize.FULL
                        || note.beamCount() != 2 || note.tupletDivisor() != 1
                        || note.crossStaffBeam() || note.tiedFromPrevious()
                        || note.followingRestBeats() != 0 || i > 0 && note.leadingRestBeats() != 0)
                    return java.util.Map.of();
                if (note.augmentationDots() > 0) {
                    if (dotted != null || note.augmentationDots() != 1) return java.util.Map.of();
                    held = i;
                    dotted = note;
                }
            }
        }
        if (held < 2 || held + 4 >= count || groups.get(held).notes.size() != 1
                || !hasSharedOpposedStem(groups.get(held + 3))) return java.util.Map.of();
        var next = groups.get(held + 1).notes;
        var following = groups.get(held + 2).notes;
        if (next.stream().anyMatch(note -> note.stemDirection() > 0)
                || following.stream().noneMatch(note -> note.stemDirection() < 0)
                || following.stream().anyMatch(note -> note.stemDirection() > 0)) return java.util.Map.of();

        var placements = new java.util.IdentityHashMap<ScoreNoteEvent, OpposedSixteenthVoice.Placement>();
        for (int i = 0; i < count; i++)
            for (var note : groups.get(i).notes)
                placements.put(note, new OpposedSixteenthVoice.Placement(
                        (i + 1) * .25, note == dotted ? .75 : .25));
        return placements;
    }

    private static boolean hasSharedOpposedStem(RhythmGroup group) {
        for (var up : group.notes) {
            if (up.stemDirection() <= 0) continue;
            for (var down : group.notes)
                if (down.stemDirection() < 0 && down.staffStep() == up.staffStep()
                        && down.positionInMeasure() == up.positionInMeasure()
                        && down.pageY() == up.pageY()) return true;
        }
        return false;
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
        var clock = OpposedSixteenthVoice.eighthsOverSixteenths(voice);
        if (clock == null) return java.util.Map.of();
        var placements = new java.util.IdentityHashMap<ScoreNoteEvent, OpposedSixteenthVoice.Placement>();
        for (var note : voice) placements.put(note, clock.placement(note));
        return placements;
    }


    /** Builds the rhythmic clock for one staff without recursively applying cross-staff anchors. */
    private static double voiceBeatInMeasure(
            ScoreNoteEvent target, List<ScoreNoteEvent> notes, double safeBeats) {
        var session = SESSION.get();
        if (session == null) return uncachedVoiceBeat(target, notes, safeBeats);
        var key = new TimingKey(target, safeBeats, 0, false);
        Double found = session.get(notes, key);
        return found != null
                ? found
                : session.put(notes, key, uncachedVoiceBeat(target, notes, safeBeats));
    }

    /** A separately stemmed lower voice can fill the bar under a printed tied tremolo. */
    private static double onsetUnderHeldTremolo(
            ScoreNoteEvent target, List<ScoreNoteEvent> voice, double beats) {
        if (voice.size() < 3 || !Double.isFinite(beats) || voice.get(0).positionInMeasure() > .22f)
            return Double.NaN;
        ScoreNoteEvent held = null;
        for (var note : voice) {
            if (note.positionInMeasure() > voice.get(0).positionInMeasure() + .045f) break;
            if (note.tiedFromPrevious() && note.stemDirection() == 0
                    && NoteOrnament.tremoloBeams(note.articulations()) > 0
                    && Math.abs(advanceDurationBeats(note) - beats) < .001) {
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
                    || note.crossStaffBeam() || grace(note) || note.tiedFromPrevious()
                    || note.leadingRestBeats() != 0 || note.followingRestBeats() != 0
                    || note.positionInMeasure() - previous <= SAME_ONSET_POSITION)
                return Double.NaN;
            double duration = advanceDurationBeats(note);
            if (!Double.isFinite(duration) || duration <= 0) return Double.NaN;
            if (note.equals(target)) onset = total;
            total += duration;
            previous = note.positionInMeasure();
        }
        return Math.abs(total - beats) < .001 ? onset : Double.NaN;
    }

    private static double uncachedVoiceBeat(
            ScoreNoteEvent target, List<ScoreNoteEvent> notes, double safeBeats) {
        List<ScoreNoteEvent> voice = measureVoice(target, notes);
        double movingOnset = onsetUnderHeldTremolo(target, voice, safeBeats);
        if (Double.isFinite(movingOnset)) return movingOnset;
        List<RhythmGroup> groups = rhythmGroups(voice);
        if (groups.isEmpty()) return beatInMeasure(target, (float) safeBeats);
        double[] parallelClock = parallelWrittenClock(groups, safeBeats);
        if (parallelClock != null) {
            double onset = leadingRest(groups);
            for (int i = 0; i < groups.size(); i++) {
                if (groups.get(i).contains(target)) return onset;
                onset += parallelClock[i] + followingRest(groups.get(i));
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
        if (!hasIndependentSustain(target)
                && groups.get(0).notes.stream().allMatch(ScoreNoteTiming::hasIndependentSustain)) {
            List<RhythmGroup> tail =
                    groups.stream()
                            .filter(
                                    g ->
                                            g.notes.stream()
                                                    .noneMatch(
                                                            ScoreNoteTiming::hasIndependentSustain))
                            .toList();
            double[] written = tail.stream().mapToDouble(RhythmGroup::writtenDuration).toArray();
            boolean printedTail = completePrintedRestRhythm(tail, safeBeats);
            double start =
                    printedTail
                            ? leadingRest(tail)
                            : contiguousTailRunStart(tail, written, safeBeats);
            if (Double.isFinite(start) && start < groups.get(0).writtenDuration() - .03125) {
                for (int i = 0; i < tail.size(); i++) {
                    if (tail.get(i).contains(target)) return start;
                    start += written[i] + (printedTail ? followingRest(tail.get(i)) : 0);
                }
            }
        }
        if (completePrintedRestRhythm(groups, safeBeats)
                || sharedShortRestRhythm(target, notes, groups, safeBeats)
                || repeatedParallelChordClock(target, notes, groups, safeBeats)) {
            double onset = leadingRest(groups);
            for (RhythmGroup group : groups) {
                if (group.contains(target)) return onset;
                onset += group.writtenDuration() + followingRest(group);
            }
        }
        double[] exactDotted = implicitDottedTripletDurations(groups, safeBeats);
        if (exactDotted == null) exactDotted = repeatedDottedSixteenths(groups, safeBeats);
        if (exactDotted != null) {
            double onset = 0;
            for (int i = 0; i < groups.size(); i++) {
                if (groups.get(i).contains(target)) return onset;
                onset += exactDotted[i];
            }
        }
        double[] durations = stabilizedDurations(groups, safeBeats);
        double tailStart = contiguousTailRunStart(groups, durations, safeBeats);
        if (Double.isFinite(tailStart)) {
            double onset = tailStart;
            for (int i = 0; i < groups.size(); i++) {
                if (groups.get(i).contains(target)) return onset;
                onset += durations[i];
            }
        }
        double grid = rhythmicGrid(voice);
        float systemHeaderShift = systemHeaderShift(target, notes);
        float firstPosition = correctedSystemPosition(groups.get(0).position, systemHeaderShift);
        boolean startsAtBarline =
                startsAtBarline(target, notes, groups, durations, safeBeats, firstPosition);
        boolean fillsMeasure = fillsMeasure(durations, safeBeats);
        boolean overfillsMeasure = overfillsMeasure(durations, safeBeats);
        double positionPerBeat = learnedPositionPerBeat(groups, durations, safeBeats);
        double firstSpatial = quantize(firstPosition * safeBeats, grid);
        boolean underDetectedMeasure =
                underDetectedMeasure(
                        groups,
                        durations,
                        safeBeats,
                        grid,
                        systemHeaderShift,
                        startsAtBarline,
                        firstSpatial);
        // The final note may sustain through the barline, but every remaining attack must
        // begin before it. Reserve the written intervals up to that final attack.
        double[] timeToLastAttack = new double[groups.size()];
        for (int index = groups.size() - 2; index >= 0; index--)
            timeToLastAttack[index] = durations[index] + timeToLastAttack[index + 1];
        double previousOnset = 0, previousDuration = Double.NaN;
        double previousPosition = Double.NaN;
        for (int index = 0; index < groups.size(); index++) {
            RhythmGroup group = groups.get(index);
            double groupPosition = correctedSystemPosition(group.position, systemHeaderShift);
            double spatial = quantize(groupPosition * safeBeats, grid);
            // Engraving padding shifts every note, not just the first one. Move the whole clock
            // to the barline so un-beamed notes do not begin late and then rush to catch up.
            // A genuine leading rest leaves startsAtBarline false and keeps its spatial onset.
            if (startsAtBarline) {
                // Remove the engraved left inset before quantizing. Quantizing the inset and
                // onset independently can erase one short-rest slot when both land on opposite
                // sides of a grid midpoint.
                spatial = quantize(Math.max(0, groupPosition - firstPosition) * safeBeats, grid);
            }
            // An optically incomplete bar can still have a confidently read leading rest.
            double leading = leadingRest(groups);
            double onset = index == 0 && leading < safeBeats ? Math.max(spatial, leading) : spatial;
            // A read leading rest already accounts for its silence. Small
            // engraving insets must not add a second, invented rest slot.
            if (index == 0
                    && leading > 0
                    && leading < safeBeats
                    && spatial - leading <= safeBeats * MAX_ORDINARY_MEASURE_INSET) onset = leading;
            if (index > 0 && Double.isFinite(previousDuration)) {
                double writtenRest = followingRest(groups.get(index - 1));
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
                                ? inferredShortRest(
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
        return beatInMeasure(target, (float) safeBeats);
    }

    /**
     * Notes occupying the same horizontal slot on connected staves are one score onset. Optical
     * damage can nevertheless make each staff's independent duration repair choose a different
     * beat, which sounds like the parts take turns at a barline. Use the common engraving as a
     * tie-breaker, then return one of the already-valid staff clocks rather than inventing a new
     * in-between beat. A note must be the reciprocal nearest attack on the other staff, so a real
     * leading rest or intentionally staggered entrance remains independent.
     */
    private static double alignedCrossStaffOnset(
            ScoreNoteEvent target,
            List<ScoreNoteEvent> allNotes,
            double beatsPerMeasure,
            double voiceOnset) {
        double proposed = candidateCrossStaffOnset(target, allNotes, beatsPerMeasure, voiceOnset);
        if (Math.abs(proposed - voiceOnset) < .0001) return voiceOnset;
        if (target.staffCount() > 1) {
            // Validate this staff's full candidate map, so shifting a voice
            // cannot collapse two attacks. A conflict in an unrelated third
            // staff must not disable a consistent accompaniment alignment.
            var voice = measureVoice(target, allNotes);
            double previous = -1;
            float position = -1;
            for (var n : voice) {
                double candidate =
                        candidateCrossStaffOnset(
                                n,
                                allNotes,
                                beatsPerMeasure,
                                voiceBeatInMeasure(n, allNotes, beatsPerMeasure));
                if (n.positionInMeasure() - position > SAME_ONSET_POSITION
                        && candidate <= previous + .0001) return voiceOnset;
                previous = candidate;
                position = n.positionInMeasure();
            }
        }
        return proposed;
    }

    private static double candidateCrossStaffOnset(
            ScoreNoteEvent target,
            List<ScoreNoteEvent> allNotes,
            double beatsPerMeasure,
            double voiceOnset) {
        var session = SESSION.get();
        if (session == null)
            return uncachedCrossStaffCandidate(target, allNotes, beatsPerMeasure, voiceOnset);
        var key = new TimingKey(target, beatsPerMeasure, voiceOnset, true);
        Double found = session.get(allNotes, key);
        return found != null
                ? found
                : session.put(
                        allNotes,
                        key,
                        uncachedCrossStaffCandidate(target, allNotes, beatsPerMeasure, voiceOnset));
    }

    private static double uncachedCrossStaffCandidate(
            ScoreNoteEvent target,
            List<ScoreNoteEvent> allNotes,
            double beatsPerMeasure,
            double voiceOnset) {
        if (target.staffCount() <= 1 || !Float.isFinite(target.positionInMeasure()))
            return voiceOnset;

        List<ScoreNoteEvent> measure =
                measureNotes(target, allNotes).stream()
                        .filter(note -> Float.isFinite(note.positionInMeasure()))
                        .toList();
        if (measure.isEmpty()) return voiceOnset;

        List<ScoreNoteEvent> aligned = new ArrayList<>();
        aligned.add(target);
        for (int staff = 0; staff < target.staffCount(); staff++) {
            if (staff == target.staffIndex()) continue;
            ScoreNoteEvent candidate = nearestNote(measure, staff, target.positionInMeasure());
            if (candidate == null
                    || Math.abs(candidate.positionInMeasure() - target.positionInMeasure())
                            > CROSS_STAFF_ONSET_POSITION) continue;
            ScoreNoteEvent reciprocal =
                    nearestNote(measure, target.staffIndex(), candidate.positionInMeasure());
            if (reciprocal == null
                    || Math.abs(reciprocal.positionInMeasure() - target.positionInMeasure())
                            > SAME_ONSET_POSITION) continue;
            aligned.add(candidate);
        }
        if (aligned.size() < 2) return voiceOnset;

        // A fully written note/rest rhythm supplies a stronger shared onset than
        // an incomplete neighbouring staff's geometric estimate. Conflicting
        // complete voices keep their own clocks rather than choosing arbitrarily.
        Double printedOnset = null;
        for (ScoreNoteEvent anchor : aligned) {
            List<RhythmGroup> groups = rhythmGroups(measureVoice(anchor, allNotes));
            if (!completePrintedRestRhythm(groups, beatsPerMeasure)
                    && !completeWrittenRhythm(groups, beatsPerMeasure)) continue;
            double onset = voiceBeatInMeasure(anchor, allNotes, beatsPerMeasure);
            if (printedOnset != null && Math.abs(printedOnset - onset) > .0001) return voiceOnset;
            printedOnset = onset;
        }
        if (printedOnset != null) return printedOnset;

        // A complete written voice establishes beat zero even when grace notes
        // reserve a wide left inset on another staff. Spatial proximity must not
        // pull that accompaniment toward an incomplete melody's later guess.
        if (target.leadingRestBeats() == 0)
            for (ScoreNoteEvent anchor : aligned) {
                List<RhythmGroup> groups = rhythmGroups(measureVoice(anchor, allNotes));
                if (groups.isEmpty() || !groups.get(0).contains(anchor) || leadingRest(groups) > 0)
                    continue;
                double total = 0;
                for (RhythmGroup group : groups)
                    total += group.writtenDuration() + followingRest(group);
                if (Math.abs(total - beatsPerMeasure) < .001
                        && Math.abs(voiceBeatInMeasure(anchor, allNotes, beatsPerMeasure)) < .001)
                    return 0;
            }

        // Use one representative position per staff so a chord cannot pull the shared slot toward
        // whichever staff happened to expose more noteheads.
        double positionTotal = 0;
        float headerShift = 0;
        List<Double> candidateOnsets = new ArrayList<>();
        for (ScoreNoteEvent note : aligned) {
            positionTotal += note.positionInMeasure();
            headerShift = Math.max(headerShift, systemHeaderShift(note, allNotes));
            candidateOnsets.add(voiceBeatInMeasure(note, allNotes, beatsPerMeasure));
        }
        float alignedPosition =
                correctedSystemPosition((float) (positionTotal / aligned.size()), headerShift);
        float firstPosition = 1;
        for (ScoreNoteEvent note : measure)
            firstPosition =
                    Math.min(
                            firstPosition,
                            correctedSystemPosition(note.positionInMeasure(), headerShift));

        float ordinaryLimit = MAX_ORDINARY_MEASURE_INSET;
        for (ScoreNoteEvent note : aligned) {
            float learnedInset = learnedLeadingInset(note, allNotes);
            if (Float.isFinite(learnedInset) && learnedInset <= MAX_LEARNABLE_MEASURE_INSET)
                ordinaryLimit = Math.max(ordinaryLimit, learnedInset + LEARNED_INSET_TOLERANCE);
        }
        boolean startsAtBarline = firstPosition <= ordinaryLimit;
        double sharedGrid = rhythmicGrid(measure);
        double spatialOnset =
                quantize(
                        (startsAtBarline
                                        ? Math.max(0, alignedPosition - firstPosition)
                                        : alignedPosition)
                                * beatsPerMeasure,
                        sharedGrid);

        double best = voiceOnset;
        double bestDistance = Math.abs(voiceOnset - spatialOnset);
        for (double candidate : candidateOnsets) {
            double distance = Math.abs(candidate - spatialOnset);
            if (distance < bestDistance - .0001
                    || (Math.abs(distance - bestDistance) <= .0001 && candidate < best)) {
                best = candidate;
                bestDistance = distance;
            }
        }
        return best;
    }

    private static ScoreNoteEvent nearestNote(
            List<ScoreNoteEvent> notes, int staffIndex, float position) {
        ScoreNoteEvent best = null;
        float bestDistance = Float.POSITIVE_INFINITY;
        for (ScoreNoteEvent note : notes) {
            if (note.staffIndex() != staffIndex) continue;
            float distance = Math.abs(note.positionInMeasure() - position);
            if (distance < bestDistance) {
                best = note;
                bestDistance = distance;
            }
        }
        return best;
    }

    /** Corrects one missing or over-counted beam inside an otherwise even written run. */
    public static double resolvedWrittenDurationBeats(
            ScoreNoteEvent target, List<ScoreNoteEvent> notes) {
        return resolvedWrittenDurationBeats(target, notes, Float.NaN);
    }

    public static double resolvedWrittenDurationBeats(
            ScoreNoteEvent target, List<ScoreNoteEvent> notes, float beatsPerMeasure) {
        var pairedSession = SESSION.get();
        if (pairedSession != null && pairedSession.openingDuple != null
                && Double.isFinite(pairedSession.openingDuple.pickup())
                && pairedSession.openingDuple.beats().containsKey(target))
            return pairedSession.openingDuple.pickup();
        if (pairedSession != null && !pairedSession.tremoloAdvances.containsKey(target)) {
            Double onset = pairedSession.opposedThirtySecondOnsets.get(target);
            if (onset != null && onset + .125 <= beatsPerMeasure) return .125;
        }
        if (pairedSession != null && beatsPerMeasure >= 3
                && pairedSession.counterStaffOnsets.containsKey(target)
                && !pairedSession.tremoloAdvances.containsKey(target)) return writtenDurationBeats(target);
        if (pairedSession != null && beatsPerMeasure >= 2 && pairedSession.mixedDupleOnsets.containsKey(target)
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
            double[] dotted = repeatedDottedSixteenths(groups, beatsPerMeasure);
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
        List<ScoreNoteEvent> phrase = crossStaffPhrase(target, notes, beatsPerMeasure);
        if (!phrase.isEmpty()) return crossStaffDuration(target, phrase, beatsPerMeasure);
        List<RhythmGroup> groups = rhythmGroups(measureVoice(target, notes));
        double safeBeats =
                Float.isFinite(beatsPerMeasure)
                        ? Math.max(.125, Math.min(128, beatsPerMeasure))
                        : Double.NaN;
        if (parallelWrittenClock(groups, safeBeats) != null) return advanceDurationBeats(target);
        if (completePrintedRestRhythm(groups, safeBeats)
                || sharedShortRestRhythm(target, notes, groups, safeBeats))
            return advanceDurationBeats(target);
        double[] durations = implicitDottedTripletDurations(groups, safeBeats);
        if (durations == null) durations = stabilizedDurations(groups, safeBeats);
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
                ? uncachedIndependentDuration(note, measureVoice(note, notes))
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
        double total = leadingRest(groups);
        for (int i = 0; i < groups.size(); i++) {
            double shortest = Double.POSITIVE_INFINITY;
            for (ScoreNoteEvent note : groups.get(i).notes)
                shortest = Math.min(shortest, advanceDurationBeats(note));
            if (!Double.isFinite(shortest) || shortest <= 0) return null;
            result[i] = shortest;
            total += shortest + followingRest(groups.get(i));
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
        double sum = crossStaffClockBeats(phrase);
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
            double repaired = durationForBeam(rhythmicBeamCount(next), 0) * first.durationScale();
            if (Double.isFinite(sum)
                    && Math.abs(sum - advanceDurationBeats(first) + repaired - beats) < .03125)
                return phrase;
        }
        return List.of();
    }

    /** Coincident voices share an attack; the shorter value advances the moving line. */
    private static double crossStaffClockBeats(List<ScoreNoteEvent> phrase) {
        double total = 0;
        for (int i = 0; i < phrase.size(); ) {
            float position = phrase.get(i).positionInMeasure();
            double advance = Double.POSITIVE_INFINITY;
            do {
                advance = Math.min(advance, advanceDurationBeats(phrase.get(i++)));
            } while (i < phrase.size()
                    && Math.abs(phrase.get(i).positionInMeasure() - position)
                            <= SAME_ONSET_POSITION);
            total += advance;
        }
        return total;
    }

    private static double crossStaffDuration(
            ScoreNoteEvent note, List<ScoreNoteEvent> phrase, double beats) {
        if (implicitCrossStaffTriplets(phrase, beats)) return advanceDurationBeats(note) * 2 / 3;
        double sum = crossStaffClockBeats(phrase);
        if (note.equals(phrase.get(0)) && Math.abs(sum - beats) >= .03125)
            return advanceDurationBeats(note) + beats - sum;
        return advanceDurationBeats(note);
    }

    private static boolean implicitCrossStaffTriplets(List<ScoreNoteEvent> phrase, double beats) {
        List<RhythmGroup> groups = rhythmGroups(phrase);
        double[] values = new double[groups.size()];
        for (int i = 0; i < values.length; i++) values[i] = groups.get(i).writtenDuration();
        return implicitTriplets(groups, values, beats, true);
    }

    public static double absoluteBeat(
            ScoreNoteEvent note, List<ScoreNoteEvent> notes, float beatsPerMeasure) {
        if (note == null) return 0;
        double safeBeats = Math.max(.125, Math.min(128, beatsPerMeasure));
        return Math.max(0, note.measureIndex()) * safeBeats
                + beatInMeasure(note, notes, beatsPerMeasure);
    }

    private static double followingRest(RhythmGroup group) {
        double rest = 0;
        for (ScoreNoteEvent note : group.attacks())
            rest = Math.max(rest, note.followingRestBeats());
        return rest;
    }

    private static double leadingRest(List<RhythmGroup> groups) {
        if (groups.isEmpty()) return 0;
        List<ScoreNoteEvent> notes = groups.get(0).notes;
        double rest = Double.NEGATIVE_INFINITY;
        for (ScoreNoteEvent note : notes) rest = Math.max(rest, note.leadingRestBeats());
        return notes.isEmpty() ? 0 : rest;
    }

    /** A complete sequence of explicitly read values is an anchor even without rests. */
    private static boolean completeWrittenRhythm(List<RhythmGroup> groups, double beats) {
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

    private static boolean completePrintedRestRhythm(List<RhythmGroup> groups, double beats) {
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

    /** Matching explicit closing silence on every stave proves a shorter written bar.
     * Its engraving may fill a nominal full-bar width, so positions cannot add beats. */
    private static boolean sharedShortRestRhythm(
            ScoreNoteEvent target,
            List<ScoreNoteEvent> notes,
            List<RhythmGroup> groups,
            double beats) {
        if (target.staffCount() < 2 || !Double.isFinite(beats) || groups.isEmpty()) return false;
        double span = restBoundedSpan(groups);
        if (Double.isNaN(span)) return sharedTerminalChordClock(target, notes, groups, beats);
        if (!Double.isFinite(span) || span <= 0 || span >= beats - .03125) return false;
        for (int staff = 0; staff < target.staffCount(); staff++)
            if (staff != target.staffIndex()) {
                var voice = new ArrayList<ScoreNoteEvent>();
                for (ScoreNoteEvent note : notes)
                    if (note.measureIndex() == target.measureIndex()
                            && note.staffIndex() == staff
                            && note.staffCount() == target.staffCount()
                            && !grace(note)) voice.add(note);
                double other = restBoundedSpan(rhythmGroups(voice));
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
        for (ScoreNoteEvent note : measureNotes(target, notes)) {
            if (note.staffIndex() != target.staffIndex() && !grace(note)) {
                opposite = note;
                break;
            }
        }
        if (opposite == null) return false;
        List<RhythmGroup> other = rhythmGroups(measureVoice(opposite, notes));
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
                && Math.abs(arrival - leadingRest(rested)) < .001
                && span < beats - .03125
                && completeWrittenRhythm(moving, span);
    }

    private static boolean terminalClockLane(List<RhythmGroup> groups) {
        return groups.size() == 1
                ? leadingRest(groups) > 0
                : groups.size() >= 3 && groups.get(0).position <= MAX_ORDINARY_MEASURE_INSET
                        && leadingRest(groups) == 0;
    }

    private static double uniformLiteralDuration(RhythmGroup group) {
        double duration = group.writtenDuration();
        if (!Double.isFinite(duration) || duration <= 0) return Double.NaN;
        for (ScoreNoteEvent note : group.notes) {
            double written = writtenDurationBeats(note);
            if (grace(note) || note.crossStaffBeam() || note.followingRestBeats() != 0
                    || !Double.isFinite(written) || Math.abs(written - duration) >= .001)
                return Double.NaN;
        }
        return duration;
    }

    private static double restBoundedSpan(List<RhythmGroup> groups) {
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

    /** Nearby two-staff chord patterns can prove an opening when detection shifts the bar edge. */
    private static boolean repeatedParallelChordClock(
            ScoreNoteEvent target, List<ScoreNoteEvent> notes, List<RhythmGroup> groups, double beats) {
        if (target.staffCount() != 2 || target.measureIndex() < 2 || groups.size() != 2
                || groups.get(0).position <= MAX_ORDINARY_MEASURE_INSET
                || groups.get(0).position > .21f) return false;
        double first = uniformLiteralDuration(groups.get(0));
        double last = uniformLiteralDuration(groups.get(1));
        if (!Double.isFinite(first + last) || first + last >= beats - .25) return false;
        ScoreNoteEvent opposite = null;
        for (var note : measureNotes(target, notes)) {
            if (note.staffIndex() != target.staffIndex() && !grace(note)) {
                opposite = note;
                break;
            }
        }
        if (opposite == null
                || !parallelChordPair(groups, rhythmGroups(measureVoice(opposite, notes)), first, last))
            return false;
        int anchors = 0;
        for (int bar = target.measureIndex() - 1; bar >= Math.max(0, target.measureIndex() - 3); bar--) {
            var near = rhythmGroups(measureVoice(bar, target, notes));
            var other = rhythmGroups(measureVoice(bar, opposite, notes));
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
                || leadingRest(left) != 0 || leadingRest(right) != 0) return false;
        for (int i = 0; i < 2; i++) {
            var one = left.get(i);
            var two = right.get(i);
            double duration = i == 0 ? first : last;
            if (Math.abs(one.position - two.position) > CROSS_STAFF_ONSET_POSITION
                    || one.notes.size() + two.notes.size() < 3
                    || !(Math.abs(uniformLiteralDuration(one) - duration) < .001)
                    || !(Math.abs(uniformLiteralDuration(two) - duration) < .001)) return false;
        }
        return true;
    }

    /** Quarter-note beats encoded by flags/beams and one or two augmentation dots. */
    public static double writtenDurationBeats(ScoreNoteEvent note) {
        if (note == null) return Double.NaN;
        double base =
                rhythmicBeamCount(note) > 0
                        ? 1.0 / (1 << rhythmicBeamCount(note))
                        : note.unbeamedDurationBeats() > 0
                                ? note.unbeamedDurationBeats()
                                : note.augmentationDots() > 0 ? 1.0 : Double.NaN;
        if (!Double.isFinite(base)) return Double.NaN;
        return base * dotMultiplier(note.augmentationDots()) * note.durationScale();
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
            double written = advanceDurationBeats(note);
            if (Double.isFinite(written))
                grid =
                        Math.min(
                                grid,
                                rhythmicBeamCount(note) <= 0
                                        ? .25
                                        : 1.0 / (1 << rhythmicBeamCount(note)));
        }
        return Math.max(minimum, grid);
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

    private static List<ScoreNoteEvent> measureVoice(
            ScoreNoteEvent target, List<ScoreNoteEvent> notes) {
        return measureVoice(target.measureIndex(), target, notes);
    }

    private static List<ScoreNoteEvent> measureVoice(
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

    private static List<ScoreNoteEvent> measureNotes(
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

    private static List<RhythmGroup> rhythmGroups(List<ScoreNoteEvent> voice) {
        TimingSession session = SESSION.get();
        return session == null ? buildRhythmGroups(voice) : session.groups(voice);
    }

    /** Groups are read-only after assembly; reuse them only for an unchanged session snapshot. */
    private static List<RhythmGroup> buildRhythmGroups(List<ScoreNoteEvent> voice) {
        List<RhythmGroup> groups = new ArrayList<>();
        for (ScoreNoteEvent note : voice) {
            RhythmGroup group = groups.isEmpty() ? null : groups.get(groups.size() - 1);
            if (group == null || note.positionInMeasure() - group.position > SAME_ONSET_POSITION) {
                group = new RhythmGroup(note.positionInMeasure());
                groups.add(group);
            }
            group.add(note);
        }
        return groups;
    }

    private static double[] stabilizedDurations(List<RhythmGroup> groups) {
        return stabilizedDurations(groups, Double.NaN);
    }

    private static double[] stabilizedDurations(List<RhythmGroup> groups, double beatsPerMeasure) {
        double[] raw = new double[groups.size()];
        double[] result = new double[groups.size()];
        for (int index = 0; index < groups.size(); index++)
            raw[index] = result[index] = groups.get(index).writtenDuration();
        if (groups.size() < 3) return result;
        double written = 0;
        for (double value : raw) written += value;
        // Chord heads share one attack/rest slot. Known silence occupies bar time just as
        // notes do; omitting it makes otherwise sound short flags look like missing beats.
        double silence = leadingRest(groups);
        for (RhythmGroup group : groups) silence += followingRest(group);
        double noteBudget =
                Double.isFinite(beatsPerMeasure)
                                && Double.isFinite(silence)
                                && silence >= 0
                                && silence < beatsPerMeasure
                        ? beatsPerMeasure - silence
                        : beatsPerMeasure;
        double[] optical = raw.clone();
        // Exact symbol accounting is stronger than a spacing-based repair vote. Otherwise
        // eighth-quarter-eighth figures that already fill the bar become six equal eighths.
        if (Double.isFinite(beatsPerMeasure)
                && Double.isFinite(written)
                && Math.abs(written - noteBudget) < .001) return result;
        double[] continued = continuedPrintedTuplets(groups, raw, beatsPerMeasure);
        if (continued != null) return continued;
        // Repeated equal triplets are sometimes engraved without another numeral.
        // Accept only a complete, uniform beamed lane whose exact 3:2 ratio fills
        // the selected meter; arbitrary overfull or partly missing bars stay optical.
        if (implicitTriplets(groups, raw, beatsPerMeasure)) {
            for (int i = 0; i < result.length; i++) result[i] *= 2.0 / 3.0;
            return result;
        }
        // A single locally contradicted beam that exactly repairs an overfull bar is stronger
        // evidence than a measure-wide spacing vote. Preserve the opening quarter and mixed
        // eighth/sixteenth groups instead of flattening the entire phrase.
        if (Double.isFinite(noteBudget) && written > noteBudget) {
            for (int index = 1; index + 1 < groups.size(); index++) {
                RhythmGroup current = groups.get(index);
                int left = groups.get(index - 1).beamCount(),
                        right = groups.get(index + 1).beamCount();
                if (left <= 0
                        || left != right
                        || current.hasReliableLongDuration()
                        || current.augmentationDots() > 0
                        || current.hasTuplet()
                        || groups.get(index - 1).hasTuplet()
                        || groups.get(index + 1).hasTuplet()
                        || !denseMissingBeam(groups, index)) continue;
                double candidate = durationForBeam(left, 0);
                if (Math.abs(written - raw[index] + candidate - noteBudget) < .001) {
                    result[index] = candidate;
                    return result;
                }
            }
        }

        // The model can miss one end of a sloped two-note beam. Treat a dense note surrounded by
        // the same subdivision as part of that run. If the supposed dot is followed by an
        // ordinary short slot, it is an articulation/ink fragment rather than duration evidence.
        for (int index = 1; index + 1 < groups.size(); index++) {
            RhythmGroup current = groups.get(index);
            if (current.beamCount() > 0
                    || current.hasReliableLongDuration()
                    || current.hasTuplet()
                    || hasEngravedQuarterSlot(groups, index)) continue;
            if (groups.get(index - 1).hasTuplet() || groups.get(index + 1).hasTuplet()) continue;
            int leftBeams = groups.get(index - 1).beamCount();
            int rightBeams = groups.get(index + 1).beamCount();
            if (leftBeams <= 0 || leftBeams != rightBeams || !denseMissingBeam(groups, index))
                continue;
            raw[index] =
                    result[index] = durationForBeam(leftBeams, recoveredBeamDots(groups, index));
        }
        // At the first/last note there are not two neighbours to vote. Recover only when the
        // adjacent beamed note and the local engraved slot agree with the measure's ordinary gap.
        recoverEdgeBeam(groups, raw, result, 0, 1);
        recoverEdgeBeam(groups, raw, result, groups.size() - 1, groups.size() - 2);
        stabilizeEqualSpacingRuns(groups, raw, result);
        raiseToGeometricSubdivisionFloor(groups, result, beatsPerMeasure);
        // Engraving is not proportional time. A compressed quarter followed by a long run
        // may look like another short slot. Reject a repair set that makes known symbol
        // accounting worse (or merely swaps underfill for equal overfill).
        if (Double.isFinite(beatsPerMeasure)
                && Double.isFinite(written)
                && groups.get(groups.size() - 1).position - groups.get(0).position > .65f) {
            double repaired = 0;
            for (double value : result) repaired += value;
            double rawError = Math.abs(written - noteBudget);
            double repairedError = Math.abs(repaired - noteBudget);
            if (Double.isFinite(repaired)
                    && repairedError > .001
                    && repairedError >= rawError - .001) return optical;
        }
        return result;
    }

    /** Two complete printed groups can establish a repeated, unnumbered beamed tail. */
    private static double[] continuedPrintedTuplets(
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
                        || grace(n)
                        || n.tiedFromPrevious()
                        || Math.abs(advanceDurationBeats(n) - raw[start]) > .001) return null;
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
                        || grace(n)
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

    static boolean hasImplicitDottedTriplet(
            ScoreNoteEvent note, List<ScoreNoteEvent> notes, float beats) {
        if (grace(note) || note.beamCount() == 0 || note.tupletDivisor() != 1) return false;
        List<RhythmGroup> groups = rhythmGroups(measureVoice(note, notes));
        return implicitDottedTripletDurations(groups, beats) != null;
    }

    /**
     * A repeated dotted-eighth, sixteenth, eighth figure can occupy one quarter beat
     * with an implicit 3:2 ratio. Require a complete lane of independently read figures.
     */
    private static double[] implicitDottedTripletDurations(List<RhythmGroup> groups, double beats) {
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
                        || grace(note)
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
    private static double[] repeatedDottedSixteenths(List<RhythmGroup> groups, double beats) {
        int count = groups.size();
        RhythmGroup ending = groups.isEmpty() ? null : groups.get(groups.size() - 1);
        boolean terminalQuarter = ending != null && ending.notes.stream().allMatch(note ->
                note.beamCount() == 0 && note.augmentationDots() == 0
                        && note.unbeamedDurationBeats() == 1 && note.tupletDivisor() == 1
                        && note.leadingRestBeats() == 0 && note.followingRestBeats() == 0
                        && !note.crossStaffBeam() && !note.tiedFromPrevious() && !grace(note));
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
                        || grace(note)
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

    private static boolean implicitTriplets(
            List<RhythmGroup> groups, double[] values, double beats) {
        return implicitTriplets(groups, values, beats, false);
    }

    private static boolean implicitTriplets(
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
                        || grace(n)) return false;
            if (i > 0) {
                float distance = group.position - groups.get(i - 1).position;
                smallest = Math.min(smallest, distance);
                largest = Math.max(largest, distance);
            }
        }
        return smallest > 0 && largest <= smallest * 2.4f;
    }

    private static double openingPickupStart(
            ScoreNoteEvent target, List<ScoreNoteEvent> notes, double beats) {
        if (!target.compactOpening()) return Double.NaN;
        List<ScoreNoteEvent> opening =
                measureNotes(target, notes).stream().filter(n -> !grace(n)).toList();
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
            for (RhythmGroup group : rhythmGroups(measureVoice(note, opening))) {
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

    /** A complete, evenly engraved short-note tail after a leading rest ends at the barline. */
    private static double contiguousTailRunStart(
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
    private static void raiseToGeometricSubdivisionFloor(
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
    private static void stabilizeEqualSpacingRuns(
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
    private static boolean hasEngravedQuarterSlot(List<RhythmGroup> groups, int index) {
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

    private static boolean denseMissingBeam(List<RhythmGroup> groups, int index) {
        double left = groups.get(index).position - groups.get(index - 1).position;
        double right = groups.get(index + 1).position - groups.get(index).position;
        if (left <= 0 || right <= 0) return false;
        return Math.max(left, right) <= .18
                && Math.max(left, right) / Math.min(left, right) <= 3.25;
    }

    private static void recoverEdgeBeam(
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
        raw[index] = result[index] = durationForBeam(beams, recoveredBeamDots(groups, index));
    }

    private static int recoveredBeamDots(List<RhythmGroup> groups, int index) {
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
    private static int rhythmicBeamCount(ScoreNoteEvent note) {
        return note == null ? 0 : Math.max(0, Math.min(4, note.beamCount()));
    }

    private static double durationForBeam(int beams, int dots) {
        return 1.0 / (1 << Math.max(1, Math.min(4, beams))) * dotMultiplier(dots);
    }

    private static double dotMultiplier(int dots) {
        return dots >= 2 ? 1.75 : dots == 1 ? 1.5 : 1.0;
    }

    private static boolean startsAtBarline(
            ScoreNoteEvent target,
            List<ScoreNoteEvent> allNotes,
            List<RhythmGroup> groups,
            double[] durations,
            double beatsPerMeasure,
            float correctedFirstPosition) {
        if (groups.isEmpty()) return false;
        // A fully written measure cannot also contain a leading rest without overflowing.
        if (fillsMeasure(durations, beatsPerMeasure)) return true;

        float learnedInset = learnedLeadingInset(target, allNotes);
        float ordinaryLimit = MAX_ORDINARY_MEASURE_INSET;
        if (Float.isFinite(learnedInset) && learnedInset <= MAX_LEARNABLE_MEASURE_INSET)
            ordinaryLimit = Math.max(ordinaryLimit, learnedInset + LEARNED_INSET_TOLERANCE);
        return correctedFirstPosition <= ordinaryLimit;
    }

    private static boolean fillsMeasure(double[] durations, double beatsPerMeasure) {
        if (durations == null || durations.length == 0) return false;
        double writtenBeats = 0;
        for (double duration : durations) {
            if (!Double.isFinite(duration)) return false;
            writtenBeats += duration;
        }
        return writtenBeats >= beatsPerMeasure - .25 && writtenBeats <= beatsPerMeasure + .5;
    }

    private static boolean overfillsMeasure(double[] durations, double beatsPerMeasure) {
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
    private static boolean underDetectedMeasure(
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
                correctedSystemPosition(groups.get(groups.size() - 1).position, systemHeaderShift);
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

    /** Learns this engraved measure's ordinary horizontal space per written beat. The lower
     * quartile ignores deliberately enlarged rest gaps and makes the estimate independent of the
     * absolute measure width chosen by the publisher. */
    private static double learnedPositionPerBeat(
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
    private static double inferredShortRest(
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

    /**
     * The first measure on a new printed system can retain clef/key/time-signature width.
     * Learn that shared horizontal shift from the page's systems and remove only the header;
     * extra distance beyond it remains available for a real leading rest.
     */
    private static float systemHeaderShift(ScoreNoteEvent target, List<ScoreNoteEvent> allNotes) {
        TimingSession session = SESSION.get();
        StaffKey staffKey = new StaffKey(target.staffIndex(), target.staffCount());
        if (session != null) {
            var profiles =
                    session.systemProfiles.computeIfAbsent(
                            allNotes, ignored -> new java.util.HashMap<>());
            SystemProfile profile = profiles.get(staffKey);
            if (profile == null) {
                profile =
                        systemProfile(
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
        SystemProfile profile = systemProfile(sameStaff);
        return profile.openingMeasures().contains(target.measureIndex()) ? profile.shift() : 0;
    }

    private static SystemProfile systemProfile(List<ScoreNoteEvent> sameStaff) {
        if (sameStaff.stream().anyMatch(note -> !Float.isFinite(note.pageY()))) {
            List<ScoreNoteEvent> finite = new ArrayList<>();
            for (ScoreNoteEvent note : sameStaff)
                if (Float.isFinite(note.pageY())) finite.add(note);
            sameStaff = finite;
        }
        List<MeasureLayout> measures = new ArrayList<>();
        for (int start = 0; start < sameStaff.size(); ) {
            int measureIndex = sameStaff.get(start).measureIndex();
            float firstPosition = sameStaff.get(start).positionInMeasure();
            float yTotal = 0;
            int end = start;
            while (end < sameStaff.size() && sameStaff.get(end).measureIndex() == measureIndex) {
                yTotal += sameStaff.get(end).pageY();
                end++;
            }
            measures.add(
                    new MeasureLayout(
                            measureIndex, firstPosition, yTotal / Math.max(1, end - start)));
            start = end;
        }
        List<Float> systemFirstPositions = new ArrayList<>();
        List<Float> ordinaryFirstPositions = new ArrayList<>();
        java.util.Set<Integer> openingMeasures = new java.util.HashSet<>();
        for (int index = 0; index < measures.size(); index++) {
            MeasureLayout measure = measures.get(index);
            boolean startsSystem =
                    index == 0
                            || Math.abs(measure.centerY() - measures.get(index - 1).centerY())
                                    >= SYSTEM_CHANGE_Y;
            if (startsSystem) {
                systemFirstPositions.add(measure.firstPosition());
                openingMeasures.add(measure.measureIndex());
            } else ordinaryFirstPositions.add(measure.firstPosition());
        }
        if (systemFirstPositions.size() < 2 || ordinaryFirstPositions.isEmpty())
            return new SystemProfile(0, openingMeasures);
        float normalInset = lowerQuartile(ordinaryFirstPositions);
        float systemInset = lowerQuartile(systemFirstPositions);
        // systemInset = header + (1 - header) * normalInset. Solve for the
        // header rather than merely subtracting the two normalized positions.
        float shift = (systemInset - normalInset) / Math.max(.001f, 1 - normalInset);
        if (!Float.isFinite(shift) || shift < MIN_SYSTEM_HEADER_SHIFT) shift = 0;
        return new SystemProfile(Math.min(MAX_SYSTEM_HEADER_SHIFT, shift), openingMeasures);
    }

    private static float correctedSystemPosition(float position, float headerShift) {
        float safe = Math.max(0, Math.min(1, position));
        if (headerShift <= 0 || headerShift >= 1) return safe;
        return Math.max(0, Math.min(1, (safe - headerShift) / (1 - headerShift)));
    }

    private static float lowerQuartile(List<Float> values) {
        if (values == null || values.isEmpty()) return Float.NaN;
        List<Float> sorted = new ArrayList<>(values);
        sorted.sort(Float::compare);
        return sorted.get((sorted.size() - 1) / 4);
    }

    /** Lower-quartile first-note position estimates normal barline padding without allowing
     * measures that genuinely begin with rests to pull the learned inset to the right. */
    private static float learnedLeadingInset(ScoreNoteEvent target, List<ScoreNoteEvent> allNotes) {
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

    private static double quantize(double beat, double grid) {
        return Math.round(beat / grid) * grid;
    }
}
