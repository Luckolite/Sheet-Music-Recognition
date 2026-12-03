// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class ConnectedHeavyRepeatTest {
    private static final int WIDTH = 450, HEIGHT = 310, GAP = 18;
    private static final int UPPER = 50, LOWER = 190;

    private static byte[] raster(boolean lowerDots, boolean connected, int outerWidth) {
        var gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        for (int top : new int[]{UPPER, LOWER})
            for (int line = 0; line < 5; line++) {
                int row = (top + line * GAP) * WIDTH;
                Arrays.fill(gray, row + 26, row + WIDTH - 26, (byte) 0);
            }
        for (int y = UPPER; y <= LOWER + 4 * GAP; y++) {
            if (!connected && y > UPPER + 4 * GAP && y < LOWER) continue;
            Arrays.fill(gray, y * WIDTH + 225, y * WIDTH + 225 + outerWidth, (byte) 0);
            Arrays.fill(gray, y * WIDTH + 247, y * WIDTH + 251, (byte) 0);
        }
        for (int top : lowerDots ? new int[]{UPPER, LOWER} : new int[]{UPPER})
            for (int offset : new int[]{27, 45})
                for (int y = -4; y <= 4; y++)
                    for (int x = -4; x <= 4; x++)
                        if (x * x + y * y <= 16)
                            gray[(top + offset + y) * WIDTH + 262 + x] = 0;
        return gray;
    }

    private static List<Float> centers(byte[] gray) {
        return PrintedRepeatGlyphs.connectedWideRepeatCenters(
                gray, WIDTH, HEIGHT, UPPER, UPPER + 4 * GAP, GAP, LOWER, LOWER + 4 * GAP, GAP);
    }

    @Test public void locatesTheInnerRailOfAJoinedHeavyRepeat() {
        assertEquals(List.of(249f), centers(raster(true, true, 17)));
    }

    @Test public void requiresDotsFromBothStaves() {
        assertTrue(centers(raster(false, true, 17)).isEmpty());
    }

    @Test public void requiresBothRailsBetweenStaves() {
        assertTrue(centers(raster(true, false, 17)).isEmpty());
    }

    @Test public void ordinaryRepeatKeepsTheEstablishedPath() {
        assertTrue(centers(raster(true, true, 10)).isEmpty());
    }
}
