// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class OpposedQuarterBassClockTest {
    private static ScoreNoteEvent note(int measure, float x, int pitch, int stem, int dots, float value) {
        return new ScoreNoteEvent(measure, x, pitch, 1, 2, pitch == -8 ? .86f : .74f,
                false, dots, 0, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, value).withStemDirection(stem);
    }

    private static List<ScoreNoteEvent> bar(int measure) {
        return List.of(note(measure, .10f, -8, 1, 0, 1),
                note(measure, .25f, -8, -1, 1, 2), note(measure, .65f, -1, 1, 0, 2));
    }

    @Test
    public void twoVoicesStartTogetherWhenTheBarHasThreeBeats() {
        var lane = bar(0);
        for (int i = 0; i < lane.size(); i++) {
            assertEquals(i == 2 ? 1 : 0, ScoreNoteTiming.beatInMeasure(lane.get(i), lane, 3), 1e-8);
            assertEquals(new double[] {1, 3, 2}[i],
                    ScoreNoteTiming.resolvedWrittenDurationBeats(lane.get(i), lane, 3), 1e-8);
        }
    }

    @Test
    public void aFourBeatBarKeepsItsOwnClock() {
        var lane = bar(0);
        assertTrue(ScoreNoteTiming.beatInMeasure(lane.get(1), lane, 4) > 0);
    }

    @Test
    public void aMissingDotOrAnUnrelatedShaftCannotSupplyTheSustain() {
        var lane = bar(0);
        assertNull(WrittenThreeBeatSpans.opposedQuarterBass(List.of(lane.get(0),
                note(0, .25f, -8, -1, 0, 2), lane.get(2))));
        assertNull(WrittenThreeBeatSpans.opposedQuarterBass(List.of(lane.get(0),
                note(0, .25f, -8, 1, 1, 2), lane.get(2))));
    }

    @Test
    public void matchingDecodedNotesNeedPrintedEvidenceBeforeShorteningABar() {
        var notes = new java.util.ArrayList<>(bar(0));
        notes.addAll(bar(1));
        var page = new ScorePageInterpretation(List.of(
                new MeasureRegion(.15f, .45f, .10f, .80f),
                new MeasureRegion(.46f, .80f, .10f, .80f)), notes);
        byte[] blank = new byte[360 * 240];
        Arrays.fill(blank, (byte) 255);
        float[] written = {4, 4};
        WrittenThreeBeatSpans.apply(page, blank, blank, 360, 240, written);
        assertArrayEquals(new float[] {4, 4}, written, 0f);
    }
}
