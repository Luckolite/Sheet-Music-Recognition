// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/** Two independent written voices close a short bar around a sixteenth-rest-led bass triplet. */
final class OpposedRestLedDuple {
    private OpposedRestLedDuple() {}

    static ScorePageInterpretation restoreBass(ScorePageInterpretation score, BitSet correctedBars) {
        if (correctedBars.isEmpty()) return score;
        var notes = new ArrayList<>(score.notes());
        var rests = new ArrayList<>(score.rests());
        var changedNotes = new HashSet<Integer>();
        var changedRests = new HashSet<Integer>();
        var staffOwners = new HashMap<Integer, List<Integer>>();
        for (int i = 0; i < notes.size(); i++) {
            var n = notes.get(i);
            if (correctedBars.get(n.measureIndex()) && n.staffIndex() == 1)
                staffOwners.computeIfAbsent(n.measureIndex(), ignored -> new ArrayList<>(8)).add(i);
        }
        for (var owners : staffOwners.values()) {
            owners.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
            for (int slot = 0; slot < 4; slot++) {
                int owner = owners.get(slot);
                var prior = notes.get(owner);
                var normalized = slot == 0 ? prior.withBeamAndStem(2, 1).withFollowingRest(.25f)
                        : prior.withTupletRatio(3, 2);
                if (!prior.equals(normalized)) {
                    notes.set(owner, normalized);
                    changedNotes.add(owner);
                }
            }
        }
        for (int i = 0; i < rests.size(); i++) {
            var r = rests.get(i);
            if (correctedBars.get(r.measureIndex()) && r.staffIndex() == 1 && r.durationBeats() != .25) {
                rests.set(i, new ScoreRestEvent(r.measureIndex(), r.positionInMeasure(), r.pageY(),
                        r.pageHeight(), r.staffIndex(), r.staffCount(), .25, r.kind()));
                changedRests.add(i);
            }
        }
        if (changedNotes.isEmpty() && changedRests.isEmpty()) return score;
        var context = score.clockContextSource();
        var provedContext = new ScoreClockContextSource(context.origin(), context.noteCount(),
                context.measureCount(), context.restCount(), context.partWords(), context.numbers(), context.meters(),
                context.printedValues().stream().filter(value -> !changedNotes.contains(value.noteIndex())).toList(),
                context.glyphLedgers(),
                context.restValues().stream().filter(value -> !changedRests.contains(value.restIndex())).toList(),
                context.voiceGroups(), context.syncAnchors(), context.missing());
        return score.withNotes(notes, IntStream.range(0, notes.size()).boxed().toList())
                .withRests(rests).withClockContextSource(provedContext);
    }

    /** The duration sum, including the proved sixteenth rest, closes at exactly two beats. */
    static Map<ScoreNoteEvent, OpposedSixteenthVoice.Placement> bassPlacements(List<ScoreNoteEvent> bass) {
        if (eighthRestTriplet(bass)) {
            var placements = new IdentityHashMap<ScoreNoteEvent, OpposedSixteenthVoice.Placement>();
            for (int i = 0; i < bass.size(); i++) {
                double onset = i < 3 ? .5 + i / 6.0 : 1 + (i - 3) * .25;
                placements.put(bass.get(i), new OpposedSixteenthVoice.Placement(onset, i < 3 ? 1.0 / 6 : .25));
            }
            return placements;
        }
        if (bass.size() != 8) return Map.of();
        var opening = bass.get(0);
        if (opening.stemDirection() != 1 || opening.beamCount() != 2
                || opening.positionInMeasure() > .2f || opening.followingRestBeats() != .25) return Map.of();
        for (int i = 1; i < bass.size(); i++) {
            var n = bass.get(i);
            if (n.staffIndex() != 1 || n.staffCount() != 2 || n.beamCount() != 2 || n.stemDirection() != -1
                    || n.crossStaffBeam() || n.augmentationDots() != 0 || n.followingRestBeats() != 0
                    || n.tupletDivisor() != (i <= 3 ? 3 : 1) || n.tupletNormalNotes() != (i <= 3 ? 2 : 1)
                    || (n.articulations() & NoteOrnament.GRACE) != 0) return Map.of();
        }
        var placements = new IdentityHashMap<ScoreNoteEvent, OpposedSixteenthVoice.Placement>();
        placements.put(opening, new OpposedSixteenthVoice.Placement(0, .25));
        for (int i = 1; i < bass.size(); i++) {
            boolean triplet = i <= 3;
            double at = triplet ? .5 + (i - 1) / 6.0 : 1 + (i - 4) * .25;
            placements.put(bass.get(i), new OpposedSixteenthVoice.Placement(at, triplet ? 1.0 / 6 : .25));
        }
        return placements;
    }

