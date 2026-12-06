// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class OpeningBassRuleNaturalTest {
    private static final int WIDTH = 112;
    private static final int Y = 55;

    @Test
    public void offsetSpinesAndBothCrossbarsProveTheNaturalAcrossAStaffRule() throws Exception {
        byte[] image = drawing();
        assertTrue(matches(image, image.clone()));
    }

    @Test
    public void eachPlaneMustShowBothWingsAndBothCrossbars() throws Exception {
        byte[] intact = drawing();
        int[][] rectangles = {{45, 48, -29, -16}, {54, 57, 20, 33},
                             {45, 57, -15, -6}, {45, 57, 6, 14}};
        for (int[] rect : rectangles) {
            byte[] cut = intact.clone();
            fill(cut, rect[0], rect[1], rect[2], rect[3], 255);
            assertFalse("missing prepared stroke " + Arrays.toString(rect), matches(cut, intact));
            assertFalse("missing original stroke " + Arrays.toString(rect), matches(intact, cut));
        }
    }

    private static boolean matches(byte[] prepared, byte[] original) throws Exception {
        var component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var constructor = component.getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        var glyph = constructor.newInstance(280, 45, 57, Y - 29, Y + 21, 50f, (float) Y);
        var method = OmrScoreInterpreter.class.getDeclaredMethod("openingBassRuleNaturalInk",
                byte[].class, byte[].class, int.class, component, float.class, int.class, int.class);
        method.setAccessible(true);
        return (boolean) method.invoke(null, prepared, original, WIDTH, glyph, 18f, Y, 4);
    }

    private static byte[] drawing() {
        byte[] ink = new byte[WIDTH * 116];
        Arrays.fill(ink, (byte) 255);
        fill(ink, 3, WIDTH - 4, 1, 1, 130);
        fill(ink, 45, 48, -29, 10, 0);
        fill(ink, 54, 57, -11, 33, 0);
        fill(ink, 48, 54, -14, -8, 0);
        fill(ink, 48, 54, 6, 12, 0);
        return ink;
    }

    private static void fill(byte[] image, int left, int right, int top, int bottom, int value) {
        for (int row = top; row <= bottom; row++)
            Arrays.fill(image, (Y + row) * WIDTH + left, (Y + row) * WIDTH + right + 1, (byte) value);
    }
}
