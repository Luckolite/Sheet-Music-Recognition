// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public final class RestLedFadedPreparedTest {
    private static final int W = 230, H = 250, GAP = 19;
    private static final MeasureRegion BAR = new MeasureRegion(.10f, .90f, .02f, .98f);

    @Test
    public void twoReconnectedShaftSectionsLeadToTheSourceRailEndpoint() {
        byte[] ink = paper();
        int x = 100, highY = 65, lowY = 111, axis = 91;
        for (int y = highY; y <= 171; y++) ink[y * W + axis] = 72;
        oval(ink, x, highY);
        oval(ink, x, lowY);
        var a = note(x, highY, 11);
        var b = note(x, lowY, 6);
        var source = new PairedTremoloInk.Stem(axis, lowY, 170);
        assertTrue(RestLedEighthChords.reconnectedPreparedDyad(a, b, BAR, ink, W, H, source, GAP));
        for (int y = 77; y <= 103; y++) ink[y * W + axis] = (byte) 247;
        assertFalse(RestLedEighthChords.reconnectedPreparedDyad(a, b, BAR, ink, W, H, source, GAP));
    }

    @Test
    public void faintDownstemNeedsAnAttestedCorridorAndAnEnd() {
        var ink = paper();
        int x = 126, y = 107, shaft = 116;
        for (int row = 110; row <= 160; row++) ink[row * W + shaft] = (byte) 191;
        assertTrue(WrittenThreeBeatSpans.faintCoincidentBassDownstem(ink, W, x, y, GAP));
        for (int row = 161; row <= 179; row++) ink[row * W + shaft] = (byte) 191;
        assertFalse(WrittenThreeBeatSpans.faintCoincidentBassDownstem(ink, W, x, y, GAP));
    }

    private static ScoreNoteEvent note(int x, int y, int step) {
        return new ScoreNoteEvent(0, (x / (float) W - BAR.left()) / (BAR.right() - BAR.left()), step, 0, 2,
                y / (float) H, false, 0, 1, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0).withStemDirection(-1);
    }

    private static byte[] paper() {
        var ink = new byte[W * H];
        Arrays.fill(ink, (byte) 247);
        return ink;
    }

    private static void oval(byte[] ink, int x, int y) {
        for (int dy = -10; dy <= 10; dy++)
            for (int dx = -12; dx <= 12; dx++)
                if (dx * dx / 121f + dy * dy / 81f <= 1) ink[(y + dy) * W + x + dx] = 43;
    }
}
