// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.*;

public class RestLedCrossStaffSextupletTest {
    private static ScoreNoteEvent note(float x, int staff, int beams, float duration, int stem) {
        return new ScoreNoteEvent(0, x, 3, staff, 2, staff == 0 ? .3f : .6f,
                false, 0, beams, 0, duration, 1, 0, 0, 30, false, 0, false, 0, 0, 1, stem);
    }

    private static List<ScoreNoteEvent> bar() {
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int beat = 0; beat < 2; beat++) {
            notes.add(note(.04f + beat * .48f, 1, 0, 1, 1));
            for (int slot = 1; slot <= 5; slot++) {
                var event = note(.04f + beat * .48f + slot * .077f, slot < 4 ? 0 : 1, 2,
                        0, slot < 4 ? -1 : 1).withTupletRatio(6, 4).withCrossStaffBeam();
                notes.add(slot == 1 ? event.withLeadingRest(1f / 6) : event);
            }
        }
        return notes;
    }

    @Test
    public void provedLaneUsesSixSlotsAndIndependentQuarterPulses() {
        var notes = bar();
        for (int i = 0; i < notes.size(); i++) {
            var target = notes.get(i);
            assertEquals(i / 6d, ScoreNoteTiming.beatInMeasure(target, notes, 2), 1e-6);
            assertEquals(i % 6 == 0 ? 1d : 1d / 6,
                    ScoreNoteTiming.resolvedWrittenDurationBeats(target, notes, 2), 1e-6);
        }
    }

    @Test
    public void missingRestOrMissingCrossingPreservesTheNormalClock() {
        var notes = bar();
        assertNull(CrossStaffSextuplets.clock(notes.get(1), notes, 3));
        notes.set(1, notes.get(1).withLeadingRest(0));
        assertNull(CrossStaffSextuplets.clock(notes.get(2), notes, 2));
        assertNotNull(CrossStaffSextuplets.clock(notes.get(7), notes, 2));
        notes.set(10, note(.85f, 1, 2, 0, 1).withTupletRatio(6, 4));
        assertNull(CrossStaffSextuplets.clock(notes.get(7), notes, 2));
    }
}
