// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Three sixteenth octaves and an eighth with a hooked sixteenth, followed by a literal dotted rest. */
final class OctavesBeforeDottedRest {
    private static final String PREFIX = "octaves-before-dotted-rest:";
    private static final List<Integer> FIRST_BRIDGES = List.of(3, 3);
    private static final List<Integer> LAST_BRIDGES = List.of(1);
    private static final List<ScoreBeamSource.Hook> LAST_HOOK = List.of(
            new ScoreBeamSource.Hook(1, 2, ScoreBeamSource.Direction.BACKWARD));
    private static final int[] BEAMS = {2, 2, 2, 1, 2};
    private static final double[] ATTACKS = {0, .25, .5, .75, 1.25};

    private OctavesBeforeDottedRest() {}

    private record Run(int measure, ScoreRestEvent rest, List<List<Integer>> columns) {}
    private record Beam(List<List<Integer>> columns, List<Integer> bridges, List<ScoreBeamSource.Hook> hooks) {}

    static ScorePageInterpretation capture(ScorePageInterpretation score, byte[] prepared, byte[] original,
            int width, int height, int page) {
        var runs = runs(score);
        if (runs.isEmpty()) return score;
        var source = score.beamSource();
        var groups = new ArrayList<>(source.groups());
        var origins = new ArrayList<>(source.noteOrigins());
        var used = new HashSet<ScoreBeamSource.Anchor>();
        groups.forEach(g -> g.columns().forEach(c -> used.addAll(c.members())));
        source.detachedColumns().forEach(c -> used.addAll(c.members()));
        origins.forEach(o -> o.ifPresent(used::add));
        for (var run : runs) {
            var owners = run.columns().stream().flatMap(List::stream).toList();
            if (owners.stream().anyMatch(i -> origins.get(i).isPresent()
                    || used.contains(new ScoreBeamSource.Anchor(page, i)))) continue;
            float gap = RestLedMixedBeamRun.gap(score.notes(), owners, height);
            if (!Float.isFinite(gap) || !proves(score, run, original, width, height, gap)
                    || prepared != original && !proves(score, run, prepared, width, height, gap)) continue;
            groups.add(group(page, run.columns().subList(0, 3), FIRST_BRIDGES, List.of(), origins));
            groups.add(group(page, run.columns().subList(3, 5), LAST_BRIDGES, LAST_HOOK, origins));
        }
        return groups.size() == source.groups().size() ? score
                : score.withBeamSource(new ScoreBeamSource(groups, source.detachedColumns(), origins));
    }

    static Map<ScoreNoteEvent, Double> onsets(ScorePageInterpretation score) {
        if (score.beamSource().groups().stream().noneMatch(g -> g.id().startsWith(PREFIX))) return Map.of();
        var beams = new HashSet<Beam>();
        for (var group : score.beamSource().resolve().groups()) {
            var source = group.source();
            if (!source.id().startsWith(PREFIX) || source.tupletMark() != null
                    || group.columns().stream().anyMatch(c -> !c.usable())) continue;
            beams.add(new Beam(group.columns().stream().map(c -> c.owners().stream().sorted().toList()).toList(),
                    source.bridges(), source.hooks()));
        }
        var result = new IdentityHashMap<ScoreNoteEvent, Double>();
        for (var run : runs(score)) {
            var columns = run.columns();
            if (!beams.contains(new Beam(columns.subList(0, 3), FIRST_BRIDGES, List.of()))
                    || !beams.contains(new Beam(columns.subList(3, 5), LAST_BRIDGES, LAST_HOOK))) continue;
            for (int i = 0; i < columns.size(); i++)
                for (int owner : columns.get(i)) result.put(score.notes().get(owner), ATTACKS[i]);
        }
        return result;
    }

    private static ScoreBeamSource.Group group(int page, List<List<Integer>> owners, List<Integer> bridges,
            List<ScoreBeamSource.Hook> hooks, List<Optional<ScoreBeamSource.Anchor>> origins) {
        var columns = new ArrayList<ScoreBeamSource.Column>();
        for (var column : owners) {
            var anchors = new ArrayList<ScoreBeamSource.Anchor>();
            for (int owner : column) {
                var anchor = new ScoreBeamSource.Anchor(page, owner);
                origins.set(owner, Optional.of(anchor));
                anchors.add(anchor);
            }
            columns.add(new ScoreBeamSource.Column(anchors));
        }
        return new ScoreBeamSource.Group(PREFIX + page + ":" + owners.get(0).get(0), columns, bridges, hooks);
    }

    private static List<Run> runs(ScorePageInterpretation score) {
        var restCounts = new HashMap<Integer, Integer>();
        var rests = new HashMap<Integer, ScoreRestEvent>();
        for (var rest : score.rests()) {
            if (rest.staffCount() != 2 || rest.staffIndex() != 0) continue;
            restCounts.merge(rest.measureIndex(), 1, Integer::sum);
            if (rest.kind() == ScoreRestEvent.Kind.LITERAL && rest.durationBeats() == .75
                    && rest.positionInMeasure() > .50f && rest.positionInMeasure() < .92f)
                rests.put(rest.measureIndex(), rest);
        }
        var runs = new ArrayList<Run>();
        for (var entry : rests.entrySet()) {
            int measure = entry.getKey();
            if (restCounts.get(measure) != 1 || measure <= 0 || measure >= score.measures().size() - 1) continue;
            var upper = new ArrayList<Integer>();
            var notes = score.notes();
            for (int i = 0; i < notes.size(); i++) {
                var note = notes.get(i);
                if (note.measureIndex() == measure && note.staffCount() == 2 && note.staffIndex() == 0) upper.add(i);
            }
            if (upper.size() != 10) continue;
            upper.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
            var columns = columns(notes, upper, entry.getValue());
            if (!columns.isEmpty()) runs.add(new Run(measure, entry.getValue(), columns));
        }
        return runs;
    }

