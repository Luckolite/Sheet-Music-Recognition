// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class RuleTouchingBassClefTest {
    private static final int WIDTH = 130, HEIGHT = 102;
    private static final int TOP = 20, LEFT = 48, RIGHT = 72;
    private static final float GAP = 16;

    @Test
    public void bassDotsTouchingPrintedRulesStillCompleteTheCurvedClef() throws Exception {
        byte[] gray = fixture(true, true);
        assertTrue(printedEnd(gray, gray) >= 79);
    }

    @Test
    public void anUprightTailCannotBorrowAnAlignedDotPair() throws Exception {
        byte[] upright = fixture(false, true);
        assertEquals(-1, printedEnd(upright, upright));
    }

    @Test
    public void bothSourcePlanesMustSupportTheLowerDot() throws Exception {
        assertEquals(-1, printedEnd(fixture(true, true), fixture(true, false)));
    }

    private static int printedEnd(byte[] gray, byte[] source) throws Exception {
        var cls = OmrScoreInterpreter.class;
        var staff = Class.forName(cls.getName() + "$Staff");
        var ctor = staff.getDeclaredConstructor(float.class, float.class, float.class);
        ctor.setAccessible(true);
        var frame = ctor.newInstance((float) TOP, TOP + 4 * GAP, GAP);
        var method = cls.getDeclaredMethod("ruleTouchingBassEnd", byte[].class, byte[].class,
                int.class, int.class, int.class, int.class, staff);
        method.setAccessible(true);
        return (int) method.invoke(null, gray, source, WIDTH, HEIGHT, LEFT, RIGHT, frame);
    }

    private static byte[] fixture(boolean curved, boolean pair) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 232);
        for (int row = 0; row < 5; row++)
            for (int x = 15; x < 112; x++) gray[(TOP + row * 16) * WIDTH + x] = 70;
        for (int y = 26; y <= 36; y++)
            for (int x = 50; x <= 57; x++) gray[y * WIDTH + x] = 27;
        for (int y = 27; y <= 61; y++) {
            int shaftX = curved ? 70 - Math.max(0, y - 41) : 70;
            for (int x = shaftX - 2; x <= shaftX + 2; x++) gray[y * WIDTH + x] = 27;
        }
        for (int y = 18; y <= 84; y++) gray[y * WIDTH + 74] = 55;
        dot(gray, 79, 26);
        if (pair) dot(gray, 79, 41);
        return gray;
    }

    private static void dot(byte[] gray, int center, int row) {
        for (int y = row - 2; y <= row + 2; y++)
            for (int x = center - 2; x <= center + 2; x++)
                if (Math.abs(y - row) + Math.abs(x - center) <= 3) gray[y * WIDTH + x] = 22;
    }
}
