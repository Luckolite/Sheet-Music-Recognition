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
import java.util.stream.IntStream;

/** A single dotted beam can carry three lower attacks beneath two independent upstem notes. */
final class BeamedDottedLedgerVoices {
    private static final List<Integer> RAILS = List.of(1, 1);
    private static final List<Double> ONSETS = List.of(0d, 0d, .75, 1.5, 1.5);

    private record Run(int measure, List<Integer> ids) {
        List<Integer> beam() { return List.of(ids.get(1), ids.get(2), ids.get(4)); }
    }

    private record Repair(Run run, int[] steps) {}

    private BeamedDottedLedgerVoices() {}

    static ScorePageInterpretation capture(ScorePageInterpretation score, byte[] prepared, byte[] original,
            int width, int height, int page) {
        var runs = runs(score);
        if (runs.isEmpty()) return score;
        var source = score.beamSource();
        var recovered = new ArrayList<ScoreBeamSource.Group>();
        var repairs = new HashMap<String, Repair>();
        var existingIds = source.groups().stream().map(ScoreBeamSource.Group::id)
                .collect(java.util.stream.Collectors.toSet());
        var notes = new ArrayList<>(score.notes());
        for (var run : runs) {
            if (run.ids.stream().anyMatch(i -> source.noteOrigins().get(i).isPresent()
                    || score.clockContextSource().ownsNote(i))) continue;
            var bar = score.measures().get(run.measure);
            var first = notes.get(run.ids.get(0));
            var lower = notes.get(run.ids.get(1));
            float gap = (lower.pageY() - first.pageY()) * height * .5f;
            if (gap < 12 || gap > 24) continue;
            int[] originalSteps = prove(original, width, height, bar, notes, run, gap);
            if (originalSteps == null || prepared != original && !java.util.Arrays.equals(originalSteps,
                    prove(prepared, width, height, bar, notes, run, gap))) continue;
            String id = "dotted-ledger-beam:" + page + ":" + run.beam().get(0);
            if (existingIds.contains(id)) continue;
            var columns = run.beam().stream().map(i -> new ScoreBeamSource.Column(
                    List.of(new ScoreBeamSource.Anchor(page, i)))).toList();
            recovered.add(new ScoreBeamSource.Group(id, columns, RAILS, List.of()));
            repairs.put(id, new Repair(run, originalSteps));
        }
        if (recovered.isEmpty()) return score;
        var captured = ScoreBeamSource.capture(page, notes.size(), recovered, List.of());
        var merged = PrintedBeamSource.supplement(source, captured, page);
        if (merged == source) return score;
        var replaced = new HashSet<Integer>();
        for (var group : merged.groups()) {
            var repair = repairs.get(group.id());
            if (repair == null) continue;
            for (int n = 0; n < repair.run.ids.size(); n++) {
                int i = repair.run.ids.get(n);
                var note = notes.get(i);
                boolean down = n != 0 && n != 3;
                notes.set(i, note.withStaffStep(repair.steps[n])
                        .withBeamDotsAndStem(n == 0 ? 0 : 1, 1, down ? -1 : 1));
                replaced.add(i);
            }
        }
        var edited = score.withNotes(notes, IntStream.range(0, notes.size()).boxed().toList());
        return edited.withBeamSource(merged)
                .withClockContextSource(edited.clockContextSource().withoutNoteObservations(replaced));
    }

    static void retainClock(ScorePageInterpretation score, Map<ScoreNoteEvent, Double> onsets,
            Map<ScoreNoteEvent, Double> durations) {
        var runs = runs(score);
        if (runs.isEmpty()) return;
        var beams = new HashSet<List<Integer>>();
        for (var group : score.beamSource().resolve().groups()) {
            if (!group.source().bridges().equals(RAILS) || !group.source().hooks().isEmpty()
                    || group.source().tupletMark() != null || group.columns().stream().anyMatch(
                            c -> !c.usable() || c.owners().size() != 1)) continue;
            beams.add(group.columns().stream().map(c -> c.owners().get(0)).toList());
        }
        for (var run : runs) {
            if (!beams.contains(run.beam()) || run.ids.stream().map(score.notes()::get)
                    .anyMatch(n -> n.augmentationDots() != 1)) continue;
            for (int k = 0; k < run.ids.size(); k++) {
                var note = score.notes().get(run.ids.get(k));
                onsets.put(note, ONSETS.get(k));
                durations.put(note, ScoreNoteTiming.writtenDurationBeats(note));
            }
        }
    }