    private static List<List<Integer>> columns(List<ScoreNoteEvent> notes, List<Integer> upper, ScoreRestEvent rest) {
        var columns = new ArrayList<List<Integer>>(5);
        var opening = notes.get(upper.get(0));
        float previous = 0;
        for (int i = 0; i < BEAMS.length; i++) {
            int a = upper.get(2 * i), b = upper.get(2 * i + 1);
            var left = notes.get(a);
            var right = notes.get(b);
            float advance = left.positionInMeasure() - previous;
            if (i == 0 && (advance < .015f || advance > .15f)
                    || i > 0 && (advance < .045f || advance > .31f)
                    || right.positionInMeasure() - left.positionInMeasure() > .013f
                    || Math.abs(left.staffStep() - right.staffStep()) != 7
                    || !owner(left, opening, i) || !owner(right, opening, i)) return List.of();
            columns.add(a < b ? List.of(a, b) : List.of(b, a));
            previous = left.positionInMeasure();
        }
        float restGap = rest.positionInMeasure() - previous;
        return restGap >= .04f && restGap <= .22f ? columns : List.of();
    }

    private static boolean owner(ScoreNoteEvent note, ScoreNoteEvent opening, int column) {
        return note.kind() == ScoreNoteEvent.Kind.PITCHED && note.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && note.clefBottomDiatonic() == opening.clefBottomDiatonic() && note.stemDirection() == -1
                && note.beamCount() == BEAMS[column] && !note.crossStaffBeam() && note.boundaryTies() == 0
                && (column == 0 || !note.tiedFromPrevious()) && note.augmentationDots() == 0
                && note.tupletDivisor() == 1 && note.tupletNormalNotes() == 1 && note.leadingRestBeats() == 0
                && note.followingRestBeats() == (column == 4 ? .75f : 0)
                && (note.articulations() & NoteOrnament.GRACE) == 0;
    }

    private static boolean proves(ScorePageInterpretation score, Run run, byte[] ink, int width, int height, float gap) {
        var bar = score.measures().get(run.measure());
        var notes = score.notes();
        var stems = new ArrayList<PairedTremoloInk.Stem>(5);
        for (var column : run.columns()) {
            var stem = RestLedMixedBeamRun.stemColumn(bar, notes, column, ink, width, height, gap);
            if (stem == null) return false;
            stems.add(stem);
        }
        var last = stems.get(4);
        var shaft = new PrintedBeamShafts.Shaft(last.x(), last.x(), last.headY(), last.endY(), 1, List.of());
        if (!rail(ink, width, height, stems, 0, gap, 2) || !rail(ink, width, height, stems, 1, gap, 2)
                || rail(ink, width, height, stems, 2, gap, 1) || !rail(ink, width, height, stems, 3, gap, 1)
                || rail(ink, width, height, stems, 3, gap, 2)
                || !ClosedDottedHookCadence.staffJoinedBackwardHook(ink, width, height, shaft, gap)) return false;
        var rest = run.rest();
        float x = RestLedMixedBeamRun.x(bar, rest.positionInMeasure(), width), y = rest.pageY() * height;
        float restHeight = rest.pageHeight() * height;
        if (restHeight < 1.25f * gap || restHeight > 2.05f * gap || !restBody(ink, width, height, x, y, gap))
            return false;
        var column = run.columns().get(4);
        var a = notes.get(column.get(0));
        var b = notes.get(column.get(1));
        var low = a.staffStep() < b.staffStep() ? a : b;
        float bottom = low.pageY() * height + low.staffStep() * gap * .5f;
        var frame = PrintedDirectionStaff.printedRules(ink, width, height, x, bottom, gap);
        if (frame == null) return false;
        var staff = new SixteenthRestDetector.Staff(frame[0] - 4 * frame[1], frame[0], frame[1], 0, 2);
        var dots = PrintedRestDotEvidence.augmentationDots(ink, width, height, staff, Math.round(x + .55f * gap),
                bar, notes, run.measure());
        return dots.size() == 1 && Math.abs(dots.get(0).y() - (y - .4f * gap)) < .24f * gap;
    }

    private static boolean rail(byte[] ink, int width, int height, List<PairedTremoloInk.Stem> stems,
            int left, float gap, int rails) {
        return OpposedOpeningChordVoices.rail(ink, width, height, stems.get(left), stems.get(left + 1), gap, -1, rails);
    }

    private static boolean restBody(byte[] ink, int width, int height, float x, float y, float gap) {
        // The compact bulb lies left of the rest's long, leaning tail. Sample clear space between staff rules.
        for (float offset : new float[]{-.48f, -.35f, -.22f})
            if (!inkRun(ink, width, height, x - .21f * gap, y + offset * gap, .14f * gap)) return false;
        for (float offset : new float[]{.29f, .44f, .59f, .74f})
            if (!inkRun(ink, width, height, x + (.25f - .27f * offset) * gap, y + offset * gap, .10f * gap))
                return false;
        return true;
    }

    private static boolean inkRun(byte[] ink, int width, int height, float x, float y, float radius) {
        int row = Math.round(y), left = Math.round(x - radius), right = Math.round(x + radius);
        if (row < 0 || row >= height || left < 0 || right >= width) return false;
        int dark = 0;
        for (int col = left; col <= right; col++) if ((ink[row * width + col] & 255) < 165) dark++;
        return dark * 2 > right - left + 1;
    }
}