    static boolean provesBass(List<ScoreNoteEvent> bass, ScoreRestEvent rest, MeasureRegion bar,
            byte[] gray, byte[] source, int width, int height, float gap) {
        if (bass.size() != 8 || rest.staffIndex() != 1 || rest.staffCount() != 2
                || rest.kind() != ScoreRestEvent.Kind.LITERAL || !(rest.durationBeats() == .25 || rest.durationBeats() == .5))
            return false;
        var start = bass.get(0);
        if (start.positionInMeasure() > .2f || start.stemDirection() != 1
                || start.beamCount() < 1 || start.beamCount() > 2 || start.tupletDivisor() != 1
                || rest.positionInMeasure() - start.positionInMeasure() < .09f
                || rest.positionInMeasure() - start.positionInMeasure() > .18f
                || bass.get(1).positionInMeasure() - rest.positionInMeasure() < .06f
                || bass.get(1).positionInMeasure() - rest.positionInMeasure() > .15f) return false;
        for (int i = 0; i < bass.size(); i++) {
            var n = bass.get(i);
            if (n.staffCount() != 2 || n.staffIndex() != 1 || n.kind() != ScoreNoteEvent.Kind.PITCHED
                    || n.visualSize() != ScoreNoteEvent.VisualSize.FULL || n.crossStaffBeam() || n.augmentationDots() != 0
                    || n.leadingRestBeats() != 0 || (n.articulations() & NoteOrnament.GRACE) != 0
                    || NoteOrnament.tremoloBeams(n.articulations()) != 0
                    || i > 0 && (n.stemDirection() != -1 || n.beamCount() != 2 || n.followingRestBeats() != 0
                        || n.positionInMeasure() - bass.get(i - 1).positionInMeasure() < .06f
                        || i > 1 && n.positionInMeasure() - bass.get(i - 1).positionInMeasure() > .14f
                        || n.tupletDivisor() != 1 && !(i <= 3 && n.tupletDivisor() == 3 && n.tupletNormalNotes() == 2)))
                return false;
        }
        var flag = OpposedSixteenthVoice.sourceStem(start, bar, source, width, height, gap, 1);
        if (flag == null || !twoFlagRoots(source, width, height, flag, gap)) return false;
        float restX = x(bar, rest.positionInMeasure(), width), restY = rest.pageY() * height;
        if (!RawBeamedTwoBulbRests.twoBulbsAndDescendingTail(source, width, height, restX, restY, gap)
                || gray != source && !RawBeamedTwoBulbRests.twoBulbsAndDescendingTail(gray, width, height, restX, restY, gap))
            return false;
        var stems = new PairedTremoloInk.Stem[8];
        for (int i = 1; i < stems.length; i++)
            stems[i] = OpposedSixteenthVoice.sourceStem(bass.get(i), bar, gray, width, height, gap, -1);
        if (!OpposedSixteenthVoice.doubleRails(source, width, height, gap, -1, stems, 1, 3, 2.1f, .55f, 125)
                || !OpposedSixteenthVoice.doubleRails(source, width, height, gap, -1, stems, 4, 7, 3, .24f, 125))
            return false;
        var middle = bass.get(2);
        float mx = x(bar, middle.positionInMeasure(), width), my = middle.pageY() * height;
        var original = numeral(source, width, height, mx, my, gap);
        var prepared = gray == source ? original : numeral(gray, width, height, mx, my, gap);
        return original != null && prepared != null
                && Math.abs(original.left - prepared.left) <= 2 && Math.abs(original.right - prepared.right) <= 2
                && Math.abs(original.top - prepared.top) <= 2 && Math.abs(original.bottom - prepared.bottom) <= 2;
    }

