// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public final class OpeningBassFlagChordTest {
    private static final int W = 250, H = 260, GAP = 19, AXIS = 105;
    private static final int HIGH = 82, MIDDLE = 122, LOW = 132;

    @Test
    public void theSharedSingleFlagRequiresCompleteShaftsInBothRasters() throws Exception {
        var original = draw(243, 31, true, true);
        var prepared = draw(255, 16, true, true);
        assertTrue(proves(original, prepared));
        assertFalse(proves(draw(243, 31, false, true), prepared));
        assertFalse(proves(original, draw(255, 16, false, true)));
        assertFalse(proves(draw(243, 31, true, false), prepared));
        assertFalse(proves(original, draw(255, 16, true, false)));
    }

    private static boolean proves(byte[] raw, byte[] gray) throws Exception {
        var type = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var ctor = type.getDeclaredConstructor(int.class, int.class, int.class,
                int.class, int.class, float.class, float.class);
        ctor.setAccessible(true);
        var lower = ctor.newInstance(300, 87, 105, LOW - 8, LOW + 8, 96f, (float) LOW);
        var middle = ctor.newInstance(320, 106, 126, MIDDLE - 8, MIDDLE + 8, 115f, (float) MIDDLE);
        var upper = ctor.newInstance(320, 106, 126, HIGH - 8, HIGH + 8, 115f, (float) HIGH);
        var proof = OmrScoreInterpreter.class.getDeclaredMethod("openingBassFlagShaft", byte[].class,
                byte[].class, byte[].class, int.class, int.class, type, type, type, float.class);
        proof.setAccessible(true);
        return (boolean) proof.invoke(null, new byte[W * H], gray, raw, W, H,
                lower, middle, upper, (float) GAP);
    }

    private static byte[] draw(int paper, int ink, boolean flag, boolean linked) {
        byte[] image = new byte[W * H];
        Arrays.fill(image, (byte) paper);
        for (int y = HIGH; y <= LOW + 64; y++) {
            if (linked || y < HIGH + 10 || y > MIDDLE - 12)
                box(image, AXIS - 1, y, AXIS + 1, y, ink);
        }
        if (flag) {
            for (int y = LOW + 7; y <= LOW + 56; y++) {
                double u = (y - LOW) / (double) GAP;
                int center = AXIS + Math.max(0, (int) Math.round(18 - 6.4 * (u - 1.05) * (u - 1.05)));
                int half = u > 1.9 ? 4 : 2;
                box(image, center - half, y, center + half, y, ink);
            }
        }
        return image;
    }

    private static void box(byte[] ink, int left, int top, int right, int bottom, int color) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(ink, y * W + left, y * W + right + 1, (byte) color);
    }
}
