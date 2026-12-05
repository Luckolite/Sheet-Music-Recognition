// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.Test;

public class OpeningCommonTimeClockTest {
    @Test
    public void completeBassAnchorsTheDistantChordOpening() {
        var score = score(true, false, false);
        try (var ignored = ScoreNoteTiming.beginTimingSession(score)) {
            for (int i = 0; i < 6; i++) {
                var note = score.notes().get(i);
                assertEquals(i / 2, ScoreNoteTiming.beatInMeasure(note, score.notes(), 4), 0);
            }
        }
    }

    @Test
    public void refusesARealRestAnIncompleteBassOrAnUnmarkedMeter() throws Exception {
        var clock = ScoreNoteTiming.class.getDeclaredMethod("openingCommonTimeClock", ScorePageInterpretation.class);
        clock.setAccessible(true);
        for (var control : List.of(score(true, true, false), score(true, false, true), score(false, false, false)))
            assertTrue(((Map<?,?>) clock.invoke(null, control)).isEmpty());
    }

    private static ScorePageInterpretation score(boolean meter, boolean rest, boolean shortBass) {
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int column = 0; column < 3; column++) {
            float x = .28f + .22f * column;
            var upper = note(0, x, 2, column == 2 ? 2 : 1, 30);
            notes.add(column == 0 ? upper.withBoundaryTies(2) : upper);
            notes.add(note(0, x + .006f, 0, 1, 30));
        }
        notes.add(note(1, .284f, 3, 2, 18));
        notes.add(note(1, .727f, 0, shortBass ? 1 : 2, 18));
        return new ScorePageInterpretation(List.of(new MeasureRegion(.10f, .90f, .20f, .80f)), notes, 0,
                List.of(), List.of(), meter ? List.of(new ScoreMeterChange(0, 4, 4)) : List.of(),
                rest ? List.of(new ScoreRestEvent(0, .16f, .35f, .02f, 0, 2, 1)) : List.of());
    }

    private static ScoreNoteEvent note(int staff, float x, int step, float duration, int clef) {
        return new ScoreNoteEvent(0, x, step, staff, 2, .36f + staff * .30f - step * .008f,
                false, 0, 0, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, duration, 1, 0, 0, clef, false, 0,
                false, 0, 0, 1, 1, ScoreNoteEvent.Kind.PITCHED, ScoreNoteEvent.VisualSize.FULL);
    }
}
