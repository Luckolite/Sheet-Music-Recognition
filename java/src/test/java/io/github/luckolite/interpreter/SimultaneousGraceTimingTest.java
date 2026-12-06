// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public final class SimultaneousGraceTimingTest {
    @Test public void graceChordSharesTheAttackAndKeepsDistinctSourceOrdinals() {
        var low = grace(.12f, 0);
        var high = grace(.12f, 7);
        var later = grace(.16f, 6);
        var principal = new ScoreNoteEvent(0, .20f, 5, 0, 1, .3f, false, 0, 0)
                .withBeamAndStem(0, 0, ScoreNoteEvent.DURATION_QUARTER);
        var simultaneous = List.of(low, high, principal);
        var sequential = List.of(low, later, principal);

        for (var notes : List.of(simultaneous, sequential)) {
            var first = notes.get(0);
            var second = notes.get(1);
            boolean chord = notes == simultaneous;
            var a = ScoreNoteTiming.writtenPlacement(first, notes, 4).orElseThrow();
            var b = ScoreNoteTiming.writtenPlacement(second, notes, 4).orElseThrow();
            assertEquals(2, a.principalIndex());
            assertEquals(2, b.principalIndex());
            assertEquals(0, a.ordinal());
            assertEquals(1, b.ordinal());
            assertEquals(25, a.stealPercent() + b.stealPercent(), .0001);
            assertEquals(chord ? 0 : .125,
                    ScoreNoteTiming.beatInMeasure(second, notes, 4)
                            - ScoreNoteTiming.beatInMeasure(first, notes, 4), .0001);
            assertEquals(chord ? .25 : .125,
                    ScoreNoteTiming.resolvedWrittenDurationBeats(second, notes, 4), .0001);
            assertEquals(.75, ScoreNoteTiming.resolvedWrittenDurationBeats(principal, notes, 4), .0001);
        }
    }

    private static ScoreNoteEvent grace(float x, int step) {
        return new ScoreNoteEvent(0, x, step, 0, 1, .3f, false, 0, 1)
                .withArticulations(NoteOrnament.GRACE);
    }
}
