// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Method;
import java.util.Arrays;
import org.junit.Test;

public class CompactGraceLedgerPitchTest {
    private static final int WIDTH = 200, HEIGHT = 160, X = 100, Y = 42, GAP = 16, BOTTOM = 126;

    @Test
    public void identifiesTheShortLedgerThroughAGraceOvalOnBothPlanes() throws Exception {
        assertTrue(proves(raster(0, true, true), raster(0, true, true)));
    }

    @Test
    public void retainsTheSpaceWhenTheRuleSitsBelowTheOvalOrIsMissingFromOnePlane() throws Exception {
        assertFalse(proves(raster(6, true, true), raster(6, true, true)));
        assertFalse(proves(raster(0, true, true), raster(0, false, true)));
        assertFalse(proves(raster(0, true, false), raster(0, true, true)));
    }

    private static byte[] raster(int ledgerOffset, boolean leftWing, boolean rightWing) {
        byte[] ink = new byte[WIDTH * HEIGHT];
        Arrays.fill(ink, (byte) 245);
        for (int y = BOTTOM - 4 * GAP; y <= BOTTOM; y += GAP)
            Arrays.fill(ink, y * WIDTH + 25, y * WIDTH + 175, (byte) 28);
        for (int y = Y - 5; y <= Y + 5; y++)
            for (int x = X - 5; x <= X + 5; x++)
                if ((x - X) * (x - X) + (y - Y) * (y - Y) <= 29) ink[y * WIDTH + x] = 40;
        int rule = (Y + ledgerOffset) * WIDTH;
        if (leftWing) Arrays.fill(ink, rule + X - 10, rule + X + 1, (byte) 45);
        if (rightWing) Arrays.fill(ink, rule + X, rule + X + 10, (byte) 60);
        return ink;
    }

    private static boolean proves(byte[] prepared, byte[] source) throws Exception {
        Class<?> component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var constructor = component.getDeclaredConstructor(int.class, int.class, int.class,
                int.class, int.class, float.class, float.class);
        constructor.setAccessible(true);
        Object head = constructor.newInstance(96, X - 5, X + 5, Y - 5, Y + 5, (float) X, (float) Y);
        Method detector = OmrScoreInterpreter.class.getDeclaredMethod("pairedCompactGraceLedger",
                byte[].class, byte[].class, int.class, int.class, component, float.class, float.class);
        detector.setAccessible(true);
        return (Boolean) detector.invoke(null, prepared, source, WIDTH, HEIGHT, head, (float) BOTTOM, (float) GAP);
    }
}
