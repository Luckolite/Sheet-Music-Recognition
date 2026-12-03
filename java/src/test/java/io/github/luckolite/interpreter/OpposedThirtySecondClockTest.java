// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class OpposedThirtySecondClockTest {
    @Test
    public void dottedTiedVoiceDoesNotDelayTheMovingVoice() {
        for (var unclearRail : new boolean[] {false, true}) {
            var page = page(true, false, unclearRail);
            var onsets = OpposedThirtySecondClock.onsets(page);
            assertEquals(16, onsets.size());
            try (var timing = ScoreNoteTiming.beginTimingSession(page)) {
                for (int i = 0; i < 16; i++) {
                    var note = page.notes().get(i);
                    assertEquals(i / 8.0, ScoreNoteTiming.beatInMeasure(note, page.notes(), 4), 0);
                    assertEquals(.125, ScoreNoteTiming.resolvedWrittenDurationBeats(note, page.notes(), 4), 0);
                }
            }
        }
    }

    @Test
    public void doesNotInferATieOrSkipAnotherLowerVoiceAttack() {
        assertTrue(OpposedThirtySecondClock.onsets(page(false, false, false)).isEmpty());
        assertTrue(OpposedThirtySecondClock.onsets(page(true, true, false)).isEmpty());
    }

    private static ScorePageInterpretation page(boolean tied, boolean extraAttack, boolean unclearRail) {
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int i = 0; i < 16; i++) notes.add(note(.04f + i * .055f, i % 3 - 4, -1, 3, 0, false, 0));
        notes.add(note(.043f, 5, 1, unclearRail ? 0 : 1, 1, false, unclearRail ? 1 : 0));
        notes.add(note(.37f, 5, 1, 1, 0, tied, 0));
        if (extraAttack) notes.add(note(.46f, -2, -1, 1, 0, false, 0));
        return new ScorePageInterpretation(List.of(new MeasureRegion(.10f, .90f, .20f, .78f)), notes);
    }

    private static ScoreNoteEvent note(
            float x, int step, int stem, int beams, int dots, boolean tied, float base) {
        return new ScoreNoteEvent(0, x, step, 1, 2, .71f - step * .008f, tied, dots, beams,
                ScoreNoteEvent.ACCIDENTAL_FROM_KEY, base, 1, 0, 0, 18, false, 0, false,
                0, 0, 1, stem, ScoreNoteEvent.Kind.PITCHED, ScoreNoteEvent.VisualSize.FULL);
    }
}
