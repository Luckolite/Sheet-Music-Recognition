// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class DetachedLowerChordTieTest {
    private static final int WIDTH = 124;
    private static final int HEIGHT = 110;
    private static final int LEFT = 37;
    private static final int RIGHT = 80;
    private static final float CENTER = 35f;
    private static final float GAP = 20f;

    @Test
    public void acceptsACompletePaleBowBelowTheBottomRule() {
        assertTrue(proved(raster(true, true)));
    }

    @Test
    public void rejectsStraightInkAndUnanchoredBow() {
        assertFalse(proved(raster(false, true)));
        assertFalse(proved(raster(true, false)));
    }

    @Test
    public void eachShoulderAndTheCenterMustBePresent() {
        for (int left : new int[] { LEFT, 55, RIGHT - 4 }) {
            byte[] gray = raster(true, true);
            for (int y = 60; y < 77; y++)
                Arrays.fill(gray, y * WIDTH + left, y * WIDTH + left + 5, (byte) 226);
            assertFalse(proved(gray));
        }
    }

    private static byte[] raster(boolean bow, boolean rule) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 226);
        for (int x = LEFT; x <= RIGHT; x++) {
            if (rule) gray[54 * WIDTH + x] = (byte) 159;
            int y = 62;
            if (bow) y += Math.round(5 * (float) Math.sin(Math.PI * (x - LEFT) / (RIGHT - LEFT)));
            gray[y * WIDTH + x] = (byte) 177;
            gray[(y + 1) * WIDTH + x] = (byte) 186;
        }
        return gray;
    }

    private static boolean proved(byte[] gray) {
        return ShadedCompactTieRidge.detachedBelowBottomRule(gray, WIDTH, HEIGHT, LEFT, RIGHT, CENTER, GAP);
    }
}
