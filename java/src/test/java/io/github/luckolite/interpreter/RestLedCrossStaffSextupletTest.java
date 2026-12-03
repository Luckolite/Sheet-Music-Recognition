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
    public void aSharedHeadKeepsItsIndependentQuarterOnTheFirstMovingSlot() {
        var notes = bar();
        var moving = notes.get(7);
        var sustain = note(moving.positionInMeasure(), 0, 0, 1, 1)
                .withTupletRatio(6, 4).withLeadingRest(1f / 6);
        notes.add(sustain);
        assertEquals(7d / 6, ScoreNoteTiming.beatInMeasure(moving, notes, 2), 1e-6);
        assertEquals(7d / 6, ScoreNoteTiming.beatInMeasure(sustain, notes, 2), 1e-6);
        assertEquals(1d / 6, ScoreNoteTiming.resolvedWrittenDurationBeats(moving, notes, 2), 1e-6);
        assertEquals(2d / 3, ScoreNoteTiming.resolvedWrittenDurationBeats(sustain, notes, 2), 1e-6);
        assertNull(CrossStaffSextuplets.clock(
                note(moving.positionInMeasure() + .012f, 0, 0, 1, 1).withTupletRatio(6, 4),
                notes, 2));
    }

    @Test
    public void repeatedRestRequiresTheSecondBulbAndDiagonalTail() {
        int width = 320, height = 170, gap = 12;
        var gray = new byte[width * height];
        java.util.Arrays.fill(gray, (byte) 255);
        for (int i = 0; i < 5; i++)
            java.util.Arrays.fill(gray, (45 + i * gap) * width, (45 + i * gap + 1) * width, (byte) 0);
        drawRest(gray, width, 64, 70, true);
        drawRest(gray, width, 188, 70, false);
        drawRest(gray, width, 252, 70, true);
        var source = new MeasureRegion(0, .5f, .20f, .90f);
        var bar = new MeasureRegion(.5f, 1, .20f, .90f);
        var reference = new ScoreRestEvent(0, .4f, 70f / height, .25f, 0, 2, .25);
        assertNull(CrossStaffSextuplets.repeatedRest(gray, width, height, gap, bar, 1,
                .175f, reference, source, 216));
        var recovered = CrossStaffSextuplets.repeatedRest(gray, width, height, gap, bar, 1,
                .575f, reference, source, 290);
        assertNotNull(recovered);
        assertEquals(.575, recovered.positionInMeasure(), .01);
        assertEquals(1d / 6, recovered.durationBeats(), 1e-6);
    }

    @Test
    public void provedRestBulbOwnsOnlyTheUnstemmedHeadInsideIt() {
        int width = 320, height = 170, gap = 12;
        var gray = new byte[width * height];
        java.util.Arrays.fill(gray, (byte) 255);
        drawRest(gray, width, 252, 70, true);
        var bar = new MeasureRegion(.5f, 1, .20f, .90f);
        var rest = new ScoreRestEvent(0, .575f, 70f / height, .25f, 0, 2, 1d / 6);
        var bulb = new ScoreNoteEvent(0, .575f, 3, 0, 2, 59f / height,
                false, 0, 1, 0, 0, 1, 0, 0, 30, false, 0, false, 0, 0, 1, 0);
        var neighbor = note(.75f, 0, 2, 0, -1);
        assertEquals(0, CrossStaffSextuplets.restBulbAlias(
                List.of(bulb, neighbor), List.of(0, 1), bar, rest, gray, width, height, gap));
        assertEquals(-1, CrossStaffSextuplets.restBulbAlias(
                List.of(bulb.withStemDirection(-1), neighbor), List.of(0, 1),
                bar, rest, gray, width, height, gap));
        assertEquals(-1, CrossStaffSextuplets.restBulbAlias(
                List.of(neighbor), List.of(0), bar, rest, gray, width, height, gap));
    }

    private static void drawRest(byte[] gray, int width, int x, int y, boolean lowerBulb) {
        for (int dy = -16; dy <= 16; dy++)
            for (int dx = -10; dx <= 10; dx++) {
                boolean shaft = Math.abs(dx - (3 - dy * .30)) <= 1.25;
                boolean upper = dx * dx + (dy + 11) * (dy + 11) <= 16;
                boolean lower = lowerBulb && (dx + 3) * (dx + 3) + (dy - 1) * (dy - 1) <= 16;
                if (shaft || upper || lower) gray[(y + dy) * width + x + dx] = 0;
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
