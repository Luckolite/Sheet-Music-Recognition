// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class OpeningDupleClockTest {
    private static ScoreNoteEvent note(int lane, int step, float x, int beams, float duration) {
        return new ScoreNoteEvent(0, x, step, lane, 2, lane == 0 ? .30f : .70f, false,
                0, beams, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, duration);
    }

    private static ScorePageInterpretation score(List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests,
            float firstRight) {
        var measures = List.of(new MeasureRegion(.10f, firstRight, .16f, .82f),
                new MeasureRegion(firstRight + .01f, firstRight + .22f, .16f, .82f),
                new MeasureRegion(firstRight + .23f, firstRight + .45f, .16f, .82f));
        return new ScorePageInterpretation(measures, notes, 0, List.of(), List.of(),
                List.of(new ScoreMeterChange(0, 2, 4)), rests);
    }

    @Test public void alignedEighthChordsProveAnOpeningPickup() {
        var notes = List.of(note(0, 4, .53f, 1, 0), note(0, 1, .54f, 1, 0),
                note(0, -1, .54f, 1, 0), note(1, -1, .545f, 1, 0), note(1, -5, .55f, 0, 1));
        var score = score(notes, List.of(), .18f);
        assertEquals(.5, ScoreOpeningDuration.provedQuarterBeats(score, 2), 0);
        try (var timing = ScoreNoteTiming.beginTimingSession(score)) {
            for (var note : notes) {
                assertEquals(0, ScoreNoteTiming.beatInMeasure(note, notes, .5f), 0);
                assertEquals(.5, ScoreNoteTiming.resolvedWrittenDurationBeats(note, notes, .5f), 0);
            }
        }
    }

    private static List<ScoreNoteEvent> quarterChords() {
        return List.of(note(1, 1, .28f, 0, 1), note(1, -6, .281f, 0, 1),
                note(0, 5, .35f, 0, 1), note(0, 10, .351f, 0, 1),
                note(1, -5, .735f, 0, 1), note(1, 2, .738f, 0, 1),
                note(0, 2, .752f, 3, 0), note(0, 7, .755f, 0, 1),
                note(0, 9, .758f, 0, 1));
    }

    @Test public void aCompleteNeighborVoiceAnchorsBothQuarterChords() {
        var notes = quarterChords();
        var source = score(notes, List.of(), .30f);
        try (var timing = ScoreNoteTiming.beginTimingSession(source)) {
            assertEquals(0, ScoreNoteTiming.beatInMeasure(notes.get(2), notes, 2), 0);
            assertEquals(1, ScoreNoteTiming.beatInMeasure(notes.get(6), notes, 2), 0);
        }
    }

    @Test public void aPrintedRestKeepsTheOpeningVoicesIndependent() {
        var notes = quarterChords();
        var source = score(notes, List.of(new ScoreRestEvent(0, .24f, .31f, .02f, 0, 2, .5)), .30f);
        try (var timing = ScoreNoteTiming.beginTimingSession(source)) {
            assertTrue(ScoreNoteTiming.beatInMeasure(notes.get(2), notes, 2) > 0);
        }
    }
}
