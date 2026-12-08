// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

/** Resolve unnumbered eighth-note triplets when the complete mixed-beam bar closes the clock. */
final class ClosedArpeggioTriplets {
    private ClosedArpeggioTriplets() {}

    static ScorePageInterpretation restore(ScorePageInterpretation score, ScoreMeterChange initial,
            byte[] gray, byte[] raw, int width, int height) {
        if (gray == null || raw == null || gray.length != (long) width * height
                || raw.length != gray.length) return score;
        var bars = score.measures();
        var notes = score.notes();
        var beams = score.beamSource();
        if (beams.noteOrigins().size() != notes.size()) return score;
        var rows = new ArrayList<List<Integer>>(bars.size());
        for (int i = 0; i < bars.size(); i++) rows.add(new ArrayList<>());
        for (int i = 0; i < notes.size(); i++) rows.get(notes.get(i).measureIndex()).add(i);
        var hasRest = new java.util.BitSet(bars.size());
        for (var rest : score.rests()) hasRest.set(rest.measureIndex());
        var meter = initial;
        int nextMeter = 0;
        List<ScoreNoteEvent> repaired = null;
        java.util.BitSet aliases;
        if (ClosedArpeggioTripletPolicy.RECOVER_DOTTED_TRANSITIONS)
            aliases = new java.util.BitSet(notes.size());
        for (int i = 0; i < bars.size(); i++) {
            while (nextMeter < score.meterChanges().size()
                    && score.meterChanges().get(nextMeter).measureIndex() <= i)
                meter = score.meterChanges().get(nextMeter++);
            var row = rows.get(i);
            var bar = bars.get(i);
            if (meter == null || meter.numerator() != 4 || meter.denominator() != 4
                    || (ClosedArpeggioTripletPolicy.RECOVER_DOTTED_TRANSITIONS
                            ? row.size() != 14 && row.size() != 15 : row.size() != 14)
                    || hasRest.get(i) || bar.cadenceQuarterBeats() != 0) continue;
            row.sort(Comparator.comparingDouble(j -> notes.get(j).positionInMeasure()));
            List<Integer> owners;
            if (ClosedArpeggioTripletPolicy.RECOVER_DOTTED_TRANSITIONS) {
                owners = ClosedArpeggioDottedTransition.dottedTransitionOwners(bar, notes, row, gray, raw, width, height);
                if (!owners.isEmpty()) {
                    var projected = ClosedArpeggioDottedTransition.projectDottedTransition(beams, row, owners);
                    if (projected == beams) continue;
                    beams = projected;
                    if (repaired == null) repaired = new ArrayList<>(notes);
                    for (int j = 0; j < owners.size(); j++) {
                        int index = owners.get(j);
                        var note = notes.get(index);
                        if (j < 6) note = note.withTupletRatio(3, 2);
                        else note = ClosedDottedHookCadence.rhythm(note, j % 2 == 0 ? 2 : 3, j % 2 == 0 ? 1 : 0);
                        repaired.set(index, note);
                    }
                    if (row.size() > owners.size()) aliases.set(row.get(2));
                    continue;
                }
                if (row.size() != 14) continue;
            }
            var music = row.stream().map(notes::get).toList();
            if (!ClosedArpeggioTripletEvidence.matchesNotes(music) || !ClosedArpeggioTripletEvidence.matchesArpeggio(music)
                    || !ClosedArpeggioTripletEvidence.provesRails(gray, width, height, bar, music)
                    || !ClosedArpeggioTripletEvidence.provesRails(raw, width, height, bar, music)) continue;
            var updatedBeams = replaceGroups(beams, row);
            if (updatedBeams == beams) continue;
            beams = updatedBeams;
            if (repaired == null) repaired = new ArrayList<>(notes);
            for (int j = 0; j < 6; j++)
                repaired.set(row.get(j), music.get(j).withTupletRatio(3, 2));
        }
        if (ClosedArpeggioTripletPolicy.RECOVER_DOTTED_TRANSITIONS) {
            if (repaired == null) return score;
            var retained = IntStream.range(0, notes.size()).filter(i -> !aliases.get(i)).boxed().toList();
            return score.withBeamSource(beams).withNotes(retained.stream().map(repaired::get).toList(), retained);
        }
        return repaired == null ? score : score.withNotes(repaired,
                IntStream.range(0, notes.size()).boxed().toList()).withBeamSource(beams);
    }

    private static ScoreBeamSource replaceGroups(ScoreBeamSource source, List<Integer> owners) {
        return replaceGroups(source, owners,
                List.of(List.of(1, 1), List.of(1, 1), List.of(3, 3, 3), List.of(3, 3, 3)), 2);
    }

    static ScoreBeamSource replaceGroups(ScoreBeamSource source, List<Integer> owners,
            List<List<Integer>> bridges, int initialTuplets) {
        return replaceColumnGroups(source, owners.stream().map(List::of).toList(), bridges, initialTuplets);
    }

    static ScoreBeamSource replaceColumnGroups(ScoreBeamSource source, List<List<Integer>> owners,
            List<List<Integer>> bridges, int initialTuplets) {
        var columns = new ArrayList<ScoreBeamSource.Column>(owners.size());
        var anchors = new ArrayList<ScoreBeamSource.Anchor>();
        for (var indices : owners) {
            var origins = indices.stream().map(source.noteOrigins()::get).toList();
            if (origins.stream().anyMatch(Optional::isEmpty)) return source;
            var members = origins.stream().map(Optional::orElseThrow).toList();
            if (new HashSet<>(members).size() != members.size()
                    || members.stream().anyMatch(a -> a.pageIndex() != members.get(0).pageIndex())) return source;
            anchors.addAll(members);
            columns.add(new ScoreBeamSource.Column(members));
        }
        if (new HashSet<>(anchors).size() != anchors.size()
                || anchors.stream().anyMatch(a -> a.pageIndex() != anchors.get(0).pageIndex())
                || source.detachedColumns().stream().anyMatch(c -> c.members().stream().anyMatch(anchors::contains)))
            return source;
        var groups = new ArrayList<>(source.groups());
        int start = 0;
        for (int i = 0; i < bridges.size(); i++) {
            var masks = bridges.get(i);
            int end = start + masks.size() + 1;
            var groupColumns = columns.subList(start, end);
            start = end;
            var groupAnchors = groupColumns.stream().flatMap(c -> c.members().stream()).toList();
            var old = groups.stream().filter(g -> g.columns().stream()
                    .anyMatch(c -> c.members().stream().anyMatch(groupAnchors::contains))).toList();
            if (old.stream().anyMatch(g -> !groupColumns.containsAll(g.columns())
                    || !g.hooks().isEmpty() || g.tupletMark() != null)) return source;
            var first = groupAnchors.get(0);
            String id = old.isEmpty()
                    ? "printed-beam:" + first.pageIndex() + ":" + first.noteIndex() : old.get(0).id();
            int position = old.isEmpty() ? groups.size() : groups.indexOf(old.get(0));
            groups.removeAll(old);
            groups.add(position, new ScoreBeamSource.Group(id, groupColumns,
                    masks, List.of(), i < initialTuplets ? ScoreBeamSource.TupletMark.UNNUMBERED : null));
        }
        return new ScoreBeamSource(groups, source.detachedColumns(), source.noteOrigins());
    }
}
