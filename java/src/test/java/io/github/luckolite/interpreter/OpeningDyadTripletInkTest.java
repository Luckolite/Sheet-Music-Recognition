// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class OpeningDyadTripletInkTest {
    private static final int WIDTH = 210, HEIGHT = 185, GAP = 16, BEAM_Y = 151;
    private static final int FIRST = 76, MIDDLE = 118, LAST = 154;
    private static final int UPPER = 69, LOWER = 92, MIDDLE_Y = 100, LAST_Y = 96;

    @Test public void twoOffsetHeadsOwnOneClosedRailStart() throws Exception {
        assertTrue(proves(draw(25), draw(110)));
    }

    @Test public void anErasedSecondHeadCantJoinTheRail() throws Exception {
        var erased = draw(45);
        for (int y = LOWER - 7; y <= LOWER + 7; y++)
            Arrays.fill(erased, y * WIDTH + FIRST - 4, y * WIDTH + FIRST + 13, (byte) 250);
        assertFalse(proves(draw(25), erased));
        assertFalse(proves(erased, draw(25)));
    }

    @Test public void anErasedBridgeCantMakeAClosedRail() throws Exception {
        var erased = draw(80);
        for (int y = BEAM_Y - 3; y <= BEAM_Y + 3; y++)
            Arrays.fill(erased, y * WIDTH + 88, y * WIDTH + 100, (byte) 250);
        assertFalse(proves(draw(25), erased));
        assertFalse(proves(erased, draw(25)));
    }

    private static boolean proves(byte[] source, byte[] prepared) throws Exception {
        var proof = RepeatedBeamedTriplets.class.getDeclaredMethod("closedOpeningDyad", byte[].class, byte[].class,
                int.class, int.class, float[].class, float[].class, float.class, float.class);
        proof.setAccessible(true);
        return (boolean) proof.invoke(null, source, prepared, WIDTH, HEIGHT,
                new float[]{FIRST - 17, MIDDLE, LAST}, new float[]{UPPER, MIDDLE_Y, LAST_Y},
                (float) LOWER, (float) GAP);
    }

    private static byte[] draw(int shade) {
        var gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 250);
        for (int[] head : new int[][]{{FIRST, UPPER}, {FIRST, LOWER}, {MIDDLE, MIDDLE_Y}, {LAST, LAST_Y}}) {
            int cx = head[0], cy = head[1];
            for (int dy = -8; dy <= 8; dy++)
                for (int dx = -10; dx <= 10; dx++)
                    if (dx * dx / 100f + (dy + .35f * dx) * (dy + .35f * dx) / 55f <= 1)
                        gray[(cy + dy) * WIDTH + cx + dx] = (byte) shade;
            for (int y = cy; y <= BEAM_Y + 2; y++)
                Arrays.fill(gray, y * WIDTH + cx - 8, y * WIDTH + cx - 5, (byte) shade);
        }
        for (int y = BEAM_Y - 3; y <= BEAM_Y + 3; y++)
            Arrays.fill(gray, y * WIDTH + FIRST - 8, y * WIDTH + LAST - 5, (byte) shade);
        return gray;
    }
}
