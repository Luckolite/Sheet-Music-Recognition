// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class InclinedBassLedgerBeamTest {
    @Test
    public void admitsOneContinuousRail() throws Exception {
        assertTrue(provesSingleRail(false, false));
    }

    @Test
    public void leavesASecondRailForTheDoubleBeamReader() throws Exception {
        assertFalse(provesSingleRail(true, false));
    }

    @Test
    public void rejectsSeparatedInk() throws Exception {
        assertFalse(provesSingleRail(false, true));
    }

    private static boolean provesSingleRail(boolean doubleBeam, boolean broken) throws Exception {
        int width = 256, height = 216;
        byte[] gray = new byte[width * height];
        Arrays.fill(gray, (byte) 255);
        byte[] labels = new byte[gray.length];
        for (int x = 90; x <= 144; x++) {
            if (!(broken && x >= 108 && x <= 120))
                drawBand(gray, labels, width, x, 147, 155);
            if (doubleBeam) drawBand(gray, labels, width, x, 133, 140);
        }
        var check = OmrScoreInterpreter.class.getDeclaredMethod(
                "isolatedInclinedSingleRail", byte[].class, byte[].class,
                int.class, int.class, int[].class, int[].class, float.class);
        check.setAccessible(true);
        return (Boolean) check.invoke(null, labels, gray, width, height,
                new int[] {90, 155, 1}, new int[] {144, 155, 1}, 20f);
    }

    private static void drawBand(byte[] gray, byte[] labels, int width, int x, int top, int bottom) {
        for (int y = top; y <= bottom; y++) {
            gray[y * width + x] = 0;
            labels[y * width + x] = OmrMeasurePostProcessor.SYMBOL;
        }
    }
}
