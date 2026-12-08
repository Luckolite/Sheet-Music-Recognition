// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class HighBassLedgerSpacingTest {
    private static final int W = 245, H = 260, X = 111, Y = 87, TOP = 144, GAP = 17;

    private static void ink(byte[] raster, int x1, int x2, int y1, int y2, int tone) {
        for (int y = y1; y <= y2; y++)
            Arrays.fill(raster, y * W + x1, y * W + x2 + 1, (byte) tone);
    }

    private static byte[] engraving(int middle, int dark, int paper) {
        byte[] raster = new byte[W * H];
        Arrays.fill(raster, (byte) paper);
        for (int dy = -8; dy <= 8; dy++) {
            int radius = (int) Math.floor(10 * Math.sqrt(1 - dy * dy / 81.0));
            ink(raster, X - radius, X + radius, Y + dy, Y + dy, dark);
        }
        ink(raster, X - 9, X - 7, Y + 1, TOP + 4 * GAP, dark);
        for (int rule : new int[]{Y, middle, TOP - GAP})
            ink(raster, X - 14, X + 14, rule, rule + 1, dark);
        for (int row = 0; row < 5; row++)
            ink(raster, X - 90, X + 90, TOP + row * GAP, TOP + row * GAP, dark);
        return raster;
    }

    private static int highBassStep(byte[] prepared, byte[] original) throws ReflectiveOperationException {
        var owner = OmrScoreInterpreter.class;
        var component = Class.forName(owner.getName() + "$Component");
        var constructor = component.getDeclaredConstructor(
                int.class, int.class, int.class, int.class, int.class, float.class, float.class);
        constructor.setAccessible(true);
        var head = constructor.newInstance(267, X - 10, X + 10, Y - 8, Y + 8, (float) X, (float) Y);
        var proof = owner.getDeclaredMethod("highBassLedgerStep", byte[].class, byte[].class,
                int.class, int.class, component, float.class, float.class);
        proof.setAccessible(true);
        return (int) proof.invoke(null, prepared, original, W, H, head, (float) TOP, (float) GAP);
    }

    @Test
    public void pairedThirdLedgerKeepsItsPitchWithExpandedMiddleSpacing() throws Exception {
        assertEquals(14, highBassStep(engraving(106, 29, 239), engraving(106, 64, 200)));
    }

    @Test
    public void rejectsWiderSpacingAndRequiresTheShaftInBothPlanes() throws Exception {
        assertEquals(0, highBassStep(engraving(105, 29, 239), engraving(105, 64, 200)));
        var prepared = engraving(106, 29, 239);
        var original = engraving(106, 64, 200);
        var detached = original.clone();
        ink(detached, X - 10, X - 6, 150, 174, 200);
        assertEquals(0, highBassStep(prepared, detached));
    }
}