    private static List<Run> runs(ScorePageInterpretation score) {
        var byMeasure = new HashMap<Integer, List<Integer>>();
        var blocked = new HashSet<Integer>();
        for (var rest : score.rests()) if (rest.staffIndex() == 0) blocked.add(rest.measureIndex());
        var notes = score.notes();
        for (int i = 0; i < notes.size(); i++) {
            var note = notes.get(i);
            if (note.staffCount() == 2 && note.staffIndex() == 0 && !blocked.contains(note.measureIndex()))
                byMeasure.computeIfAbsent(note.measureIndex(), unused -> new ArrayList<>()).add(i);
        }
        var result = new ArrayList<Run>();
        for (var entry : byMeasure.entrySet()) {
            var ids = entry.getValue();
            int m = entry.getKey();
            if (ids.size() != 5 || m < 0 || m >= score.measures().size() || m == 0 && score.openingPickup()) continue;
            ids.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
            orderDyad(notes, ids, 0);
            orderDyad(notes, ids, 3);
            if (matches(notes, ids)) result.add(new Run(m, ids));
        }
        return result;
    }

    private static void orderDyad(List<ScoreNoteEvent> notes, List<Integer> ids, int at) {
        if (notes.get(ids.get(at)).pageY() > notes.get(ids.get(at + 1)).pageY())
            java.util.Collections.swap(ids, at, at + 1);
    }

    private static boolean matches(List<ScoreNoteEvent> notes, List<Integer> ids) {
        var a = notes.get(ids.get(0));
        var b = notes.get(ids.get(1));
        var c = notes.get(ids.get(2));
        var d = notes.get(ids.get(3));
        var e = notes.get(ids.get(4));
        if (a.staffStep() != 0 || b.staffStep() != -4 || a.beamCount() != 0
                || a.unbeamedDurationBeats() != 1 || b.beamCount() != 1 || c.beamCount() != 1
                || d.beamCount() != 1 || e.beamCount() > 1
                || a.stemDirection() != 1 || b.stemDirection() != -1 || c.stemDirection() != -1
                || d.stemDirection() != 1 || e.stemDirection() != -1
                || a.positionInMeasure() > .13f || Math.abs(a.positionInMeasure() - b.positionInMeasure()) > .018f
                || Math.abs(d.positionInMeasure() - e.positionInMeasure()) > .018f) return false;
        float first = c.positionInMeasure() - b.positionInMeasure();
        float last = e.positionInMeasure() - c.positionInMeasure();
        if (first < .22f || last < .22f || first > .40f || last > .40f
                || Math.abs(first - last) > .055f) return false;
        for (int i : ids) {
            var n = notes.get(i);
            if (n.kind() != ScoreNoteEvent.Kind.PITCHED || n.visualSize() != ScoreNoteEvent.VisualSize.FULL
                    || n.clefBottomDiatonic() != ScoreNoteEvent.CLEF_TREBLE || n.boundaryTies() != 0
                    || n.crossStaffBeam() || n.leadingRestBeats() != 0 || n.followingRestBeats() != 0
                    || n.tupletDivisor() != 1 || n.tupletNormalNotes() != 1 || n.augmentationDots() > 1
                    || (n.articulations() & NoteOrnament.GRACE) != 0) return false;
        }
        return true;
    }

