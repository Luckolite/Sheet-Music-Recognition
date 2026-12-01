/*
 * Copyright 2026 Luckolite
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class RepeatedRhythmClockTest {
    private static List<ScoreNoteEvent> bars(boolean matching, boolean displaced) {
        var notes = new ArrayList<ScoreNoteEvent>();
        float[] positions = {.15f, .23f, .32f, .44f, .62f, .84f};
        int[] beams = {2, 2, 1, 1, 0, 0};
        for (int bar = 0; bar < 3; bar++) {
            for (int i = 0; i < beams.length; i++) {
                boolean singleBeam = i == 1 && (bar == 0 || bar == 2 && !matching);
                float x = positions[i] + (bar == 2 && displaced && i == 1 ? .035f : 0);
                var note = new ScoreNoteEvent(bar, x, i, 0, 1, .5f, i == 5,
                        i == 3 ? 1 : 0, singleBeam ? 1 : beams[i], 0, beams[i] == 0 ? 1 : 0, 1);
                notes.add(i == 0 && bar > 0 ? note.withLeadingRest(.25f) : note);
            }
        }
        return notes;
    }

    @Test
    public void keepsOpeningRestAndSecondaryBeamFromTwoProvedCopies() {
        var notes = bars(true, false);
        assertEquals(.25, ScoreNoteTiming.beatInMeasure(notes.get(0), notes, 4), 1e-6);
        assertEquals(.5, ScoreNoteTiming.beatInMeasure(notes.get(1), notes, 4), 1e-6);
        assertEquals(.25, ScoreNoteTiming.resolvedWrittenDurationBeats(notes.get(1), notes, 4), 1e-6);
        assertEquals(3, ScoreNoteTiming.beatInMeasure(notes.get(5), notes, 4), 1e-6);
    }

    @Test
    public void retainsPrintedValueWhenRhythmOrSpacingDisagrees() {
        for (var notes : List.of(bars(false, false), bars(true, true))) {
            var target = notes.get(1);
            assertEquals(.5, ScoreNoteTiming.resolvedWrittenDurationBeats(target, notes, 4), 1e-6);
        }
    }
}
