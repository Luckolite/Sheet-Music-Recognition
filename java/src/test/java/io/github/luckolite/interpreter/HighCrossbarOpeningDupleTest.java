// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class HighCrossbarOpeningDupleTest {
    private static final int WIDTH = 305, HEIGHT = 335, GAP = 20, X = 106;
    private static final int UPPER = 48, LOWER = 227;

    @Test public void recognizesTwoIndependentImpressionsOfTheSameEngraving() throws Exception {
        var labels = new byte[WIDTH * HEIGHT];
        var prepared = draw(labels, 30);
        var source = draw(labels, 116);
        for (var ink : new byte[][]{prepared, source}) {
            assertTrue(reads(labels, ink, UPPER));
            assertTrue(reads(labels, ink, LOWER));
            assertTrue(MeterChangeDetector.samePrintedMeterPair(ink, WIDTH, HEIGHT, crop(UPPER), crop(LOWER)));
        }
    }

    @Test public void aLostCrossbarOrDarkUnownedNumeralCannotVote() throws Exception {
        var labels = new byte[WIDTH * HEIGHT];
        var ink = draw(labels, 72);
        for (int y = 65; y <= 68; y++) Arrays.fill(ink, (LOWER + y) * WIDTH + X - 15,
                (LOWER + y) * WIDTH + X + 14, (byte) 245);
        assertTrue(reads(labels, ink, UPPER));
        assertFalse(reads(labels, ink, LOWER));
        assertFalse(reads(new byte[labels.length], ink, UPPER));
    }

    @Test public void aFilledBowlOrAMisplacedFootCannotVoteForTwo() throws Exception {
        var labels = new byte[WIDTH * HEIGHT];
        var ink = draw(labels, 56);
        for (int y = 10; y <= 17; y++) stroke(labels, ink, UPPER + y, X - 2, X + 4, 56);
        for (int y = 30; y <= 36; y++) Arrays.fill(ink, (LOWER + y) * WIDTH + X - 15,
                (LOWER + y) * WIDTH + X + 14, (byte) 245);
        assertFalse(reads(labels, ink, UPPER));
        assertFalse(reads(labels, ink, LOWER));
    }

    private static boolean reads(byte[] labels, byte[] ink, int staffTop) throws Exception {
        var proof = MeterChangeDetector.class.getDeclaredMethod("highCrossbarTwoFour", byte[].class,
                byte[].class, int.class, int.class, MeterChangeDetector.Crop.class);
        proof.setAccessible(true);
        return (boolean) proof.invoke(null, labels, ink, WIDTH, HEIGHT, crop(staffTop));
    }

    private static MeterChangeDetector.Crop crop(int top) {
        return new MeterChangeDetector.Crop(X - 16, top - 4, X + 16, top + 84, top, GAP);
    }

    private static byte[] draw(byte[] labels, int shade) {
        var ink = new byte[labels.length];
        Arrays.fill(ink, (byte) 245);
        for (int top : new int[]{UPPER, LOWER}) {
            for (int y = 0; y <= 80; y += GAP)
                for (int x = 30; x < WIDTH - 25; x++) {
                    labels[(top + y) * WIDTH + x] = OmrMeasurePostProcessor.STAFF;
                    ink[(top + y) * WIDTH + x] = (byte) shade;
                }
            for (int y = 10; y <= 17; y++) {
                stroke(labels, ink, top + y, X - 7, X - 3, shade);
                stroke(labels, ink, top + y, X + 4, X + 9, shade);
            }
            for (int y = 24; y <= 28; y++) stroke(labels, ink, top + y, X - 4, X + 1, shade);
            for (int y = 30; y <= 36; y++) stroke(labels, ink, top + y, X - 8, X + 10, shade);
            for (int y = 44; y <= 51; y++) stroke(labels, ink, top + y, X - 6, X, shade);
            for (int y = 64; y <= 68; y++) stroke(labels, ink, top + y, X - 12, X + 9, shade);
            for (int y = 71; y <= 76; y++) stroke(labels, ink, top + y, X - 3, X + 4, shade);
        }
        return ink;
    }

    private static void stroke(byte[] labels, byte[] ink, int y, int left, int right, int shade) {
        Arrays.fill(labels, y * WIDTH + left, y * WIDTH + right + 1, OmrMeasurePostProcessor.SYMBOL);
        Arrays.fill(ink, y * WIDTH + left, y * WIDTH + right + 1, (byte) shade);
    }
}
