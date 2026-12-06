// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class HollowChordTieShoulderTest {
    private static final int WIDTH = 128;
    private static final int HEIGHT = 110;
    private static final int FIRST = 44;
    private static final int LAST = 74;

    @Test
    public void risingPaleArcReachesTheHollowTarget() {
        assertTrue(proved(ink(true, true)));
    }

    @Test
    public void straightOrDisconnectedLinesAreRejected() {
        assertFalse(proved(ink(false, true)));
        assertFalse(proved(ink(true, false)));
        byte[] gray = ink(true, true);
        for (int y = 46; y < 60; y++)
            Arrays.fill(gray, y * WIDTH + 58, y * WIDTH + 64, (byte) 230);
        assertFalse(proved(gray));
    }

    private static byte[] ink(boolean rises, boolean target) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 230);
        for (int x = FIRST; x <= LAST; x++) {
            int y = rises ? 51 + Math.max(0, 6 - x + FIRST) : 51;
            gray[y * WIDTH + x] = (byte) 157;
            gray[(y + 1) * WIDTH + x] = (byte) 170;
        }
        if (target)
            for (int y = 56; y <= 60; y++) gray[y * WIDTH + 77] = (byte) 160;
        return gray;
    }

    private static boolean proved(byte[] gray) {
        return ShadedCompactTieRidge.intoHollowShoulder(gray, WIDTH, HEIGHT, FIRST, LAST, 67.2f, 21.5f);
    }
}
