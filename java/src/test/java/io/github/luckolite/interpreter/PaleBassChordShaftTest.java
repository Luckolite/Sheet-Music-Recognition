// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PaleBassChordShaftTest {
    private static final int WIDTH = 230, HEIGHT = 250, HEAD_Y = 140;

    @Test
    public void matchingFaintQuarterShaftsAreVisibleInBothPlanes() throws Exception {
        assertTrue(proves(staff(230, 145, true), staff(193, 166, true)));
    }

    @Test
    public void aTieAndTheOtherPlanesShaftCannotReplaceMissingLocalInk() throws Exception {
        assertFalse(proves(staff(230, 145, true), staff(193, 166, false)));
        assertFalse(proves(staff(230, 145, false), staff(193, 166, true)));
    }

    private static boolean proves(byte[] gray, byte[] original) throws Exception {
        var note = new ScoreNoteEvent(0, 100f / WIDTH, 2, 1, 2,
                HEAD_Y / (float) HEIGHT, false, 0, 0, ScoreNoteEvent.ACCIDENTAL_FROM_KEY)
                .withBeamAndStem(0, -1, 1);
        var bar = new MeasureRegion(0, 1, .02f, .97f);
        var f = WrittenTwoBeatSpans.class.getDeclaredMethod("pairedPaleBassShaft", ScoreNoteEvent.class,
                MeasureRegion.class, byte[].class, byte[].class, int.class, int.class, float.class);
        f.setAccessible(true);
        return (boolean) f.invoke(null, note, bar, gray, original, WIDTH, HEIGHT, 20f);
    }

    private static byte[] staff(int paper, int shaft, boolean includeShaft) {
        var ink = new byte[WIDTH * HEIGHT];
        Arrays.fill(ink, (byte) paper);
        for (int y : new int[] {80, 100, 120, 140, 160})
            Arrays.fill(ink, WIDTH * y + 10, WIDTH * y + 220, (byte) 80);
        for (int y = HEAD_Y - 5; y <= HEAD_Y + 5; y++)
            Arrays.fill(ink, WIDTH * y + 90, WIDTH * y + 108, (byte) 65);
        for (int x = 54; x <= 91; x++) {
            int y = 163 - (x - 54) / 4;
            ink[WIDTH * y + x] = 90;
            ink[WIDTH * (y+1) + x] = 90;
        }
        if (includeShaft) for (int y = HEAD_Y + 4; y <= HEAD_Y + 50; y++)
            Arrays.fill(ink, WIDTH * y + 89, WIDTH * y + 92, (byte) shaft);
        return ink;
    }
}
