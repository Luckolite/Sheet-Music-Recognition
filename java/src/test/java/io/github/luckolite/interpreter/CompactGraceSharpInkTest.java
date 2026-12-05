// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class CompactGraceSharpInkTest {
    private static final int WIDTH = 48, HEIGHT = 48;

    @Test
    public void needsTwoContrastBarsAndTheLowerLeftSharpExtensionOnBothPlanes() {
        byte[] prepared = new byte[WIDTH * HEIGHT];
        Arrays.fill(prepared, (byte) 235);
        fill(prepared, 16, 11, 18, 37, 105);
        fill(prepared, 12, 15, 14, 37, 105);
        fill(prepared, 11, 17, 22, 20, 75);
        fill(prepared, 11, 27, 22, 30, 75);
        byte[] original = prepared.clone();

        assertTrue(proves(original, prepared));
        assertFalse(proves(prepared, prepared));

        fill(original, 11, 30, 14, 37, 235);
        assertFalse(proves(original, prepared));

        original = prepared.clone();
        fill(prepared, 14, 20, 17, 27, 75);
        assertFalse(proves(original, prepared));
    }

    private static boolean proves(byte[] original, byte[] prepared) {
        return CompactGraceSharpInk.proves(original, prepared, WIDTH, HEIGHT, 10, 10, 22, 36, 22, 15.75f);
    }

    private static void fill(byte[] gray, int left, int top, int right, int bottom, int value) {
        for (int y = top; y < bottom; y++)
            Arrays.fill(gray, y * WIDTH + left, y * WIDTH + right, (byte) value);
    }
}
