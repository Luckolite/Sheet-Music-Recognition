// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Test;

public class ParallelLowerHalfRestClockTest {
    @Test
    public void lowerHalfRestOwnsBeatsZeroThroughTwoWhileUpperQuartersSound() {
        var notes = passage();
        var rest = new ScoreRestEvent(0, .18f, .80f, .018f, 1, 2, 2);
        assertEquals(0, RestFermataClock.provedOnset(rest, List.of(rest), notes, 4), 1e-8);
        assertEquals(0, ScoreNoteTiming.beatInMeasure(notes.get(0), notes, 4), 1e-8);
        assertEquals(1, ScoreNoteTiming.beatInMeasure(notes.get(1), notes, 4), 1e-8);
        assertEquals(2, ScoreNoteTiming.beatInMeasure(notes.get(2), notes, 4), 1e-8);
    }

    @Test
    public void aDuplicateRestMissingLowHalfOrDifferentMeterCannotClaimTheLane() {
        var notes = passage();
        var rest = new ScoreRestEvent(0, .18f, .80f, .018f, 1, 2, 2);
        assertTrue(Double.isNaN(RestFermataClock.provedOnset(rest, List.of(rest, rest), notes, 4)));
        assertTrue(Double.isNaN(RestFermataClock.parallelLowerHalfOnset(
                rest, List.of(notes.get(0), notes.get(1), notes.get(3), notes.get(4)), 4)));
        assertTrue(Double.isNaN(RestFermataClock.parallelLowerHalfOnset(rest, notes, 3)));
    }

    private static List<ScoreNoteEvent> passage() {
        return List.of(
                note(.14f, 9, .64f, 1, 1),
                note(.46f, 8, .66f, 1, 0),
                note(.73f, -1, .84f, 2, 0),
                note(.73f, 5, .72f, 2, 1),
                note(.73f, 8, .66f, 2, 1));
    }

    private static ScoreNoteEvent note(float position, int step, float y, float duration, int stem) {
        return new ScoreNoteEvent(0, position, step, 1, 2, y, false, 0, 0, 2, duration)
                .withStemDirection(stem);
    }
}