    static boolean provesEighthRestTriplet(List<ScoreNoteEvent> bass, ScoreRestEvent rest, MeasureRegion bar,
            byte[] prepared, byte[] original, int width, int height, float gap) {
        if (!eighthRestTriplet(bass) || rest.staffIndex() != 1 || rest.staffCount() != 2
                || rest.kind() != ScoreRestEvent.Kind.LITERAL || rest.durationBeats() != .5
                || rest.positionInMeasure() > .18f
                || bass.get(0).positionInMeasure() - rest.positionInMeasure() < .14f
                || bass.get(0).positionInMeasure() - rest.positionInMeasure() > .28f) return false;
        float restX = x(bar, rest.positionInMeasure(), width), restY = rest.pageY() * height;
        if (!eighthRestInk(original, width, height, restX, restY, gap)
                || !eighthRestInk(prepared, width, height, restX, restY, gap)) return false;
        var stems = new PairedTremoloInk.Stem[bass.size()];
        for (int i = 0; i < stems.length; i++) {
            stems[i] = OpposedSixteenthVoice.sourceStem(bass.get(i), bar, original, width, height, gap, 1);
            if (stems[i] == null) return false;
        }
        for (byte[] plane : List.of(original, prepared)) {
            if (!OpposedSixteenthVoice.doubleRails(plane, width, height, gap, 1, stems, 0, 2, 2.1f, .55f, 145)
                    || !OpposedSixteenthVoice.doubleRails(plane, width, height, gap, 1, stems, 3, 6, 3, .36f, 145))
                return false;
        }
        float middle = x(bar, bass.get(1).positionInMeasure(), width);
        var rawNumber = aboveTripletThree(original, width, height, middle, stems[1].endY(), gap);
        var preparedNumber = aboveTripletThree(prepared, width, height, middle, stems[1].endY(), gap);
        return rawNumber != null && preparedNumber != null
                && Math.abs(rawNumber.left - preparedNumber.left) <= .13f * gap
                && Math.abs(rawNumber.right - preparedNumber.right) <= .13f * gap
                && Math.abs(rawNumber.top - preparedNumber.top) <= .13f * gap
                && Math.abs(rawNumber.bottom - preparedNumber.bottom) <= .13f * gap;
    }

    private static boolean eighthRestTriplet(List<ScoreNoteEvent> bass) {
        if (bass.size() != 7 || bass.get(0).positionInMeasure() < .22f
                || bass.get(0).positionInMeasure() > .37f || bass.get(6).positionInMeasure() < .84f)
            return false;
        for (int i = 0; i < bass.size(); i++) {
            var note = bass.get(i);
            if (note.staffIndex() != 1 || note.staffCount() != 2 || note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || note.visualSize() != ScoreNoteEvent.VisualSize.FULL || note.beamCount() != 2
                    || note.stemDirection() < 0 || note.crossStaffBeam() || note.augmentationDots() != 0
                    || note.tiedFromPrevious() || note.followingRestBeats() != 0
                    || note.leadingRestBeats() != (i == 0 ? .5f : 0)
                    || note.tupletDivisor() != (i < 3 ? 3 : 1) || note.tupletNormalNotes() != (i < 3 ? 2 : 1)
                    || (note.articulations() & NoteOrnament.GRACE) != 0
                    || NoteOrnament.tremoloBeams(note.articulations()) != 0) return false;
            if (i > 0) {
                float spacing = note.positionInMeasure() - bass.get(i - 1).positionInMeasure();
                if (spacing < .065f || spacing > .16f) return false;
            }
        }
        return true;
    }

    /** The wide top bulb and narrow left-descending tail must be separate from staff rules. */
    private static boolean eighthRestInk(byte[] plane, int width, int height, float x, float y, float gap) {
        int left = Math.round(x - .8f * gap), right = Math.round(x + .8f * gap);
        int first = Math.round(y - .72f * gap), last = Math.round(y + .78f * gap);
        if (left < 0 || right >= width || first < 0 || last >= height) return false;
        int bulbRows = 0, nearRows = 0, farRows = 0, nearHead = 0, farHead = 0;
        for (int row = first; row <= last; row++) {
            int sum = 0, dark = 0;
            for (int col = left; col <= right; col++)
                if ((plane[row * width + col] & 255) < 145) { sum += col; dark++; }
            float dy = (row - y) / gap;
            if (dy <= -.34f && dark >= .52f * gap && dark <= 1.23f * gap && sum < x * dark)
                bulbRows++;
            if (dy < .14f || dark < 2 || dark > .46f * gap) continue;
            if (dy <= .43f) { nearRows++; nearHead += sum / dark; }
            else if (dy >= .53f) { farRows++; farHead += sum / dark; }
        }
        return bulbRows >= 3 && nearRows >= 2 && farRows >= 2
                && nearHead / (float) nearRows - farHead / (float) farRows >= .12f * gap;
    }

