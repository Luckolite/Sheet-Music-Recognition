// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class LocalBassHeaderTest {
    private static final int WIDTH = 220;
    private static final int HEIGHT = 180;
    private static final float TOP = 60;
    private static final float GAP = 18;

    @Test public void provesBothDotsAndTailInThePrintedStaffFrame() throws Exception {
        assertTrue(proves(raster(true), raster(true), TOP));
    }

    @Test public void rejectsAnUnprovedSourceDotOrAnIncorrectStaffPhase() throws Exception {
        assertFalse(proves(raster(true), raster(false), TOP));
        assertFalse(proves(raster(true), raster(true), TOP - GAP));
    }

    private static boolean proves(byte[] prepared, byte[] source, float top) throws Exception {
        var interpreter = OmrScoreInterpreter.class;
        var staffClass = Class.forName(interpreter.getName() + "$Staff");
        var component = Class.forName(interpreter.getName() + "$Component");
        var staffCtor = staffClass.getDeclaredConstructor(float.class, float.class, float.class);
        staffCtor.setAccessible(true);
        var staff = staffCtor.newInstance(top, top + 4 * GAP, GAP);
        var glyphCtor = component.getDeclaredConstructor(int.class, int.class, int.class,
                int.class, int.class, float.class, float.class);
        glyphCtor.setAccessible(true);
        var glyph = glyphCtor.newInstance(290, 100, 128, 61, 109, 119f, 85f);
        var test = interpreter.getDeclaredMethod("provesLocalBassHeader", component, byte[].class,
                byte[].class, byte[].class, int.class, int.class, staffClass, float.class);
        test.setAccessible(true);
        return (boolean) test.invoke(null, glyph, new byte[WIDTH * HEIGHT], prepared, source,
                WIDTH, HEIGHT, staff, 170f);
    }

    private static byte[] raster(boolean secondDot) {
        var image = new byte[WIDTH * HEIGHT];
        Arrays.fill(image, (byte) 255);
        for (int line = 0; line < 5; line++) {
            int at = Math.round(TOP + GAP * line) * WIDTH;
            Arrays.fill(image, at + 20, at + 200, (byte) 0);
        }
        for (int y = 61; y <= 109; y++) {
            int x = 126 - Math.max(0, y - 67) / 2 - (y > 102 ? 3 : 0);
            Arrays.fill(image, y * WIDTH + x - 4, y * WIDTH + x + 3, (byte) 0);
        }
        dot(image, 137, 69);
        if (secondDot) dot(image, 137, 87);
        return image;
    }

    private static void dot(byte[] image, int x, int y) {
        for (int row = y - 3; row <= y + 3; row++)
            for (int col = x - 3; col <= x + 3; col++)
                if ((row - y) * (row - y) + (col - x) * (col - x) <= 9)
                    image[row * WIDTH + col] = 0;
    }
}
