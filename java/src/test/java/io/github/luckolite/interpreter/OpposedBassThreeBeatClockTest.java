// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

import static org.junit.Assert.*;

public class OpposedBassThreeBeatClockTest {
    private static ScoreNoteEvent note(int measure, int staff, int step, float x,
            int beams, int duration, int dots, int stem) {
        return new ScoreNoteEvent(measure, x, step, staff, 2,
                (staff == 0 ? .38f : .73f) - step * .022f,
                false, dots, beams, 0, duration, 1, 0, 0, 18,
                false, 0, false, 0, 0, 1, stem);
    }

    private static List<ScoreNoteEvent> bar(int measure) {
        var notes = new ArrayList<ScoreNoteEvent>();
        for (float position : new float[] {.16f, .56f, .84f}) {
            notes.add(note(measure, 0, 3, position, 0, 1, 0, -1));
            notes.add(note(measure, 0, 8, position + .009f, 0, 1, 0, -1));
        }
        notes.add(note(measure, 1, -5, .158f, 1, 0, 0, 1));
        notes.add(note(measure, 1, -5, .295f, 0, 2, 1, -1));
        notes.add(note(measure, 1, -1, .425f, 1, 0, 0, 1));
        notes.add(note(measure, 1, -1, .564f, 0, 2, 0, 1));
        return notes;
    }

    @Test
    public void offsetDottedHalfBeginsWithTheFirstEighth() {
        var notes = bar(0);
        double[] onset = {0, 0, 1, 1, 2, 2, 0, 0, .5, 1};
        double[] duration = {1, 1, 1, 1, 1, 1, .5, 3, .5, 2};
        for (int i = 0; i < notes.size(); i++) {
            assertEquals(onset[i], ScoreNoteTiming.beatInMeasure(notes.get(i), notes, 3), 1e-6);
            assertEquals(duration[i],
                    ScoreNoteTiming.resolvedWrittenDurationBeats(notes.get(i), notes, 3), 1e-6);
        }

        notes.set(7, note(0, 1, -4, .295f, 0, 2, 1, -1));
        assertNull(WrittenThreeBeatSpans.opposedBassBar(notes));
    }

    @Test
    public void matchingNoteShapesAloneCannotRewriteAnUnprintedMeter() {
        int width = 720, height = 400;
        byte[] gray = new byte[width * height];
        java.util.Arrays.fill(gray, (byte) 255);
        var notes = new ArrayList<>(bar(0));
        notes.addAll(bar(1));
        var page = new ScorePageInterpretation(
                List.of(new MeasureRegion(.10f, .48f, .16f, .88f),
                        new MeasureRegion(.49f, .87f, .16f, .88f)), notes);
        float[] spans = {4, 4};
        WrittenThreeBeatSpans.apply(page, gray, gray, width, height, spans);
        assertArrayEquals(new float[] {4, 4}, spans, 0f);
    }
}
