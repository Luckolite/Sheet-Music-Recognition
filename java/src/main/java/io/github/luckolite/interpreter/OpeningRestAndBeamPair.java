// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/** A leading sixteenth rest closes a three-note double beam and an opposed eighth pair. */
final class OpeningRestAndBeamPair {
    private OpeningRestAndBeamPair() {}

    record Repair(ScoreNoteEvent first, ScoreRestEvent rest, ScoreRestEvent replaced,
            List<ScoreNoteEvent> bass) {}

    static Repair prove(ScorePageInterpretation score, List<ScoreNoteEvent> notes, int measure,
            int rowStart, int rowEnd, byte[] gray, byte[] source, int width, int height) {
        if (notes.size() != 14) return null;
        var regions = score.measures();
        var bar = regions.get(measure);
        if (bar.cadenceQuarterBeats() != 0) return null;
        var upper = staff(notes, 0);
        var bass = staff(notes, 1);
        if (upper.size() != 6 || bass.size() != 8 || bass.stream().anyMatch(n -> !ordinary(n)
                || n.beamCount() < 1 || n.beamCount() > 2 || n.stemDirection() > 0
                || n.leadingRestBeats() != 0)) return null;
        for (int i = 0; i < 6; i++) {
            var n = upper.get(i);
            if (!ordinary(n) || n.beamCount() != (i < 3 ? 2 : 1)
                    || n.stemDirection() != (i < 4 ? -1 : 1)
                    || n.leadingRestBeats() != 0 && (i > 0 || n.leadingRestBeats() != .5 && n.leadingRestBeats() != .25))
                return null;
        }
        var a = upper.get(0);
        var head = upper.get(4);
        var tail = upper.get(5);
        if (a.positionInMeasure() < .18f || a.positionInMeasure() > .31f
                || Math.abs(head.positionInMeasure() - tail.positionInMeasure()) > .023f
                || head.staffStep() - tail.staffStep() < 2 || head.staffStep() - tail.staffStep() > 4)
            return null;
        for (int i = 0; i < 5; i++) {
            if (Math.abs(upper.get(i).positionInMeasure()
                    - bass.get(i < 4 ? i + 1 : 6).positionInMeasure()) > .065f) return null;
        }
        var rests = score.rests().stream().filter(r -> r.measureIndex() == measure).toList();
        if (rests.size() > 1) return null;
        var retained = rests.isEmpty() ? null : rests.get(0);
        if (retained != null && (retained.staffIndex() != 0 || retained.staffCount() != 2
                || retained.kind() != ScoreRestEvent.Kind.LITERAL
                || !(retained.durationBeats() == .25 || retained.durationBeats() == .5)
                || retained.positionInMeasure() >= a.positionInMeasure())) return null;

        float gap = ShortSixteenthMeasure.sourceDownwardQuartets(bass, bar, source, width, height);
        if (gap == 0) return null;
        var repairedBass = bass.stream().filter(n -> n.beamCount() != 2 || n.stemDirection() != -1).toList();
        if (!repairedBass.isEmpty()) {
            if (gray == source) return null;
            float preparedGap = ShortSixteenthMeasure.sourceDownwardQuartets(bass, bar, gray, width, height);
            if (preparedGap == 0 || Math.abs(gap - preparedGap) > gap * .12f) return null;
        }
        float left = measure == rowStart ? bar.left() : (regions.get(measure - 1).right() + bar.left()) * .5f;
        float right = measure + 1 == rowEnd ? bar.right() : (bar.right() + regions.get(measure + 1).left()) * .5f;
        if (!WrittenTwoBeatSpans.contrastedDivider(bar, left, source, width, height, gap)
                || !WrittenTwoBeatSpans.contrastedDivider(bar, right, source, width, height, gap)
                || !upperRails(upper, bar, gray, source, width, height, gap)) return null;
        float x = (bar.left() + a.positionInMeasure() * (bar.right() - bar.left())) * width;
        float y = a.pageY() * height;
        var original = RawBeamedTwoBulbRests.openingRest(source, width, height, x, y, gap);
        var prepared = gray == source ? original : RawBeamedTwoBulbRests.openingRest(gray, width, height, x, y, gap);
        if (prepared == null) return null;
        if (original == null) {
            if (gray == source || !RawBeamedTwoBulbRests.confirmsOpeningRest(source, width, height, prepared, gap))
                return null;
            original = prepared;
        } else if (Math.abs(original.upper().x() - prepared.upper().x()) > .2f * gap
                || Math.abs(original.lower().y() - prepared.lower().y()) > .2f * gap) return null;
        float rx = (original.left() + original.right()) * .5f / width;
        float ry = (original.top() + original.bottom()) * .5f / height;
        float position = (rx - bar.left()) / (bar.right() - bar.left());
        if (position < 0 || position > .20f || Math.abs(bass.get(0).positionInMeasure() - position) > .055f
                || retained != null && Math.abs(retained.positionInMeasure() - position) > .045f) return null;
        return new Repair(a, new ScoreRestEvent(measure, position, ry,
                (original.bottom() - original.top() + 1f) / height, 0, 2, .25), retained, repairedBass);
    }

