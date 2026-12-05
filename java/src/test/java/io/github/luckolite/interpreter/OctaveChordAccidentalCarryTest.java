// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public final class OctaveChordAccidentalCarryTest {
    @Test
    public void keepsWrittenOctavesAcrossAnInnerVoiceAtTheSameAttack() {
        assertCarry(.6015f, ScoreNoteEvent.ACCIDENTAL_SHARP);
    }

    @Test
    public void clearsIndependentCarriesAtDifferentAttacks() {
        assertCarry(.61f, ScoreNoteEvent.ACCIDENTAL_FROM_KEY);
    }

    private static void assertCarry(float highPosition, int expectedOuterAccidental) {
        var lowOwner = sharp(.2f, 3);
        var middleOwner = sharp(.25f, 7);
        var highOwner = sharp(.3f, 10);
        var low = sharp(.6f, 3);
        var middle = sharp(.601f, 7);
        var high = sharp(highPosition, 10);
        var source = List.of(lowOwner, middleOwner, highOwner, low, middle, high);
        var assigned = new ArrayList<>(source);
        assigned.set(0, lowOwner.withOctaveShift(1));
        assigned.set(1, middleOwner.withOctaveShift(1));
        assigned.set(2, highOwner.withOctaveShift(1));
        var carries = List.of(
                new OctaveAccidentalCarry(lowOwner, low),
                new OctaveAccidentalCarry(middleOwner, middle),
                new OctaveAccidentalCarry(highOwner, high));

        OctaveAccidentalCarry.clearAtRangeBoundary(
                source, assigned, new boolean[] {true, true, true, false, false, false}, carries);

        assertEquals(expectedOuterAccidental, assigned.get(3).writtenAccidental());
        assertEquals(ScoreNoteEvent.ACCIDENTAL_FROM_KEY, assigned.get(4).writtenAccidental());
        assertEquals(expectedOuterAccidental, assigned.get(5).writtenAccidental());
    }

    private static ScoreNoteEvent sharp(float position, int step) {
        return new ScoreNoteEvent(0, position, step, 0, 1, .70f - step * .02f, false)
                .withStemDirection(-1)
                .withWrittenAccidental(ScoreNoteEvent.ACCIDENTAL_SHARP);
    }
}
