// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class SplitHalfChordClockTest {
    private static ScoreNoteEvent note(int staff, float x, int step, int stem, int beams, float value) {
        float y = (staff == 0 ? .39f : .76f) - step * .017f;
        return new ScoreNoteEvent(0, x, step, staff, 2, y, false, 0, beams,
                ScoreNoteEvent.ACCIDENTAL_FROM_KEY, value).withStemDirection(stem);
    }

    private static List<ScoreNoteEvent> notes() {
        return List.of(
                note(0, .14f, 0, -1, 0, 1), note(0, .18f, -3, 1, 0, 2),
                note(0, .19f, 3, 1, 0, 2), note(0, .53f, -1, -1, 0, 1),
                note(0, .81f, 1, 0, 0, 1), note(0, .82f, -4, -1, 0, 1),
                note(1, .16f, -5, 1, 1, 0), note(1, .34f, 6, 1, 1, 0),
                note(1, .35f, 2, 1, 1, 0), note(1, .53f, 6, 1, 0, 1),
                note(1, .54f, 2, -1, 0, 2), note(1, .82f, 4, 1, 0, 1));
    }

    @Test
    public void theTwoLanesCloseOnTheIndependentWrittenClock() {
        var notes = notes();
        double[] starts = {0, 0, 0, 1, 2, 2, 0, .5, .5, 1, 1, 2};
        double[] lengths = {1, 2, 2, 1, 1, 1, .5, .5, .5, 1, 2, 1};
        for (int i = 0; i < notes.size(); i++) {
            assertEquals(starts[i], ScoreNoteTiming.beatInMeasure(notes.get(i), notes, 3), 1e-8);
            assertEquals(lengths[i], ScoreNoteTiming.resolvedWrittenDurationBeats(notes.get(i), notes, 3), 1e-8);
        }
    }

    @Test
    public void rejectsAnIndependentOffbeatHalfChord() {
        var notes = new ArrayList<>(notes());
        notes.set(1, note(0, .29f, -3, 1, 0, 2));
        notes.set(2, note(0, .30f, 3, 1, 0, 2));
        assertNull(WrittenThreeBeatSpans.splitHalfChordBar(notes));
    }

    @Test
    public void rejectsACompetingStemDirection() {
        var notes = new ArrayList<>(notes());
        notes.set(10, note(1, .54f, 2, 1, 0, 2));
        assertNull(WrittenThreeBeatSpans.splitHalfChordBar(notes));
    }

    @Test
    public void fourBeatMeterNeedsIndependentProofBeforeShortening() {
        var page = new ScorePageInterpretation(List.of(
                new MeasureRegion(.1f, .49f, .1f, .9f),
                new MeasureRegion(.51f, .9f, .1f, .9f)), notes());
        byte[] blank = new byte[400 * 300];
        Arrays.fill(blank, (byte) 255);
        float[] written = {4, 4};
        WrittenThreeBeatSpans.apply(page, blank, blank, 400, 300, written);
        assertArrayEquals(new float[] {4, 4}, written, 0f);
    }
}