    private static List<ScoreNoteEvent> staff(List<ScoreNoteEvent> notes, int staff) {
        return notes.stream().filter(n -> n.staffIndex() == staff)
                .sorted(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure)).toList();
    }

    private static boolean ordinary(ScoreNoteEvent n) {
        return n.staffCount() == 2 && n.kind() == ScoreNoteEvent.Kind.PITCHED
                && n.visualSize() == ScoreNoteEvent.VisualSize.FULL && n.tupletDivisor() == 1
                && n.followingRestBeats() == 0 && n.augmentationDots() == 0 && !n.tiedFromPrevious()
                && !n.crossStaffBeam() && (n.articulations() & NoteOrnament.GRACE) == 0
                && NoteOrnament.tremoloBeams(n.articulations()) == 0;
    }

    private static boolean upperRails(List<ScoreNoteEvent> upper, MeasureRegion bar, byte[] gray, byte[] source,
            int width, int height, float gap) {
        var stems = new PairedTremoloInk.Stem[6];
        for (int i = 0; i < stems.length; i++) {
            stems[i] = OpposedSixteenthVoice.sourceStem(upper.get(i), bar, gray, width, height, gap, i < 4 ? -1 : 1);
            if (stems[i] == null) return false;
        }
        if (!OpposedSixteenthVoice.doubleRails(source, width, height, gap, -1, stems, 0, 2, 2.75f, .62f, 130))
            return false;
        var first = stems[3];
        var end = stems[4];
        var lower = stems[5];
        if (Math.abs(end.x() - lower.x()) > .14f * gap || Math.abs(end.endY() - lower.endY()) > .18f * gap
                || end.x() - first.x() < 2.9f * gap
                || Math.abs(first.endY() - end.endY()) > gap
                || !BeamInkConnectivity.connected(source, width, height, first.x(), first.endY(),
                    end.x(), end.endY(), gap)) return false;
        int hits = 0;
        for (int y = end.headY(); y <= lower.headY(); y++) {
            int x = end.x();
            if (Math.min(source[y * width + x - 1] & 255, source[y * width + x] & 255) < 160) hits++;
        }
        return hits >= (lower.headY() - end.headY() + 1) * .74f;
    }

    static ScorePageInterpretation restore(ScorePageInterpretation score, Map<Integer, Repair> repairs) {
        if (repairs.isEmpty()) return score;
        var notes = new ArrayList<>(score.notes());
        var rests = new ArrayList<>(score.rests());
        var noteOwners = new HashSet<Integer>();
        var restOwners = new HashSet<Integer>();
        for (var repair : repairs.values()) {
            int note = notes.indexOf(repair.first());
            notes.set(note, repair.first().withLeadingRest(.25f));
            noteOwners.add(note);
            for (var bass : repair.bass()) {
                int index = notes.indexOf(bass);
                notes.set(index, bass.withBeamAndStem(2, -1));
                noteOwners.add(index);
            }
            if (repair.replaced() == null) rests.add(repair.rest());
            else {
                int rest = rests.indexOf(repair.replaced());
                rests.set(rest, repair.rest());
                restOwners.add(rest);
            }
        }
        var context = score.clockContextSource();
        var retained = new ScoreClockContextSource(context.origin(), context.noteCount(),
                context.measureCount(), rests.size(), context.partWords(), context.numbers(), context.meters(),
                context.printedValues().stream().filter(value -> !noteOwners.contains(value.noteIndex())).toList(),
                context.glyphLedgers(),
                context.restValues().stream().filter(value -> !restOwners.contains(value.restIndex())).toList(),
                context.voiceGroups(), context.syncAnchors(), context.missing());
        return score.withNotes(notes, IntStream.range(0, notes.size()).boxed().toList())
                .withRests(rests).withClockContextSource(retained);
    }
}
