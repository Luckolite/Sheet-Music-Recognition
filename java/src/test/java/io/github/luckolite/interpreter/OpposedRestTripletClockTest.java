// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class OpposedRestTripletClockTest {
    @Test
    public void initialEighthRestKeepsTheDistinctTripletAndClosingQuartetOnsets() {
        var notes = bass(true);
        var clock = OpposedRestLedDuple.bassPlacements(notes);
        assertEquals(7, clock.size());
        double[] onsets = {.5, 2.0 / 3, 5.0 / 6, 1, 1.25, 1.5, 1.75};
        for (int i = 0; i < notes.size(); i++) {
            assertEquals(onsets[i], ScoreNoteTiming.beatInMeasure(notes.get(i), notes, 2), 1e-8);
            assertEquals(i < 3 ? 1.0 / 6 : .25,
                    ScoreNoteTiming.resolvedWrittenDurationBeats(notes.get(i), notes, 2), 1e-8);
        }
    }

    @Test
    public void incompleteTripletOrMissingInitialRestDoesNotSupplyAClock() {
        assertTrue(OpposedRestLedDuple.bassPlacements(bass(false)).isEmpty());
        var unnumbered = new ArrayList<>(bass(true));
        unnumbered.set(2, unnumbered.get(2).withTupletRatio(1, 1));
        assertTrue(OpposedRestLedDuple.bassPlacements(unnumbered).isEmpty());
    }

    @Test
    public void downstemEndingKeepsTheOpeningEighthIndependentOfTheSixteenthPair() {
        var upper = List.of(note(.09f, 10, 0, 1, 1, 0), note(.09f, 8, 0, 2, -1, 0),
                note(.20f, 4, 0, 2, -1, 0), note(.33f, 9, 0, 0, -1, 1),
                note(.334f, 7, 0, 0, -1, 1), note(.85f, 7, 0, 1, -1, 0));
        assertNull(OpposedSixteenthVoice.eighthAroundQuarter(upper));
        assertNotNull(OpposedSixteenthVoice.eighthAroundQuarter(upper, -1));
        var notes = new ArrayList<>(upper);
        notes.addAll(bass(true));
        notes.sort(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure));
        double[] onsets = {0, 0, .25, .5, .5, 1.5};
        double[] durations = {.5, .25, .25, 1, 1, .5};
        for (int i = 0; i < upper.size(); i++) {
            var n = upper.get(i);
            assertEquals(onsets[i], ScoreNoteTiming.beatInMeasure(n, notes, 2), 1e-8);
            assertEquals(durations[i], ScoreNoteTiming.resolvedWrittenDurationBeats(n, notes, 2), 1e-8);
        }
    }

    private static List<ScoreNoteEvent> bass(boolean rest) {
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int i = 0; i < 7; i++) {
            var n = note(.30f + i * .105f, i - 3, 1, 2, 1, 0);
            if (i < 3) n = n.withTupletRatio(3, 2);
            notes.add(i == 0 && rest ? n.withLeadingRest(.5f) : n);
        }
        return notes;
    }

    private static ScoreNoteEvent note(float x, int step, int staff, int beams, int direction, float value) {
        return new ScoreNoteEvent(0, x, step, staff, 2, .4f + .36f * staff - step * .016f,
                false, 0, beams, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, value).withStemDirection(direction);
    }
}