    private static int[] prove(byte[] ink, int width, int height, MeasureRegion bar,
            List<ScoreNoteEvent> notes, Run run, float gap) {
        float bottom = notes.get(run.ids.get(0)).pageY() * height;
        var steps = new int[run.ids.size()];
        var shafts = new ArrayList<PairedTremoloInk.Stem>();
        for (int k = 0; k < run.ids.size(); k++) {
            var note = notes.get(run.ids.get(k));
            float x = (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * width;
            float y = note.pageY() * height;
            if (!dot(ink, width, height, x, y, gap)) return null;
            // Ledger spacing can exceed the spacing of the long staff rules.
            var frame = PrintedDirectionStaff.printedRules(ink, width, height, x, bottom, gap * .86f);
            if (frame == null) return null;
            steps[k] = ledgerStep(ink, width, height, x, y, frame);
            if (steps[k] == Integer.MIN_VALUE || Math.abs(steps[k] - note.staffStep()) > 1) return null;
            if (k == 0 || k == 3) continue;
            var shaft = RepeatedTripleRailBass.traceInterruptedShaft(ink, width, height, x, y, gap, -1, 1.2f, 6);
            if (shaft == null) return null;
            shafts.add(shaft);
        }
        for (int k = 1; k < shafts.size(); k++) {
            if (!OpposedOpeningChordVoices.rail(ink, width, height, shafts.get(k - 1), shafts.get(k), gap, -1, 1))
                return null;
        }
        return steps;
    }

    private static int ledgerStep(byte[] ink, int width, int height, float x, float y, float[] frame) {
        float gap = frame[1];
        if (Math.abs(y - frame[0]) <= .24f * gap) return 0;
        int left = Math.round(x - .77f * gap), leftInside = Math.round(x - .60f * gap);
        int right = Math.round(x + .77f * gap), rightInside = Math.round(x + .60f * gap);
        int first = Math.round(frame[0] + .65f * gap), last = Math.round(y + .25f * gap);
        if (left < 0 || right >= width || first < 0 || last >= height || last - first > 4.5f * gap)
            return Integer.MIN_VALUE;
        float previous = frame[0];
        int lines = 0;
        for (int row = first; row <= last; row++) {
            if (!shortRule(ink, width, row, left, leftInside, rightInside, right)) continue;
            int begin = row;
            while (row < last && shortRule(ink, width, row + 1, left, leftInside, rightInside, right)) row++;
            float rule = (begin + row) * .5f;
            if (row - begin + 1 > .38f * gap || rule - previous < .83f * gap || rule - previous > 1.34f * gap)
                return Integer.MIN_VALUE;
            previous = rule;
            lines++;
        }
        float offset = (y - previous) / gap;
        if (lines > 0 && Math.abs(offset) <= .24f) return -2 * lines;
        return offset >= .29f && offset <= .76f ? -2 * lines - 1 : Integer.MIN_VALUE;
    }

    private static boolean shortRule(byte[] ink, int width, int row,
            int left, int leftInside, int rightInside, int right) {
        int count = 0;
        for (int x = left; x <= leftInside; x++) if ((ink[row * width + x] & 255) < 155) count++;
        if (count < leftInside - left) return false;
        count = 0;
        for (int x = rightInside; x <= right; x++) if ((ink[row * width + x] & 255) < 155) count++;
        return count >= right - rightInside;
    }

    private static boolean dot(byte[] ink, int width, int height, float x, float y, float gap) {
        int left = Math.round(x + .70f * gap), right = Math.round(x + 1.8f * gap);
        int top = Math.round(y - .91f * gap), bottom = Math.round(y + .40f * gap);
        if (left <= 0 || right >= width - 1 || top <= 0 || bottom >= height - 1) return false;
        var contour = RawNumeralComponents.capture(ink, width, height, left, top, right, bottom,
                155, () -> {}, () -> {});
        int found = 0;
        for (var part : contour.components()) {
            int w = part.right - part.left + 1, h = part.bottom - part.top + 1;
            if (part.left <= left || part.right >= right || part.top <= top || part.bottom >= bottom
                    || w < .17f * gap || w > .50f * gap || h < .17f * gap || h > .50f * gap
                    || part.size() < .60f * w * h || Math.abs(w - h) > .14f * gap) continue;
            found++;
        }
        return found == 1;
    }
}
