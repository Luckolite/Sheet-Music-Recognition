// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.junit.Test;

public final class OpposedSixteenthVoiceTest {
    @Test
    public void displacedSupportSharesAttacksAndKeepsItsOwnDuration() {
        var notes = notes(2);
        var firstSupport = notes.get(0);
        var secondSupport = notes.stream().filter(n -> n.staffStep() == -3).findFirst().orElseThrow();
        var lastMoving = notes.get(notes.size() - 1);
        assertNotNull(OpposedSixteenthVoice.find(notes));
        try (var timing = ScoreNoteTiming.beginTimingSession()) {
            assertEquals(0, ScoreNoteTiming.beatInMeasure(firstSupport, notes, 2), 0);
            assertEquals(0, ScoreNoteTiming.beatInMeasure(notes.get(1), notes, 2), 0);
            assertEquals(1, ScoreNoteTiming.beatInMeasure(secondSupport, notes, 2), 0);
            assertEquals(1, ScoreNoteTiming.resolvedWrittenDurationBeats(secondSupport, notes, 2), 0);
            assertEquals(1.75, ScoreNoteTiming.beatInMeasure(lastMoving, notes, 2), 0);
            assertEquals(.25, ScoreNoteTiming.resolvedWrittenDurationBeats(lastMoving, notes, 2), 0);
        }
    }

    @Test
    public void aLongerEighthRailAndAnExtraSixteenthColumnAreNotShortVoices() {
        assertNull(OpposedSixteenthVoice.find(notes(1)));
        var notes = new ArrayList<>(notes(2));
        notes.add(note(.960f, 3, 2, 1));
        assertNull(OpposedSixteenthVoice.find(notes));
    }

    private static List<ScoreNoteEvent> notes(int movingBeams) {
        var notes = new ArrayList<ScoreNoteEvent>();
        notes.add(note(.09f, -2, 0, -1));
        notes.add(note(.53f, -3, 0, -1));
        for (int i = 0; i < 8; i++) {
            float x = .17f + .106f * i;
            notes.add(note(x, 4, movingBeams, -1));
            notes.add(note(x + .003f, 8, movingBeams, 1));
        }
        notes.sort(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure));
        return notes;
    }

    private static ScoreNoteEvent note(float x, int step, int beamCount, int stem) {
        return new ScoreNoteEvent(0, x, step, 1, 2, .75f - .02f * step,
                false, 0, beamCount, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, beamCount == 0 ? 1 : 0)
                .withStemDirection(stem);
    }
}
