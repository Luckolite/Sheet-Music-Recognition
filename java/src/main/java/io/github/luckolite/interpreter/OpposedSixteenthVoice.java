// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Eight moving sixteenth columns can carry a separate, displaced lower support voice. */
final class OpposedSixteenthVoice {
    private static final float COLUMN = .023f;
    private static final int SLOTS = 8;

    private OpposedSixteenthVoice() {}

    record Placement(double onset, double duration) {}

    record Clock(float[] positions, List<ScoreNoteEvent> moving, Map<ScoreNoteEvent, Placement> placements) {
        boolean upperCloses(List<ScoreNoteEvent> upper) {
            int[] lengths = new int[SLOTS];
            for (var note : upper) {
                int slot = nearest(positions, note.positionInMeasure());
                if (Math.abs(note.positionInMeasure() - positions[slot]) > COLUMN) continue;
                int length = (int) Math.round(4 * ScoreNoteTiming.writtenDurationBeats(note));
                if (length >= 2 && slot + length <= SLOTS) lengths[slot] |= 1 << length;
            }
            boolean[] reachable = new boolean[SLOTS + 1];
            reachable[0] = true;
            for (int start = 0; start < SLOTS; start++) {
                if (!reachable[start]) continue;
                for (int end = start + 2; end <= SLOTS; end++)
                    if ((lengths[start] & (1 << (end - start))) != 0) reachable[end] = true;
            }
            return reachable[SLOTS];
        }

        int printedRails(MeasureRegion bar, byte[] gray, int width, int height) {
            float gap = staffGap(moving, positions, height);
            if (gap < 8 || gap > 28) return 0;
            int rails = 0;
            for (int direction : new int[] {1, -1}) {
                var stems = new PairedTremoloInk.Stem[SLOTS];
                for (var note : moving) {
                    if (note.stemDirection() != direction) continue;
                    int slot = nearest(positions, note.positionInMeasure());
                    if (stems[slot] != null) continue;
                    float x = (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * width;
                    stems[slot] = PairedTremoloInk.stem(gray, width, height, x, note.pageY() * height, gap, direction);
                }
                for (int half = 0; half < 2; half++)
                    if (doubleRail(gray, width, height, gap, direction, stems, half * 4))
                        rails |= 1 << (half + (direction > 0 ? 0 : 2));
            }
            return rails;
        }
    }

    /** Input is the lower staff's decoded notes in engraving order. */
    static Clock find(List<ScoreNoteEvent> lower) {
        if (lower.size() < 13 || lower.size() > 23) return null;
        var positions = new float[SLOTS];
        int count = 0;
        for (var note : lower) {
            if (note.staffIndex() != 1 || note.staffCount() != 2 || note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || note.visualSize() != ScoreNoteEvent.VisualSize.FULL || note.tupletDivisor() != 1
                    || note.leadingRestBeats() != 0 || note.followingRestBeats() != 0 || note.crossStaffBeam()
                    || note.tiedFromPrevious() || (note.articulations() & NoteOrnament.GRACE) != 0
                    || note.beamCount() > 3 || note.beamCount() != 2
                            && NoteOrnament.tremoloBeams(note.articulations()) != 0) return null;
            float x = note.positionInMeasure();
            if (note.beamCount() >= 2 && (count == 0 || x - positions[count - 1] > COLUMN)) {
                if (count == SLOTS) return null;
                positions[count++] = x;
            }
        }
        if (count != SLOTS || positions[0] > .23f || positions[SLOTS - 1] < .84f) return null;
        var gaps = new float[SLOTS - 1];
        for (int i = 0; i < gaps.length; i++) gaps[i] = positions[i + 1] - positions[i];
        Arrays.sort(gaps);
        float gap = gaps[gaps.length / 2];
        if (gaps[0] < .65f * gap || gaps[gaps.length - 1] > 1.65f * gap
                || (1 - positions[SLOTS - 1]) / gap > 1.15f) return null;

        var minimumStep = new int[SLOTS];
        Arrays.fill(minimumStep, Integer.MAX_VALUE);
        for (var note : lower) {
            if (note.beamCount() < 2) continue;
            int slot = nearest(positions, note.positionInMeasure());
            minimumStep[slot] = Math.min(minimumStep[slot], note.staffStep());
        }
        var support = new ScoreNoteEvent[SLOTS];
        var moving = new ArrayList<ScoreNoteEvent>(lower.size());
        var placements = new IdentityHashMap<ScoreNoteEvent, Placement>();
        for (var note : lower) {
            float x = note.positionInMeasure();
            int slot = nearest(positions, x);
            boolean separateLowStem = note.stemDirection() == -1 && note.staffStep() <= minimumStep[slot] - 6;
            if (Math.abs(positions[slot] - x) <= COLUMN && (note.beamCount() >= 2 || !separateLowStem)) {
                if (note.beamCount() == 0 || note.augmentationDots() != 0) return null;
                placements.put(note, new Placement(slot * .25, .25));
                moving.add(note);
                continue;
            }
            if (note.beamCount() > 1 || note.stemDirection() != -1) return null;
            // Engravers displace a low support head left when parallel shafts share an attack.
            slot = 0;
            while (slot < SLOTS && positions[slot] < x - COLUMN) slot++;
            if (slot == SLOTS || slot % 2 != 0 || support[slot] != null
                    || Math.abs(positions[slot] - x) > gap * 1.1f
                    || note.staffStep() >= minimumStep[slot]) return null;
            support[slot] = note;
        }
        if (support[0] == null) return null;
        int end = SLOTS;
        for (int slot = SLOTS - 2; slot >= 0; slot -= 2) {
            var note = support[slot];
            if (note == null) continue;
            double written = ScoreNoteTiming.writtenDurationBeats(note);
            double duration = (end - slot) * .25;
            if (written < .5 || Math.abs(duration - written) > .501) return null;
            placements.put(note, new Placement(slot * .25, duration));
            end = slot;
        }
        return new Clock(positions, moving, placements);
    }

