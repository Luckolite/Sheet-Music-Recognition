// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class CrossedOctaveTripletClockTest {
    private static final int WIDTH = 640, HEIGHT = 320;

    @Test
    public void bothOpeningOctaveHeadsShareTheQuarterBeforeTheCrossedTriplet() {
        var score = score(false, 1);
        float[] spans = spans(score);
        assertArrayEquals(new float[] {3}, spans, 0);
        try (var ignored = ScoreNoteTiming.beginTimingSession(score)) {
            for (int i = 0; i < score.notes().size(); i++) {
                var note = score.notes().get(i);
                boolean triplet = i >= 6 && i < 12;
                double onset = i < 6 ? 0 : triplet ? 1 + ((i - 6) / 2) / 3d : 2;
                assertEquals(onset, ScoreNoteTiming.beatInMeasure(note, score.notes(), spans[0]), 1e-6);
                assertEquals(triplet ? 1 / 3d : 1,
                        ScoreNoteTiming.resolvedWrittenDurationBeats(note, score.notes(), spans[0]), 1e-6);
            }
        }
    }

    @Test
    public void anotherWrittenDurationOrClosingRestDoesNotImplyTheSameClock() {
        for (var score : List.of(score(true, 1), score(false, .5))) {
            assertArrayEquals(new float[] {4}, spans(score), 0);
            assertTrue(WrittenThreeBeatSpans.restClosedTripletOnsets(score).isEmpty());
        }
    }

    private static float[] spans(ScorePageInterpretation score) {
        var plane = new byte[WIDTH * HEIGHT];
        Arrays.fill(plane, (byte) 255);
        float[] result = {4};
        WrittenThreeBeatSpans.apply(score, plane, plane, WIDTH, HEIGHT, result);
        return result;
    }

    private static ScorePageInterpretation score(boolean eighthOpeningBass, double restDuration) {
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int step : new int[]{1, 4, 6, 8}) notes.add(quarter(.12f, 0, step, -1));
        notes.add(quarter(.122f, 1, 2, 1));
        var lower = quarter(.124f, 1, -5, 1);
        notes.add(eighthOpeningBass ? lower.withBeamAndStem(1, 1, 0) : lower);
        tripletOctave(notes, .34f, 1, 5, 1);
        tripletOctave(notes, .49f, 0, 1, -1);
        tripletOctave(notes, .64f, 1, 7, 1);
        notes.add(quarter(.79f, 0, 1, 1));
        notes.add(quarter(.792f, 0, -6, 1));
        return new ScorePageInterpretation(List.of(new MeasureRegion(.1f, .9f, .1f, .9f)), notes)
                .withRests(List.of(new ScoreRestEvent(0, .79f, .57f, .05f, 1, 2, restDuration)));
    }

    private static void tripletOctave(List<ScoreNoteEvent> notes, float x, int staff, int step, int stem) {
        notes.add(quarter(x, staff, step, stem).withBeamAndStem(1, stem, 0)
                .withTupletRatio(3, 2).withCrossStaffBeam());
        notes.add(quarter(x + .003f, staff, step - 7, stem).withBeamAndStem(1, stem, 0)
                .withTupletRatio(3, 2).withCrossStaffBeam());
    }

    private static ScoreNoteEvent quarter(float x, int staff, int step, int stem) {
        return new ScoreNoteEvent(0, x, step, staff, 2, staff == 0 ? .34f : .59f,
                false, 0, 0, ScoreNoteEvent.ACCIDENTAL_FROM_KEY).withBeamAndStem(0, stem, 1);
    }
}
