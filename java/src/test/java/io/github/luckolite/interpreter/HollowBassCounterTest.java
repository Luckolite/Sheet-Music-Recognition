// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class HollowBassCounterTest {
    private static final int WIDTH = 120;
    private static final int HEIGHT = 94;

    @Test
    public void firstSpaceCounterLocatesTheHeadDespiteALeftRimAnchor() {
        assertEquals(49f, locate(hollowAt(49)), .1f);
    }

    @Test
    public void openFilledAndLowerPocketsAreRejected() {
        byte[] open = hollowAt(49);
        Arrays.fill(open, 49 * WIDTH + 73, 49 * WIDTH + 79, (byte) 230);
        assertTrue(Float.isNaN(locate(open)));
        byte[] filled = hollowAt(49);
        filled[49 * WIDTH + 69] = (byte) 145;
        assertTrue(Float.isNaN(locate(filled)));
        assertTrue(Float.isNaN(locate(hollowAt(58))));
    }

    private static byte[] hollowAt(int y) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 230);
        for (int row = y - 5; row <= y + 5; row++)
            Arrays.fill(gray, row * WIDTH + 62, row * WIDTH + 77, (byte) 145);
        for (int row = y - 2; row <= y + 2; row++)
            Arrays.fill(gray, row * WIDTH + 66, row * WIDTH + 73, (byte) 212);
        return gray;
    }

    private static float locate(byte[] gray) {
        return ShadedHollowPocket.belowRuleCenter(gray, WIDTH, HEIGHT, 60f, 40f, 20f);
    }
}