    private static int nearest(float[] positions, float x) {
        int slot = 0;
        for (int i = 1; i < positions.length; i++)
            if (Math.abs(positions[i] - x) < Math.abs(positions[slot] - x)) slot = i;
        return slot;
    }

    private static float staffGap(List<ScoreNoteEvent> moving, float[] positions, int height) {
        var lows = new ScoreNoteEvent[SLOTS];
        var highs = new ScoreNoteEvent[SLOTS];
        for (var note : moving) {
            int slot = nearest(positions, note.positionInMeasure());
            if (lows[slot] == null || note.staffStep() < lows[slot].staffStep()) lows[slot] = note;
            if (highs[slot] == null || note.staffStep() > highs[slot].staffStep()) highs[slot] = note;
        }
        var estimates = new float[SLOTS];
        int count = 0;
        for (int slot = 0; slot < SLOTS; slot++) {
            if (lows[slot] == null || highs[slot].staffStep() - lows[slot].staffStep() < 2) continue;
            estimates[count++] = 2 * height * (lows[slot].pageY() - highs[slot].pageY())
                    / (highs[slot].staffStep() - lows[slot].staffStep());
        }
        if (count < 3) return 0;
        Arrays.sort(estimates, 0, count);
        return estimates[count / 2];
    }

    private static boolean doubleRail(byte[] gray, int width, int height, float gap, int direction,
            PairedTremoloInk.Stem[] stems, int start) {
        var first = stems[start];
        var last = stems[start + 3];
        if (first == null || last == null || last.x() - first.x() < 3 * gap
                || Math.abs(last.endY() - first.endY()) > .24f * (last.x() - first.x())) return false;
        int[] dark = new int[23];
        int samples = 0;
        int skip = Math.round(gap * .42f);
        for (int i = start + 1; i <= start + 2; i++) {
            var knot = stems[i];
            if (knot == null || Math.abs(knot.endY() - railY(first, last, knot.x())) > gap * .4f) return false;
        }
        for (int x = first.x() + skip; x <= last.x() - skip; x++) {
            if (Math.abs(x - stems[start + 1].x()) <= skip || Math.abs(x - stems[start + 2].x()) <= skip)
                continue;
            samples++;
            int center = Math.round(railY(first, last, x));
            for (int i = 0; i < dark.length; i++) {
                int y = center + direction * Math.round((i - 3) * .10f * gap);
                if (y >= 0 && y < height && (gray[y * width + x] & 255) < 160) dark[i]++;
            }
        }
        int firstBand = 0, secondBand = 0;
        boolean gapBetween = false;
        for (int ink : dark) {
            if (ink > samples * .80f) {
                if (gapBetween) secondBand++;
                else firstBand++;
            } else if (firstBand >= 3 && ink < samples * .72f) gapBetween = true;
        }
        return samples >= gap && firstBand >= 3 && secondBand >= 3;
    }

    private static float railY(PairedTremoloInk.Stem first, PairedTremoloInk.Stem last, int x) {
        return first.endY() + (last.endY() - first.endY()) * (x - first.x()) / (float) (last.x() - first.x());
    }
}
