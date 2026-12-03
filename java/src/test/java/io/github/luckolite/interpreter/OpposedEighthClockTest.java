// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import org.junit.Test;

public class OpposedEighthClockTest {
    private static final int WIDTH = 440, HEIGHT = 360;
    private static final MeasureRegion BAR = new MeasureRegion(.15f, .85f, .12f, .92f, 0);

    @Test
    public void opposedAttacksFollowTheirOwnWrittenVoices() {
        var notes = notes();
        var rhythm = OpposedSixteenthVoice.eighthsOverSixteenths(notes);
        assertNotNull(rhythm);
        for (int i = 0; i < 8; i++) {
            var moving = rhythm.sixteenths().get(i);
            assertEquals(i * .25, ScoreNoteTiming.beatInMeasure(moving, notes, 2), 0);
            assertEquals(.25, ScoreNoteTiming.resolvedWrittenDurationBeats(moving, notes, 2), 0);
            if (i % 2 == 0) {
                var supporting = rhythm.eighths().get(i / 2);
                assertEquals(i * .25, ScoreNoteTiming.beatInMeasure(supporting, notes, 2), 0);
                assertEquals(.5, ScoreNoteTiming.resolvedWrittenDurationBeats(supporting, notes, 2), 0);
            }
        }
    }

    @Test
    public void openingFlagKeepsItsEighthAboveACompleteSixteenthPair() {
        var opening = note(.12f, 6, 121, 1, 0);
        var early = note(.12f, 4, 139, 2, -1);
        var next = note(.25f, 0, 173, 2, -1);
        var high = note(.35f, 5, 130, 0, 1);
        var low = note(.35f, 3, 148, 0, 1);
        var last = note(.78f, 3, 148, 1, 1);
        var notes = List.of(opening, early, next, high, low, last);
        assertNotNull(OpposedSixteenthVoice.eighthAroundQuarter(notes));
        assertEquals(.5, ScoreNoteTiming.resolvedWrittenDurationBeats(opening, notes, 2), 0);
        assertEquals(.25, ScoreNoteTiming.resolvedWrittenDurationBeats(early, notes, 2), 0);
        assertEquals(.25, ScoreNoteTiming.beatInMeasure(next, notes, 2), 0);
        assertEquals(.5, ScoreNoteTiming.beatInMeasure(high, notes, 2), 0);
        assertEquals(1.5, ScoreNoteTiming.beatInMeasure(last, notes, 2), 0);
        assertNull(OpposedSixteenthVoice.eighthAroundQuarter(notes.subList(1, 6)));
    }

