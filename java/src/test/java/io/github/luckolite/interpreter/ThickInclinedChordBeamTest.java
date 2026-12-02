// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ThickInclinedChordBeamTest {
    private static final int WIDTH = 160, HEIGHT = 160;
    private static final int[] LEFT = {40, 100, -1}, RIGHT = {96, 82, -1};

    private boolean reads(boolean breakCenter, boolean secondRail) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        for (int x = LEFT[0]; x <= RIGHT[0]; x++) {
            if (breakCenter && x > 64 && x < 70) continue;
            int y = Math.round(LEFT[1] - 18f * (x - LEFT[0]) / (RIGHT[0] - LEFT[0]));
            for (int d = 0; d < 15; d++) gray[(y + d) * WIDTH + x] = 0;
            if (secondRail)
                for (int d = 20; d < 28; d++) gray[(y + d) * WIDTH + x] = 0;
        }
        for (int i = 0; i < 2; i++) {
            int[] tip = i == 0 ? LEFT : RIGHT;
            for (int y = tip[1]; y < tip[1] + 45; y++) gray[y * WIDTH + tip[0]] = 0;
        }
        return PrintedSingleBeamPath.thickChordBeam(gray, WIDTH, HEIGHT, LEFT, RIGHT, 18.25f);
    }

    @Test
    public void completeInclinedRailConnectsBothShafts() {
        assertTrue(reads(false, false));
    }

    @Test
    public void rejectsGapsAndAdditionalRails() {
        assertFalse(reads(true, false));
        assertFalse(reads(false, true));
    }
}
