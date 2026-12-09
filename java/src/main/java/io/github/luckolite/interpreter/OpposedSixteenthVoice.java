// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.ScoreNoteTiming.RhythmGroup;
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

    static java.util.Map<ScoreNoteEvent, OpposedSixteenthVoice.Placement> restLedSixteenthClock(
            List<ScoreNoteEvent> voice) {
        if (voice.size() < 16 || voice.size() > 30) return java.util.Map.of();
        var groups = ScoreNoteTiming.rhythmGroups(voice);
        int count = groups.size();
        if (count != 15 || ScoreRhythmGeometry.leadingRest(groups) != .25) return java.util.Map.of();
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
                if (note.kind() != ScoreNoteEvent.Kind.PITCHED || ScoreNoteTiming.grace(note)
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

    static java.util.Map<ScoreNoteEvent, OpposedSixteenthVoice.Placement> opposedSixteenthClock(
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

    /** Four eighths and eight sixteenths have independent beams on one staff. */
    record EighthsOverSixteenths(List<ScoreNoteEvent> eighths, List<ScoreNoteEvent> sixteenths) {
        Placement placement(ScoreNoteEvent target) {
            int index = eighths.indexOf(target);
            if (index >= 0) return new Placement(index * .5, .5);
            index = sixteenths.indexOf(target);
            return index < 0 ? null : new Placement(index * .25, .25);
        }

        float gap(int height) {
            var all = new ArrayList<>(eighths);
            all.addAll(sixteenths);
            var positions = new float[SLOTS];
            for (int i = 0; i < SLOTS; i++) positions[i] = sixteenths.get(i).positionInMeasure();
            return staffGap(all, positions, height);
        }

        boolean printedRails(MeasureRegion bar, byte[] source, int width, int height, float gap) {
            var down = new PairedTremoloInk.Stem[SLOTS];
            for (int i = 0; i < SLOTS; i++)
                down[i] = sourceStem(sixteenths.get(i), bar, source, width, height, gap, -1);
            return doubleRail(source, width, height, gap, -1, down, 0)
                    && doubleRail(source, width, height, gap, -1, down, 4)
                    && oneRail(eighths.get(0), eighths.get(1), bar, source, width, height, gap)
                    && oneRail(eighths.get(2), eighths.get(3), bar, source, width, height, gap);
        }
    }

    private static boolean oneRail(ScoreNoteEvent left, ScoreNoteEvent right, MeasureRegion bar,
            byte[] source, int width, int height, float gap) {
        var first = sourceStem(left, bar, source, width, height, gap, 1);
        var last = sourceStem(right, bar, source, width, height, gap, 1);
        int inset = Math.round(gap * .22f);
        if (first == null || last == null || last.x() - first.x() < 1.7f * gap
                || Math.abs(last.endY() - first.endY()) > .38f * (last.x() - first.x())
                || !BeamInkConnectivity.connected(source, width, height, first.x(), first.endY() + inset,
                        last.x(), last.endY() + inset, gap)) return false;
        // A second beam would run inward, toward the heads. An outside slur is unrelated.
        for (int offset = Math.round(gap * .72f); offset <= Math.round(gap * 1.4f); offset++) {
            int from = first.x() + inset, to = last.x() - inset;
            int ink = 0;
            for (int x = from; x <= to; x++) {
                int y = Math.round(railY(first, last, x)) + offset;
                if (y >= 0 && y < height && (source[y * width + x] & 255) < 150) ink++;
            }
            if (ink >= (to - from + 1) * .82f) return false;
        }
        return true;
    }

    /** Follow a real, head-connected shaft on the source plane without treating gray paper as ink. */
    static PairedTremoloInk.Stem sourceStem(ScoreNoteEvent note, MeasureRegion bar, byte[] source,
            int width, int height, float gap, int direction) {
        float cx = (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * width;
        int head = Math.round(note.pageY() * height);
        int from = Math.round(.25f * gap), to = Math.round(.83f * gap);
        int missesAllowed = Math.round(.27f * gap), maxLength = Math.round(5.45f * gap);
        PairedTremoloInk.Stem best = null;
        int bestQuality = 0;
        for (int offset = from; offset <= to; offset++) {
            int x = Math.round(cx) + direction * offset;
            if (x < 0 || x >= width) continue;
            int end = 0, misses = 0, ink = 0, dark = 0;
            boolean attached = false;
            for (int distance = 0; distance <= maxLength; distance++) {
                int y = head - direction * distance;
                if (y < 0 || y >= height) break;
                int pixel = source[y * width + x] & 255;
                if (pixel < 170) {
                    end = distance;
                    misses = 0;
                    ink++;
                    if (pixel < 150) {
                        dark++;
                        attached |= distance <= .18f * gap;
                    }
                } else if (++misses > missesAllowed) break;
            }
            if (!attached || end < 1.9f * gap || end == maxLength || ink < .86f * (end + 1)
                    || dark < .58f * (end + 1)) continue;
            int quality = dark + ink;
            if (quality > bestQuality) {
                best = new PairedTremoloInk.Stem(x, head, head - direction * end);
                bestQuality = quality;
            }
        }
        return best;
    }

    static EighthsOverSixteenths eighthsOverSixteenths(List<ScoreNoteEvent> upper) {
        return eighthsOverSixteenths(upper, false);
    }

    static EighthsOverSixteenths eighthsOverSixteenths(List<ScoreNoteEvent> upper, boolean allowOneExtraBeam) {
        if (upper.size() != 12) return null;
        int extra = 0;
        var eighths = new ArrayList<ScoreNoteEvent>(4);
        var sixteenths = new ArrayList<ScoreNoteEvent>(SLOTS);
        for (var note : upper) {
            if (note.staffIndex() != 0 || note.staffCount() != 2 || note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || note.visualSize() != ScoreNoteEvent.VisualSize.FULL || note.tupletDivisor() != 1
                    || note.leadingRestBeats() != 0 || note.followingRestBeats() != 0 || note.crossStaffBeam()
                    || note.tiedFromPrevious() || note.augmentationDots() != 0
                    || (note.articulations() & NoteOrnament.GRACE) != 0
                    || NoteOrnament.tremoloBeams(note.articulations()) != 0) return null;
            if (note.beamCount() == 1 && note.stemDirection() == 1) eighths.add(note);
            else if (allowOneExtraBeam && note.beamCount() == 2 && note.stemDirection() == 1 && ++extra == 1)
                eighths.add(note);
            else if (note.beamCount() == 2 && note.stemDirection() <= 0) sixteenths.add(note);
            else return null;
        }
        if (eighths.size() != 4 || sixteenths.size() != SLOTS) return null;
        float first = sixteenths.get(0).positionInMeasure();
        float last = sixteenths.get(SLOTS - 1).positionInMeasure();
        float step = (last - first) / (SLOTS - 1);
        if (first > .17f || last < .84f || step < .095f || step > .15f
                || first > 1.25f * step || 1 - last > 1.25f * step) return null;
        for (int i = 1; i < SLOTS; i++) {
            float gap = sixteenths.get(i).positionInMeasure() - sixteenths.get(i - 1).positionInMeasure();
            if (gap < .66f * step || gap > 1.4f * step) return null;
        }
        for (int i = 0; i < eighths.size(); i++) {
            var eighth = eighths.get(i);
            var sixteenth = sixteenths.get(i * 2);
            if (Math.abs(eighth.positionInMeasure() - sixteenth.positionInMeasure()) > COLUMN
                    || eighth.staffStep() - sixteenth.staffStep() < 2) return null;
        }
        return new EighthsOverSixteenths(eighths, sixteenths);
    }

    record EighthAroundQuarter(ScoreNoteEvent opening, ScoreNoteEvent early, ScoreNoteEvent following,
            ScoreNoteEvent high, ScoreNoteEvent low, ScoreNoteEvent closing) {
        float gap(int height) {
            var choices = List.of(new ScoreNoteEvent[] {opening, early}, new ScoreNoteEvent[] {high, low});
            float sum = 0;
            for (var pair : choices)
                sum += 2 * height * (pair[1].pageY() - pair[0].pageY())
                        / (pair[0].staffStep() - pair[1].staffStep());
            return sum * .5f;
        }

        Map<ScoreNoteEvent, Placement> downstemPlacements() {
            return Map.of(opening, new Placement(0, .5), early, new Placement(0, .25),
                    following, new Placement(.25, .25), high, new Placement(.5, 1),
                    low, new Placement(.5, 1), closing, new Placement(1.5, .5));
        }

        boolean printedDownstemEnding(MeasureRegion bar, byte[] source, int width, int height, float gap) {
            var openingStem = sourceStem(opening, bar, source, width, height, gap, 1);
            var upper = sourceStem(high, bar, source, width, height, gap, -1);
            var lower = sourceStem(low, bar, source, width, height, gap, -1);
            float closeX = (bar.left() + closing.positionInMeasure() * (bar.right() - bar.left())) * width;
            if (openingStem == null || upper == null || lower == null
                    || Math.abs(upper.x() - lower.x()) > .12f * gap
                    || Math.abs(upper.endY() - lower.endY()) > .15f * gap
                    || !OmrScoreInterpreter.printedUpFlag(source, width, height, openingStem, gap)
                    || !DownFlagBranchOwnership.provesDownFlag(source, width, height,
                            new NoteSlideDetector.Head(closeX, closing.pageY() * height, gap, 0,
                                    closing.measureIndex()))) return false;
            var pair = new PairedTremoloInk.Stem[] {
                    sourceStem(early, bar, source, width, height, gap, -1),
                    sourceStem(following, bar, source, width, height, gap, -1)};
            return doubleRails(source, width, height, gap, -1, pair, 0, 1, 1.25f, .46f, 145, .28f);
        }

        boolean printed(MeasureRegion bar, byte[] source, int width, int height, float gap) {
            var first = sourceStem(opening, bar, source, width, height, gap, 1);
            var last = sourceStem(closing, bar, source, width, height, gap, 1);
            var upper = sourceStem(high, bar, source, width, height, gap, 1);
            var lower = sourceStem(low, bar, source, width, height, gap, 1);
            if (first == null || last == null || upper == null || lower == null
                    || Math.abs(upper.x() - lower.x()) > .12f * gap
                    || Math.abs(upper.endY() - lower.endY()) > .15f * gap
                    || !OmrScoreInterpreter.printedUpFlag(source, width, height, first, gap)
                    || !OmrScoreInterpreter.printedUpFlag(source, width, height, last, gap)) return false;
            var pair = new PairedTremoloInk.Stem[] {
                    sourceStem(early, bar, source, width, height, gap, -1),
                    sourceStem(following, bar, source, width, height, gap, -1)};
            return doubleRails(source, width, height, gap, -1, pair, 0, 1, 1.7f, .34f);
        }
    }

    static EighthAroundQuarter eighthAroundQuarter(List<ScoreNoteEvent> upper) {
        return eighthAroundQuarter(upper, 1);
    }

    static EighthAroundQuarter eighthAroundQuarter(List<ScoreNoteEvent> upper, int direction) {
        if (upper.size() != 6) return null;
        for (var n : upper)
            if (n.staffCount() != 2 || n.staffIndex() != 0 || n.kind() != ScoreNoteEvent.Kind.PITCHED
                    || n.visualSize() != ScoreNoteEvent.VisualSize.FULL || n.tupletDivisor() != 1
                    || n.augmentationDots() != 0 || n.tiedFromPrevious() || n.crossStaffBeam()
                    || n.leadingRestBeats() != 0 || n.followingRestBeats() != 0
                    || (n.articulations() & NoteOrnament.GRACE) != 0
                    || NoteOrnament.tremoloBeams(n.articulations()) != 0) return null;
        var opening = upper.get(0).beamCount() == 1 ? upper.get(0) : upper.get(1);
        var early = opening == upper.get(0) ? upper.get(1) : upper.get(0);
        var following = upper.get(2);
        var high = upper.get(3).staffStep() > upper.get(4).staffStep() ? upper.get(3) : upper.get(4);
        var low = high == upper.get(3) ? upper.get(4) : upper.get(3);
        var closing = upper.get(5);
        float x0 = opening.positionInMeasure(), x2 = following.positionInMeasure();
        float x3 = high.positionInMeasure(), x4 = closing.positionInMeasure();
        if (opening.beamCount() != 1 || opening.stemDirection() < 0 || x0 > .20f
                || early.beamCount() != 2 || early.stemDirection() != -1
                || opening.staffStep() - early.staffStep() < 2
                || Math.abs(x0 - early.positionInMeasure()) > COLUMN
                || following.beamCount() != 2 || following.stemDirection() != -1
                || x2 - x0 < .09f || x2 - x0 > .18f
                || high.beamCount() != 0 || low.beamCount() != 0
                || high.unbeamedDurationBeats() != 1 || low.unbeamedDurationBeats() != 1
                || high.stemDirection() != direction || low.stemDirection() != direction
                || high.staffStep() - low.staffStep() < 2
                || Math.abs(x3 - low.positionInMeasure()) > COLUMN || x3 - x2 < .06f || x3 - x2 > .15f
                || closing.beamCount() != 1 || closing.stemDirection() != direction
                || closing.staffStep() != low.staffStep() || x4 - x3 < .29f
                || x4 - x3 > (direction < 0 ? .55f : .50f)
                || x4 < .67f || x4 > .90f) return null;
        return new EighthAroundQuarter(opening, early, following, high, low, closing);
    }

    /** An eighth, quarter and eighth share the staff with two complete opposed beam groups. */
    record EighthQuarterOverQuartets(List<ScoreNoteEvent> melody, List<ScoreNoteEvent> moving) {
        Map<ScoreNoteEvent, Placement> placements() {
            var result = new IdentityHashMap<ScoreNoteEvent, Placement>();
            for (int i = 0; i < moving.size(); i++) result.put(moving.get(i), new Placement(i * .25, .25));
            result.put(melody.get(0), new Placement(0, .5));
            result.put(melody.get(1), new Placement(.5, 1));
            result.put(melody.get(2), new Placement(1.5, .5));
            return result;
        }
    }

    static EighthQuarterOverQuartets eighthQuarterOverQuartets(List<ScoreNoteEvent> upper, boolean allowOpticalRepair) {
        if (upper.size() != 11) return null;
        var melody = new ArrayList<ScoreNoteEvent>(3);
        var moving = new ArrayList<ScoreNoteEvent>(8);
        for (var note : upper) {
            if (note.staffCount() != 2 || note.staffIndex() != 0 || note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || note.visualSize() != ScoreNoteEvent.VisualSize.FULL || note.augmentationDots() != 0
                    || note.tupletDivisor() != 1 || note.crossStaffBeam() || note.tiedFromPrevious()
                    || note.leadingRestBeats() != 0 || note.followingRestBeats() != 0
                    || (note.articulations() & NoteOrnament.GRACE) != 0
                    || NoteOrnament.tremoloBeams(note.articulations()) != 0) return null;
            if (note.stemDirection() == 1) melody.add(note);
            else if ((note.stemDirection() == -1 || allowOpticalRepair && note.stemDirection() == 0)
                    && note.beamCount() == 2) moving.add(note);
            else return null;
        }
        if (melody.size() != 3 || moving.size() != 8) return null;
        int opening = melody.get(0).beamCount();
        boolean explicitFlag = opening == 0 && melody.get(0).unbeamedDurationBeats() == .5f;
        if (!explicitFlag && opening != 1 && !(allowOpticalRepair && opening == 2)
                || melody.get(1).beamCount() != 0 || melody.get(1).unbeamedDurationBeats() != 1
                || melody.get(2).beamCount() != 1) return null;

        float first = moving.get(0).positionInMeasure(), last = moving.get(7).positionInMeasure();
        float pulse = (last - first) / 7;
        if (first > .18f || last < .84f || pulse < .095f || pulse > .15f) return null;
        boolean widened = false;
        for (int i = 1; i < moving.size(); i++) {
            var following = moving.get(i);
            float delta = following.positionInMeasure() - moving.get(i - 1).positionInMeasure();
            if (delta < .60f * pulse || delta > 1.70f * pulse) return null;
            if (delta > 1.48f * pulse) {
                if (widened || following.writtenAccidental() == ScoreNoteEvent.ACCIDENTAL_FROM_KEY) return null;
                widened = true;
            }
        }
        int[] anchors = {0, 2, 6};
        for (int i = 0; i < anchors.length; i++) {
            var upperNote = melody.get(i);
            var lowerNote = moving.get(anchors[i]);
            if (Math.abs(upperNote.positionInMeasure() - lowerNote.positionInMeasure()) > COLUMN
                    || upperNote.staffStep() < lowerNote.staffStep()) return null;
        }
        return new EighthQuarterOverQuartets(melody, moving);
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
        return doubleRails(gray, width, height, gap, direction, stems, start, start + 3, 3, .24f);
    }

    private static boolean doubleRails(byte[] gray, int width, int height, float gap, int direction,
            PairedTremoloInk.Stem[] stems, int start, int end, float spacing, float slope) {
        return doubleRails(gray, width, height, gap, direction, stems, start, end, spacing, slope, 160);
    }

    static boolean doubleRails(byte[] gray, int width, int height, float gap, int direction,
            PairedTremoloInk.Stem[] stems, int start, int end, float spacing, float slope, int cutoff) {
        return doubleRails(gray, width, height, gap, direction, stems, start, end, spacing, slope, cutoff, .42f);
    }

    private static boolean doubleRails(byte[] gray, int width, int height, float gap, int direction,
            PairedTremoloInk.Stem[] stems, int start, int end, float spacing, float slope, int cutoff, float shaftInset) {
        var first = stems[start];
        var last = stems[end];
        if (first == null || last == null || last.x() - first.x() < spacing * gap
                || Math.abs(last.endY() - first.endY()) > slope * (last.x() - first.x())) return false;
        int[] dark = new int[23];
        int samples = 0;
        int skip = Math.round(gap * shaftInset);
        for (int i = start + 1; i < end; i++) {
            var knot = stems[i];
            if (knot == null || Math.abs(knot.endY() - railY(first, last, knot.x())) > gap * .4f) return false;
        }
        for (int x = first.x() + skip; x <= last.x() - skip; x++) {
            if (end - start >= 2 && Math.abs(x - stems[start + 1].x()) <= skip
                    || end - start == 3 && Math.abs(x - stems[start + 2].x()) <= skip)
                continue;
            samples++;
            int center = Math.round(railY(first, last, x));
            for (int i = 0; i < dark.length; i++) {
                int y = center + direction * Math.round((i - 3) * .10f * gap);
                if (y >= 0 && y < height && (gray[y * width + x] & 255) < cutoff) dark[i]++;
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
