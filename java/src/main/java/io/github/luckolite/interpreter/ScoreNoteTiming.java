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

        private TimingSession() {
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

    static final float SAME_ONSET_POSITION = .018f;
    private static final float CROSS_STAFF_ONSET_POSITION = .022f;
    private static final float MAX_ORDINARY_MEASURE_INSET = .14f;
    private static final float LEARNED_INSET_TOLERANCE = .045f;
    private static final float MAX_LEARNABLE_MEASURE_INSET = .22f;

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
        var parallelTriplets =
                ParallelTripletClock.find(target, measureNotes(target, notes), safeBeats);
        if (parallelTriplets != null) {
            double onset = parallelTriplets.onset(target, measureNotes(target, notes));
            if (Double.isFinite(onset)) return onset;
        }
        List<ScoreNoteEvent> crossStaff = ScoreCrossStaffClock.crossStaffPhrase(target, notes, safeBeats);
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
                    advance = Math.min(advance, ScoreCrossStaffClock.crossStaffDuration(note, crossStaff, safeBeats));
                }
                onset += advance;
                i = next;
            }
        }
        double voiceOnset = voiceBeatInMeasure(target, notes, safeBeats);
        return alignedCrossStaffOnset(target, notes, safeBeats, voiceOnset);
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
                || sharedShortRestRhythm(target, notes, groups, safeBeats)) {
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
        double[] durations = stabilizedDurations(groups, safeBeats);
        double tailStart = ScoreRhythmGeometry.contiguousTailRunStart(groups, durations, safeBeats);
        if (Double.isFinite(tailStart)) {
            double onset = tailStart;
            for (int i = 0; i < groups.size(); i++) {
                if (groups.get(i).contains(target)) return onset;
                onset += durations[i];
            }
        }
        double grid = rhythmicGrid(voice);
        float systemHeaderShift = systemHeaderShift(target, notes);
        float firstPosition = ScoreSystemGeometry.correctedSystemPosition(groups.get(0).position, systemHeaderShift);
        boolean startsAtBarline =
                startsAtBarline(target, notes, groups, durations, safeBeats, firstPosition);
        boolean fillsMeasure = ScoreRhythmGeometry.fillsMeasure(durations, safeBeats);
        boolean overfillsMeasure = ScoreRhythmGeometry.overfillsMeasure(durations, safeBeats);
        double positionPerBeat = ScoreRhythmGeometry.learnedPositionPerBeat(groups, durations, safeBeats);
        double firstSpatial = ScoreRhythmGeometry.quantize(firstPosition * safeBeats, grid);
        boolean underDetectedMeasure =
                ScoreRhythmGeometry.underDetectedMeasure(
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
            if (!ScoreRhythmGeometry.completePrintedRestRhythm(groups, beatsPerMeasure)
                    && !ScoreRhythmGeometry.completeWrittenRhythm(groups, beatsPerMeasure)) continue;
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
                if (groups.isEmpty() || !groups.get(0).contains(anchor) || ScoreRhythmGeometry.leadingRest(groups) > 0)
                    continue;
                double total = 0;
                for (RhythmGroup group : groups)
                    total += group.writtenDuration() + ScoreRhythmGeometry.followingRest(group);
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
                ScoreSystemGeometry.correctedSystemPosition((float) (positionTotal / aligned.size()), headerShift);
        float firstPosition = 1;
        for (ScoreNoteEvent note : measure)
            firstPosition =
                    Math.min(
                            firstPosition,
                            ScoreSystemGeometry.correctedSystemPosition(note.positionInMeasure(), headerShift));

        float ordinaryLimit = MAX_ORDINARY_MEASURE_INSET;
        for (ScoreNoteEvent note : aligned) {
            float learnedInset = learnedLeadingInset(note, allNotes);
            if (Float.isFinite(learnedInset) && learnedInset <= MAX_LEARNABLE_MEASURE_INSET)
                ordinaryLimit = Math.max(ordinaryLimit, learnedInset + LEARNED_INSET_TOLERANCE);
        }
        boolean startsAtBarline = firstPosition <= ordinaryLimit;
        double sharedGrid = rhythmicGrid(measure);
        double spatialOnset =
                ScoreRhythmGeometry.quantize(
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
        if (hasIndependentDuration(target, notes)) return advanceDurationBeats(target);
        if (target == null || notes == null || notes.isEmpty()) return advanceDurationBeats(target);
        List<ScoreNoteEvent> phrase = ScoreCrossStaffClock.crossStaffPhrase(target, notes, beatsPerMeasure);
        if (!phrase.isEmpty()) return ScoreCrossStaffClock.crossStaffDuration(target, phrase, beatsPerMeasure);
        List<RhythmGroup> groups = rhythmGroups(measureVoice(target, notes));
        double safeBeats =
                Float.isFinite(beatsPerMeasure)
                        ? Math.max(.125, Math.min(128, beatsPerMeasure))
                        : Double.NaN;
        if (parallelWrittenClock(groups, safeBeats) != null) return advanceDurationBeats(target);
        if (ScoreRhythmGeometry.completePrintedRestRhythm(groups, safeBeats)
                || sharedShortRestRhythm(target, notes, groups, safeBeats))
            return advanceDurationBeats(target);
        double[] durations = ScoreRhythmGeometry.implicitDottedTripletDurations(groups, safeBeats);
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

    public static double absoluteBeat(
            ScoreNoteEvent note, List<ScoreNoteEvent> notes, float beatsPerMeasure) {
        if (note == null) return 0;
        double safeBeats = Math.max(.125, Math.min(128, beatsPerMeasure));
        return Math.max(0, note.measureIndex()) * safeBeats
                + beatInMeasure(note, notes, beatsPerMeasure);
    }

    /** Matching explicit closing silence on every stave proves a shorter written bar.
     * Its engraving may fill a nominal full-bar width, so positions cannot add beats. */
    private static boolean sharedShortRestRhythm(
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
                            && !grace(note)) voice.add(note);
                double other = ScoreRhythmGeometry.restBoundedSpan(rhythmGroups(voice));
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
            double written = writtenDurationBeats(note);
            if (grace(note) || note.crossStaffBeam() || note.followingRestBeats() != 0
                    || !Double.isFinite(written) || Math.abs(written - duration) >= .001)
                return Double.NaN;
        }
        return duration;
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
                                ScoreRhythmGeometry.rhythmicBeamCount(note) <= 0
                                        ? .25
                                        : 1.0 / (1 << ScoreRhythmGeometry.rhythmicBeamCount(note)));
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
        double silence = ScoreRhythmGeometry.leadingRest(groups);
        for (RhythmGroup group : groups) silence += ScoreRhythmGeometry.followingRest(group);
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
        double[] continued = ScoreRhythmGeometry.continuedPrintedTuplets(groups, raw, beatsPerMeasure);
        if (continued != null) return continued;
        // Repeated equal triplets are sometimes engraved without another numeral.
        // Accept only a complete, uniform beamed lane whose exact 3:2 ratio fills
        // the selected meter; arbitrary overfull or partly missing bars stay optical.
        if (ScoreRhythmGeometry.implicitTriplets(groups, raw, beatsPerMeasure)) {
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
                        || !ScoreRhythmGeometry.denseMissingBeam(groups, index)) continue;
                double candidate = ScoreRhythmGeometry.durationForBeam(left, 0);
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
                    || ScoreRhythmGeometry.hasEngravedQuarterSlot(groups, index)) continue;
            if (groups.get(index - 1).hasTuplet() || groups.get(index + 1).hasTuplet()) continue;
            int leftBeams = groups.get(index - 1).beamCount();
            int rightBeams = groups.get(index + 1).beamCount();
            if (leftBeams <= 0 || leftBeams != rightBeams || !ScoreRhythmGeometry.denseMissingBeam(groups, index))
                continue;
            raw[index] =
                    result[index] = ScoreRhythmGeometry.durationForBeam(leftBeams, ScoreRhythmGeometry.recoveredBeamDots(groups, index));
        }
        // At the first/last note there are not two neighbours to vote. Recover only when the
        // adjacent beamed note and the local engraved slot agree with the measure's ordinary gap.
        ScoreRhythmGeometry.recoverEdgeBeam(groups, raw, result, 0, 1);
        ScoreRhythmGeometry.recoverEdgeBeam(groups, raw, result, groups.size() - 1, groups.size() - 2);
        ScoreRhythmGeometry.stabilizeEqualSpacingRuns(groups, raw, result);
        ScoreRhythmGeometry.raiseToGeometricSubdivisionFloor(groups, result, beatsPerMeasure);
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

    static boolean hasImplicitDottedTriplet(
            ScoreNoteEvent note, List<ScoreNoteEvent> notes, float beats) {
        if (grace(note) || note.beamCount() == 0 || note.tupletDivisor() != 1) return false;
        List<RhythmGroup> groups = rhythmGroups(measureVoice(note, notes));
        return ScoreRhythmGeometry.implicitDottedTripletDurations(groups, beats) != null;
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

    private static boolean startsAtBarline(
            ScoreNoteEvent target,
            List<ScoreNoteEvent> allNotes,
            List<RhythmGroup> groups,
            double[] durations,
            double beatsPerMeasure,
            float correctedFirstPosition) {
        if (groups.isEmpty()) return false;
        // A fully written measure cannot also contain a leading rest without overflowing.
        if (ScoreRhythmGeometry.fillsMeasure(durations, beatsPerMeasure)) return true;

        float learnedInset = learnedLeadingInset(target, allNotes);
        float ordinaryLimit = MAX_ORDINARY_MEASURE_INSET;
        if (Float.isFinite(learnedInset) && learnedInset <= MAX_LEARNABLE_MEASURE_INSET)
            ordinaryLimit = Math.max(ordinaryLimit, learnedInset + LEARNED_INSET_TOLERANCE);
        return correctedFirstPosition <= ordinaryLimit;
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

}
