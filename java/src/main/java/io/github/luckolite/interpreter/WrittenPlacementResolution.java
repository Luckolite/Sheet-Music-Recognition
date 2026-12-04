// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.ScorePlacementMap.Clocks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Resolves grouped written placements and transports their proved note ownership. */
final class WrittenPlacementResolution {
    private WrittenPlacementResolution() {}

    /** Discard provisional grace marks whose optical owner cannot supply a pitched clock. */
    static List<ScoreNoteEvent> retainSupportedOpticalGrace(List<ScoreNoteEvent> notes) {
        if (notes.stream().noneMatch(ScoreNoteTiming::grace)
                || notes.stream().noneMatch(n -> n.kind() == ScoreNoteEvent.Kind.UNPITCHED))
            return notes;
        List<ScoreNoteEvent> retained = new ArrayList<>(notes);
        try (var timing = ScoreNoteTiming.beginTimingSession()) {
            for (int index = 0; index < notes.size(); index++) {
                var target = notes.get(index);
                if (!ScoreNoteTiming.grace(target)) continue;
                ScoreNoteEvent principal = null;
                if (target.kind() != ScoreNoteEvent.Kind.UNPITCHED) {
                    boolean afterTarget = false;
                    for (var event : ScoreNoteTiming.measureVoice(target, notes)) {
                        if (event == target) afterTarget = true;
                        if (ScoreNoteTiming.grace(event) && event.kind() != ScoreNoteEvent.Kind.UNPITCHED) continue;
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

    /** Recomputes affected grace groups using the retained written principals. */
    static Clocks editedClocks(
            List<ScoreNoteEvent> source,
            List<ScoreNoteEvent> changed,
            Map<Integer, ScoreRhythmProjection.Placement> playback,
            Map<Integer, ScoreNoteTiming.WrittenPlacement> written,
            List<Integer> owners) {
        var selected = new HashSet<>(owners);
        var graceMeasures = new HashSet<Integer>();
        for (int i = 0; i < source.size(); i++)
            if (!selected.contains(i) && (source.get(i).articulations() & NoteOrnament.GRACE) != 0)
                graceMeasures.add(source.get(i).measureIndex());
        var result = new LinkedHashMap<>(ScorePlacementMap.edited(source, changed, playback, owners));
        var print = new LinkedHashMap<>(ScorePlacementMap.writtenByOwners(written, source, owners));
        print.keySet().retainAll(result.keySet());
        if (!playback.isEmpty())
            for (int measure : graceMeasures) {
                var groups = new HashMap<String, List<Integer>>();
                for (int i = 0; i < changed.size(); i++)
                    if (changed.get(i).measureIndex() == measure) {
                        var p = print.get(i);
                        if (p == null)
                            throw new IllegalArgumentException(
                                    "Changed grace measure has no complete written clock");
                        if (p.grace())
                            groups.computeIfAbsent(
                                            p.principalIndex() + ":" + p.afterGrace(),
                                            ignored -> new ArrayList<>())
                                    .add(i);
                    }
                for (var group : groups.values()) {
                    group.sort(Comparator.comparingInt(i -> print.get(i).ordinal()));
                    var first = print.get(group.get(0));
                    var main = print.get(first.principalIndex());
                    if (main == null || main.grace())
                        throw new IllegalArgumentException(
                                "Changed grace group lost its principal");
                    double budget = Math.min(.25, main.durationBeats() * .25);
                    for (int ordinal = 0; ordinal < group.size(); ordinal++) {
                        int i = group.get(ordinal);
                        var p = print.get(i);
                        print.put(
                                i,
                                new ScoreNoteTiming.WrittenPlacement(
                                        p.onsetBeats(),
                                        p.durationBeats(),
                                        p.principalIndex(),
                                        ordinal,
                                        p.afterGrace(),
                                        100 * budget / group.size() / main.durationBeats()));
                    }
                }
                for (int i = 0; i < changed.size(); i++)
                    if (changed.get(i).measureIndex() == measure) {
                        var p = print.get(i);
                        var old = playback.get(owners.get(i));
                        if (old == null)
                            throw new IllegalArgumentException(
                                    "Changed grace measure has no playback clock");
                        double onset = p.onsetBeats(), duration = p.durationBeats();
                        if (p.grace()) {
                            var main = print.get(p.principalIndex());
                            var group = groups.get(p.principalIndex() + ":" + p.afterGrace());
                            double budget = Math.min(.25, main.durationBeats() * .25);
                            onset =
                                    main.onsetBeats()
                                            + (p.afterGrace() ? main.durationBeats() - budget : 0)
                                            + p.ordinal() * budget / group.size();
                            duration = budget / group.size();
                        } else {
                            double before =
                                    groups.containsKey(i + ":false")
                                            ? Math.min(.25, p.durationBeats() * .25)
                                            : 0;
                            double after =
                                    groups.containsKey(i + ":true")
                                            ? Math.min(.25, p.durationBeats() * .25)
                                            : 0;
                            onset += before;
                            duration -= before + after;
                        }
                        result.put(
                                i,
                                new ScoreRhythmProjection.Placement(
                                        onset, duration, old.independentDuration()));
                    }
            }
        return new Clocks(ScorePlacementMap.validated(result, changed.size()), ScorePlacementMap.validatedWritten(print, changed));
    }

    static void resolveGroups(
            List<ScoreNoteEvent> notes,
            ScoreMeterMap meter,
            LinkedHashMap<Integer, ScoreNoteTiming.WrittenPlacement> result,
            HashMap<Integer, List<Integer>> indices) {
        for (var group : indices.entrySet()) {
            var measureNotes = group.getValue().stream().map(notes::get).toList();
            for (int i : group.getValue()) {
                var note = notes.get(i);
                var p =
                        ScoreNoteTiming.writtenPlacement(
                                        note,
                                        measureNotes,
                                        meter.beatsInMeasure(note.measureIndex()))
                                .orElseThrow(
                                        () ->
                                                new IllegalArgumentException(
                                                        "A note has no proved written placement"));
                int principal = p.grace() ? group.getValue().get(p.principalIndex()) : -1;
                result.put(
                        i,
                        new ScoreNoteTiming.WrittenPlacement(
                                p.onsetBeats(),
                                p.durationBeats(),
                                principal,
                                p.ordinal(),
                                p.afterGrace(),
                                p.stealPercent()));
            }
        }
    }

    static Map<Integer, ScoreNoteTiming.WrittenPlacement> projectWrittenByOwners(
            Map<Integer, ScoreNoteTiming.WrittenPlacement> placements,
            List<ScoreNoteEvent> source,
            List<Integer> owners,
            List<List<Integer>> aliases,
            boolean requireCompleteGroups) {
        var checked = ScorePlacementMap.validatedWritten(placements, source);
        var indices = new HashMap<Integer, Integer>();
        for (int i = 0; i < owners.size(); i++) {
            int owner = owners.get(i);
            if (owner < 0 || owner >= source.size() || indices.put(owner, i) != null)
                throw new IllegalArgumentException("Invalid selected written note owner");
        }
        if (!aliases.isEmpty()) {
            if (aliases.size() != owners.size())
                throw new IllegalArgumentException("Incomplete selected written aliases");
            var seen = new HashSet<Integer>();
            for (int i = 0; i < aliases.size(); i++) {
                var group = aliases.get(i);
                if (group.isEmpty() || !group.contains(owners.get(i)))
                    throw new IllegalArgumentException(
                            "A selected representative lost its producer aliases");
                for (int owner : group) {
                    if (owner < 0 || owner >= source.size() || !seen.add(owner))
                        throw new IllegalArgumentException("Ambiguous selected written aliases");
                    if (group.size() > 1
                            && (source.get(owner).kind() != ScoreNoteEvent.Kind.PITCHED
                                    || ((source.get(owner).articulations()
                                                            ^ source.get(owners.get(i))
                                                                    .articulations())
                                                    & NoteOrnament.GRACE)
                                            != 0
                                    || source.get(owner).measureIndex()
                                            != source.get(owners.get(i)).measureIndex()))
                        throw new IllegalArgumentException(
                                "Only proved simultaneous same-kind unisons may share aliases");
                    indices.put(owner, i);
                }
            }
            for (int i = 0; i < aliases.size(); i++)
                if (aliases.get(i).size() > 1) {
                    var representative = checked.get(owners.get(i));
                    for (int owner : aliases.get(i)) {
                        var clock = checked.get(owner);
                        if ((source.get(owner).articulations() & NoteOrnament.GRACE) != 0
                                && (clock == null || representative == null))
                            throw new IllegalArgumentException(
                                    "Merged grace aliases need complete retained written clocks");
                        if (clock == null || representative == null) continue;
                        if (clock.grace() != representative.grace()
                                || Double.compare(clock.onsetBeats(), representative.onsetBeats())
                                        != 0
                                || Double.compare(
                                                clock.durationBeats(),
                                                representative.durationBeats())
                                        != 0
                                || clock.grace()
                                        && (clock.ordinal() != representative.ordinal()
                                                || clock.afterGrace() != representative.afterGrace()
                                                || Double.compare(
                                                                clock.stealPercent(),
                                                                representative.stealPercent())
                                                        != 0
                                                || indices.get(clock.principalIndex()) == null
                                                || !indices.get(clock.principalIndex())
                                                        .equals(
                                                                indices.get(
                                                                        representative
                                                                                .principalIndex()))))
                            throw new IllegalArgumentException(
                                    "Merged aliases have conflicting written ownership or clocks");
                    }
                }
        }
        var result = new LinkedHashMap<Integer, ScoreNoteTiming.WrittenPlacement>();
        for (int i = 0; i < owners.size(); i++) {
            var p = checked.get(owners.get(i));
            if (p == null) continue;
            int principal = -1;
            if (p.grace()) {
                Integer selectedPrincipal = indices.get(p.principalIndex());
                if (selectedPrincipal == null)
                    throw new IllegalArgumentException(
                            "A selected grace note lost its written principal");
                int representative = owners.get(selectedPrincipal);
                if (representative != p.principalIndex()) {
                    var original = checked.get(p.principalIndex());
                    var retained = checked.get(representative);
                    if (original == null
                            || retained == null
                            || original.grace()
                            || retained.grace()
                            || Double.compare(original.onsetBeats(), retained.onsetBeats()) != 0
                            || Double.compare(original.durationBeats(), retained.durationBeats())
                                    != 0)
                        throw new IllegalArgumentException(
                                "A merged grace principal has conflicting written clocks");
                }
                principal = selectedPrincipal;
            }
            result.put(
                    i,
                    new ScoreNoteTiming.WrittenPlacement(
                            p.onsetBeats(),
                            p.durationBeats(),
                            principal,
                            p.ordinal(),
                            p.afterGrace(),
                            p.stealPercent()));
        }
        return requireCompleteGroups
                ? ScorePlacementMap.validatedWritten(result, owners.stream().map(source::get).toList())
                : Map.copyOf(result);
    }

}
