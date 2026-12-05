// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class OpeningDyadQuartetsTest {
    @Test
    public void writesBothOpeningHeadsOnTheFirstOfEightSixteenthAttacks() {
        var score = page(false);
        assertEquals(9, OpeningDyadQuartets.onsets(score).size());
        try (var session = ScoreNoteTiming.beginTimingSession(score)) {
            for (int i = 0; i < 9; i++) {
                var bass = score.notes().get(i);
                assertEquals(Math.max(0, i - 1) * .25,
                        ScoreNoteTiming.beatInMeasure(bass, score.notes(), 2), 0);
                assertEquals(.25, ScoreNoteTiming.resolvedWrittenDurationBeats(bass, score.notes(), 2), 0);
            }
            assertTrue(java.util.stream.IntStream.range(0, 9).anyMatch(i ->
                    ScoreNoteTiming.beatInMeasure(score.notes().get(i), score.notes(), 4)
                            != Math.max(0, i - 1) * .25));
        }
    }

    @Test
    public void refusesAReplacedUpperEighthOrAnExplicitBassRest() {
        assertTrue(OpeningDyadQuartets.onsets(page(true)).isEmpty());
        var score = page(false).withRests(List.of(new ScoreRestEvent(
                0, .34f, .74f, .03f, 1, 2, .5f, ScoreRestEvent.Kind.LITERAL)));
        assertTrue(OpeningDyadQuartets.onsets(score).isEmpty());
    }

    private static ScorePageInterpretation page(boolean differentRhythm) {
        var notes = new ArrayList<ScoreNoteEvent>();
        notes.add(note(.17f, -4, 1, 2, 1, 0, 0));
        for (int i = 0; i < 8; i++)
            notes.add(note(.17f + i * .105f, -2 + i % 5, 1, 2, 1, 0, 0));
        notes.add(note(.07f, 5, 0, 1, 1, 0, NoteOrnament.GRACE));
        notes.add(note(.19f, 12, 0, differentRhythm ? 0 : 1, -1, differentRhythm ? 1 : 0, 0));
        notes.add(note(.415f, 7, 0, 0, -1, 1, 0));
        notes.add(note(.82f, 7, 0, 1, -1, 0, 0));
        return new ScorePageInterpretation(List.of(new MeasureRegion(.1f, .9f, .2f, .8f)), notes);
    }

    private static ScoreNoteEvent note(float x, int step, int staff, int beams, int stem,
            float value, int ornaments) {
        float y = (staff == 0 ? .42f : .74f) - step * .008f;
        return new ScoreNoteEvent(0, x, step, staff, 2, y, false, 0, beams,
                ScoreNoteEvent.ACCIDENTAL_FROM_KEY, value, 1, 0, ornaments, staff == 0 ? 30 : 18,
                false, 0, false, 0, 0, 1, stem,
                ScoreNoteEvent.Kind.PITCHED, ScoreNoteEvent.VisualSize.FULL);
    }
}
