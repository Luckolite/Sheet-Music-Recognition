// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class RegisteredCrossedTripletNumeralTest {
    private static final int WIDTH = 100, HEIGHT = 80;
    private static final String[] DIGIT = {
            "...######...", "..#########.", ".........###", "........####",
            "........####", ".......####.", "......####..", ".....####...",
            "....##......", "...###......", "...###......", "....##......",
            "....###.....", "...####.....", "...####.....", "...####.....",
            "...####.....", "..####......", ".#####......", "#####.......",
            "####........", ".##........."
    };

    @Test
    public void paleSourceThreeMatchesThePreparedThreeInPlace() throws Exception {
        assertTrue(proves(glyph(85, 0), glyph(160, 0)));
    }

    @Test
    public void bothPlanesMustProveTheSameNumeral() throws Exception {
        assertFalse(proves(glyph(85, 0), glyph(160, 4)));
        assertFalse(proves(glyph(255, 0), glyph(160, 0)));
        assertFalse(proves(glyph(85, 0), glyph(255, 0)));
    }

    private static byte[] glyph(int ink, int offset) {
        byte[] pixels = new byte[WIDTH * HEIGHT];
        Arrays.fill(pixels, (byte) 246);
        for (int y = 0; y < DIGIT.length; y++)
            for (int x = 0; x < DIGIT[y].length(); x++)
                if (DIGIT[y].charAt(x) == '#') pixels[(y + 23) * WIDTH + x + 44 + offset] = (byte) ink;
        return pixels;
    }

    private static boolean proves(byte[] prepared, byte[] original) throws Exception {
        Class<?> component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var constructor = component.getDeclaredConstructor(int.class, int.class, int.class,
                int.class, int.class, float.class, float.class);
        constructor.setAccessible(true);
        Object middle = constructor.newInstance(1, 50, 50, 15, 15, 50f, 15f);
        Object left = constructor.newInstance(1, 20, 20, 27, 27, 20f, 27f);
        Object right = constructor.newInstance(1, 74, 74, 26, 26, 74f, 26f);
        var verify = OmrScoreInterpreter.class.getDeclaredMethod("registeredCrossedTriplet",
                byte[].class, byte[].class, int.class, int.class, component, component, component, float.class);
        verify.setAccessible(true);
        return (Boolean) verify.invoke(null, prepared, original, WIDTH, HEIGHT, middle, left, right, 18f);
    }
}
