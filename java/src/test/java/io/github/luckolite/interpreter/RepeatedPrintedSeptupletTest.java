// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

/** Original repeated-note engraving with deliberately incomplete optical beam estimates. */
public class RepeatedPrintedSeptupletTest {
    private static final int W = 430, H = 375, Y = 107;
    private static final float LEFT = 40f / W, RIGHT = 405f / W;
    private static final int[] X = {105, 137, 169, 201, 233, 265, 297};

    private static List<ScoreNoteEvent> decode(boolean numeral, boolean secondBeam, boolean extended) {
        var bytes = new byte[W * H];
        Arrays.fill(bytes, (byte) 255);
        for (int top : new int[]{73, 237})
            for (int line = 0; line < 5; line++)
                horizontal(bytes, top + line * 20, 28, 411);
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int i = 0; i < X.length; i++) {
            int x = X[i];
            for (int y = Y - 5; y <= Y + 5; y++) horizontal(bytes, y, x - 7, x + 7);
            for (int y = Y; y <= 159; y++) horizontal(bytes, y, x - 11, x - 9);
            notes.add(new ScoreNoteEvent(0, (x / (float) W - LEFT) / (RIGHT - LEFT), 4, 0, 2,
                    Y / (float) H, false, 0, i < 4 ? 2 : 1, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0));
        }
        for (int y = 149; y <= 159; y++) horizontal(bytes, y, 94, extended ? 313 : 286);
        if (secondBeam)
            for (int y = 169; y <= 179; y++) horizontal(bytes, y, 94, extended ? 313 : 286);
        if (numeral) {
            for (int y = 52; y <= 55; y++) horizontal(bytes, y, 195, 207);
            for (int y = 56; y <= 71; y++) {
                int x = 204 - (y - 56) / 2;
                horizontal(bytes, y, x, x + 3);
            }
        }
        var bar = new MeasureRegion(LEFT, RIGHT, 40f / H, 340f / H);
        return TripletRhythmDetector.withRests(notes, List.of(), List.of(bar), bytes, W, H).notes();
    }

    private static void horizontal(byte[] bytes, int y, int left, int right) {
        Arrays.fill(bytes, y * W + left, y * W + right + 1, (byte) 0);
    }

    @Test
    public void printedSevenOwnsTheSevenAttacksOnItsBoundedPair() {
        var notes = decode(true, true, false);
        assertEquals(7, notes.stream().filter(n -> n.tupletDivisor() == 7
                && n.tupletNormalNotes() == 4 && n.beamCount() == 2).count());
    }

    @Test
    public void missingNumeralAndSingleBeamCannotSetTheRatio() {
        assertTrue(decode(false, true, false).stream().noneMatch(n -> n.tupletDivisor() == 7));
        assertTrue(decode(true, false, false).stream().noneMatch(n -> n.tupletDivisor() == 7));
    }

    @Test
    public void continuousRailsCannotClaimAnArbitrarySevenNoteSlice() {
        assertTrue(decode(true, true, true).stream().noneMatch(n -> n.tupletDivisor() == 7));
    }
}
