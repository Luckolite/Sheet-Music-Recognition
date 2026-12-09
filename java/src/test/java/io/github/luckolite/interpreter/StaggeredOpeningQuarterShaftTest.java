// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public final class StaggeredOpeningQuarterShaftTest {
    private static final int W = 220, H = 250, STEM = 94, GAP = 18;

    @Test
    public void longSharedTailIsABareShaft() {
        byte[] prepared = drawing();
        assertTrue(proves(prepared, prepared.clone()));

        byte[] severed = prepared.clone();
        for (int y = 108; y <= 125; y++)
            Arrays.fill(severed, y * W + STEM - 3, y * W + STEM + 4, (byte) 247);
        assertFalse(proves(prepared, severed));
    }

    @Test
    public void twoRealBeamRailsBlockTheQuarterRepair() {
        byte[] prepared = drawing();
        byte[] beamed = prepared.clone();
        for (int y : new int[] {184, 195}) {
            for (int row = y; row < y + 4; row++)
                Arrays.fill(beamed, row * W + STEM, row * W + STEM + 30, (byte) 36);
        }
        assertFalse(proves(prepared, beamed));
        assertFalse(proves(beamed, beamed.clone()));
    }

    private static boolean proves(byte[] prepared, byte[] original) {
        return ShadedLedgerRule.bareStaggeredChordDownstem(
                prepared, original, W, H, STEM, 100, 135, 154, GAP);
    }

    private static byte[] drawing() {
        byte[] page = new byte[W * H];
        Arrays.fill(page, (byte) 247);
        for (int y = 90; y <= 204; y++)
            Arrays.fill(page, y * W + STEM - 1, y * W + STEM + 2, (byte) 150);
        for (int row = 90; row < 163; row += GAP)
            Arrays.fill(page, row * W + 36, row * W + 178, (byte) 42);
        for (int[] head : new int[][] {{103, 90}, {85, 100}, {103, 135}, {103, 154}})
            for (int y = head[1] - 8; y <= head[1] + 8; y++)
                for (int x = head[0] - 10; x <= head[0] + 10; x++)
                    if (Math.hypot((x - head[0]) / 10.0, (y - head[1]) / 8.5) < 1)
                        page[y * W + x] = 36;
        return page;
    }
}