    @Test
    public void adoptedBassProofClosesTheRestAndTripletWithoutClipping() {
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int i = 0; i < 8; i++) {
            notes.add(new ScoreNoteEvent(0, i == 0 ? .1f : .33f + (i - 1) * .086f, i, 1, 2,
                    .72f - i * .015f, i == 0, 0, i == 0 ? 1 : 2,
                    ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0, 1, i == 0 ? .5f : 0,
                    0, 18, false, 0, false, 0, 0, 1, i == 0 ? 1 : -1,
                    ScoreNoteEvent.Kind.PITCHED, ScoreNoteEvent.VisualSize.FULL));
        }
        var original = new ScorePageInterpretation(List.of(BAR), notes).withRests(
                List.of(new ScoreRestEvent(0, .24f, .71f, .06f, 1, 2, .5)));
        var accepted = new java.util.BitSet();
        assertSame(original, OpposedRestLedDuple.restoreBass(original, accepted));
        accepted.set(0);
        var fixed = OpposedRestLedDuple.restoreBass(original, accepted);
        assertEquals(.25, fixed.rests().get(0).durationBeats(), 0);
        assertEquals(.25, ScoreRestTiming.beatInMeasure(
                fixed.rests().get(0), fixed.rests(), fixed.notes(), 2), 0);
        double[] expected = {0, .5, 2.0 / 3, 5.0 / 6, 1, 1.25, 1.5, 1.75};
        double total = fixed.rests().get(0).durationBeats();
        for (int i = 0; i < expected.length; i++) {
            var n = fixed.notes().get(i);
            assertEquals(notes.get(i).staffStep(), n.staffStep());
            assertEquals(notes.get(i).tiedFromPrevious(), n.tiedFromPrevious());
            assertEquals(expected[i], ScoreNoteTiming.beatInMeasure(n, fixed.notes(), 2), 1.e-8);
            double duration = ScoreNoteTiming.resolvedWrittenDurationBeats(n, fixed.notes(), 2);
            assertEquals(i >= 1 && i <= 3 ? 1.0 / 6 : .25, duration, 1.e-8);
            assertTrue(expected[i] + duration <= 2);
            total += duration;
        }
        assertEquals(2, total, 1.e-8);
    }

    @Test
    public void fourActualBeamGroupsAreRequiredOnTheSourcePlane() {
        var rhythm = OpposedSixteenthVoice.eighthsOverSixteenths(notes());
        byte[] gray = optics(rhythm, true);
        assertTrue(rhythm.printedRails(BAR, gray, WIDTH, HEIGHT, 18));
        assertFalse(rhythm.printedRails(BAR, optics(rhythm, false), WIDTH, HEIGHT, 18));
        assertNull(OpposedSixteenthVoice.eighthsOverSixteenths(notes().subList(1, 12)));
    }

    private static List<ScoreNoteEvent> notes() {
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int slot = 0; slot < 8; slot++) {
            float attack = .08f + slot * .12f;
            notes.add(note(attack, 0, 167, 2, slot == 3 ? 0 : -1));
            if (slot % 2 == 0) notes.add(note(attack, 3, 140, 1, 1));
        }
        notes.sort(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure));
        return notes;
    }

    private static ScoreNoteEvent note(float x, int step, int y, int beams, int direction) {
        return new ScoreNoteEvent(0, x, step, 0, 2, y / (float) HEIGHT,
                false, 0, beams, 0, beams == 0 ? 1 : 0, 1, 0, 0, 30, false, 0, false, 0,
                0, 1, direction, ScoreNoteEvent.Kind.PITCHED, ScoreNoteEvent.VisualSize.FULL);
    }

    private static byte[] optics(OpposedSixteenthVoice.EighthsOverSixteenths plan, boolean secondRail) {
        var gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 211);
        for (int half = 0; half < 2; half++) {
            draw(gray, plan.eighths().subList(half * 2, half * 2 + 2), 1, 88, false);
            draw(gray, plan.sixteenths().subList(half * 4, half * 4 + 4), -1, 231,
                    half == 0 || secondRail);
        }
        return gray;
    }

    private static void draw(byte[] gray, List<ScoreNoteEvent> notes, int direction, int edge,
            boolean secondRail) {
        int left = WIDTH, right = 0;
        for (var note : notes) {
            int x = Math.round(WIDTH * (BAR.left() + (BAR.right() - BAR.left()) * note.positionInMeasure()))
                    + direction * 8;
            int head = Math.round(note.pageY() * HEIGHT);
            for (int y = Math.min(head, edge); y <= Math.max(head, edge); y++)
                Arrays.fill(gray, y * WIDTH + x, y * WIDTH + x + 2, (byte) 71);
            left = Math.min(left, x);
            right = Math.max(right, x);
        }
        for (int dy = 0; dy <= 7; dy++) {
            int y = edge + direction * dy;
            Arrays.fill(gray, y * WIDTH + left, y * WIDTH + right + 2, (byte) 71);
        }
        if (secondRail)
            for (int dy = 13; dy <= 19; dy++) {
                int y = edge + direction * dy;
                Arrays.fill(gray, y * WIDTH + left, y * WIDTH + right + 2, (byte) 71);
            }
    }
}
