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

public class OpposedEighthsOverSixteenthsTest {
    @Test
    public void onlyTheOpticalProposalMayContainOneOverreadBeam() {
        var input = voices(1);
        assertNull(OpposedSixteenthVoice.eighthsOverSixteenths(input));
        var proposed = OpposedSixteenthVoice.eighthsOverSixteenths(input, true);
        assertNotNull(proposed);
        assertEquals(2, proposed.eighths().get(0).beamCount());
        assertNull(OpposedSixteenthVoice.eighthsOverSixteenths(voices(2), true));
    }

    @Test
    public void correctedVoicesShareAttacksAndCloseAfterTwoBeats() {
        var notes = voices(0);
        var clock = OpposedSixteenthVoice.eighthsOverSixteenths(notes);
        assertNotNull(clock);
        for (int i = 0; i < 4; i++) {
            var eighth = clock.eighths().get(i);
            var sixteenth = clock.sixteenths().get(i * 2);
            assertEquals(i * .5, ScoreNoteTiming.beatInMeasure(eighth, notes, 2), 0);
            assertEquals(i * .5, ScoreNoteTiming.beatInMeasure(sixteenth, notes, 2), 0);
            assertEquals(.5, ScoreNoteTiming.writtenDurationBeats(eighth), 0);
            assertEquals(.25, ScoreNoteTiming.writtenDurationBeats(sixteenth), 0);
        }
        assertEquals(1.75, ScoreNoteTiming.beatInMeasure(clock.sixteenths().get(7), notes, 2), 0);
    }

    private static List<ScoreNoteEvent> voices(int extra) {
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int i = 0; i < 8; i++) {
            float x = .12f + i * .112f;
            notes.add(note(x, 3, 2, -1));
            if (i % 2 == 0) notes.add(note(x - .003f, 5, i / 2 < extra ? 2 : 1, 1));
        }
        notes.sort(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure));
        return notes;
    }

    private static ScoreNoteEvent note(float x, int step, int beams, int direction) {
        return new ScoreNoteEvent(0, x, step, 0, 2, .64f - step * .025f,
                false, 0, beams, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0).withStemDirection(direction);
    }
}