    private static RawNumeralComponents.Component aboveTripletThree(byte[] plane, int width, int height,
            float x, float rail, float gap) {
        int left = Math.round(x - gap * 1.15f), right = Math.round(x + gap * 1.4f);
        int top = Math.round(rail - gap * 3.12f), bottom = Math.round(rail - gap * .50f);
        if (left < 0 || right >= width || top < 0 || bottom >= height) return null;
        RawNumeralComponents.Component found = null;
        for (var c : RawNumeralComponents.captureLongWindow(plane, width, height, left, top, right, bottom, 145)
                .components()) {
            int w = c.right - c.left + 1, h = c.bottom - c.top + 1;
            if (c.left <= left || c.right >= right || c.top <= top || c.bottom >= bottom
                    || w < .78f * gap || w > 1.36f * gap || h < 1.22f * gap || h > 1.80f * gap
                    || c.size() < w * h * .30f || c.size() > w * h * .65f
                    || Math.abs((c.left + c.right) * .5f - x) > .52f * gap) continue;
            var reading = JoinedDigitTemplates.inspect(plane, width, height, new BitSet(),
                    c.left, c.top, c.right, c.bottom, () -> {});
            if (reading == null || reading.observedCells() != 384 || reading.scores()[3] < .60f) continue;
            float second = 0;
            for (int digit = 0; digit < reading.scores().length; digit++)
                if (digit != 3) second = Math.max(second, reading.scores()[digit]);
            if (reading.scores()[3] - second < .018f) continue;
            if (found != null) return null;
            found = c;
        }
        return found;
    }

    private static boolean twoFlagRoots(byte[] gray, int width, int height, PairedTremoloInk.Stem stem, float gap) {
        int x = stem.x(), top = stem.endY(), bottom = top + Math.round(gap * 2.4f);
        int from = Math.round(gap * .30f), to = Math.round(gap * .52f), flank = Math.round(gap);
        if (x - flank * 2 < 0 || x + flank * 2 >= width || top < 0 || bottom >= height) return false;
        int roots = 0, first = -1, last = -1, run = 0;
        for (int y = top; y <= bottom + 1; y++) {
            int ink = 0;
            if (y <= bottom) {
                int row = y * width;
                // The two staff-rule flanks identify paper gaps the flag test cannot use.
                int left = 0, right = 0;
                for (int d = flank; d < 2 * flank; d++) {
                    if ((gray[row + x - d] & 255) < 150) left++;
                    if ((gray[row + x + d] & 255) < 150) right++;
                }
                if (left > flank * .64f && right > flank * .64f) continue;
                for (int d = from; d <= to; d++) if ((gray[row + x + d] & 255) < 140) ink++;
            }
            if (ink >= 2) {
                run++;
                continue;
            }
            if (run >= Math.max(3, gap * .21f)) {
                roots++;
                if (first < 0) first = y;
                last = y;
            }
            run = 0;
        }
        return roots == 2 && last - first >= gap * .57f && last - first <= gap * 1.25f;
    }

    private static RawNumeralComponents.Component numeral(byte[] gray, int width, int height,
            float x, float y, float gap) {
        int left = Math.round(x - gap * 1.15f), right = Math.round(x + gap * 1.4f);
        int top = Math.round(y - gap * 3.35f), bottom = Math.round(y - gap * 1.15f);
        if (left < 0 || right >= width || top < 0 || bottom >= height) return null;
        RawNumeralComponents.Component result = null;
        for (var c : RawNumeralComponents.captureLongWindow(gray, width, height, left, top, right, bottom, 145)
                .components()) {
            int w = c.right - c.left + 1, h = c.bottom - c.top + 1;
            if (c.left <= left || c.right >= right || c.top <= top || c.bottom >= bottom
                    || w < gap * .78f || w > gap * 1.36f || h < gap * 1.22f || h > gap * 1.8f
                    || c.size() < w * h * .37f || c.size() > w * h * .63f
                    || Math.abs((c.left + c.right) * .5f - x) > gap * .52f) continue;
            if (!TripletRhythmDetector.isIsolatedThree(c, width) && !italicThree(c, width, w, h)) continue;
            if (result != null) return null;
            result = c;
        }
        return result;
    }

    /** The left curl of this style reaches farther than the upper curl, with an indented waist. */
    private static boolean italicThree(RawNumeralComponents.Component glyph, int width, int w, int h) {
        int upperLeft = w, waistLeft = w, lowerLeft = w, upperRight = 0, waistRight = 0;
        for (int i = 0; i < glyph.size(); i++) {
            int p = glyph.pixel(i), x = p % width - glyph.left, y = p / width - glyph.top;
            if (y >= h * .14f && y <= h * .34f) {
                upperLeft = Math.min(upperLeft, x);
                upperRight = Math.max(upperRight, x);
            } else if (y >= h * .48f && y <= h * .53f) {
                waistLeft = Math.min(waistLeft, x);
                waistRight = Math.max(waistRight, x);
            } else if (y >= h * .61f && y <= h * .84f) lowerLeft = Math.min(lowerLeft, x);
        }
        return upperLeft - lowerLeft >= w * .22f && waistLeft - upperLeft >= w * .075f
                && waistLeft >= w * .39f && upperRight - waistRight >= w * .08f
                && waistRight - waistLeft >= w * .29f;
    }

    private static float x(MeasureRegion bar, float position, int width) {
        return (bar.left() + position * (bar.right() - bar.left())) * width;
    }
}
