// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ClosedDownstemTripleInkTest {
    private static final int WIDTH = 200;
    private static final int HEIGHT = 180;
    private static final float GAP = 17.5f;
    private static final float[] HEAD_XS = {59, 96, 134};
    private static final float[] HEAD_YS = {54, 52, 61};
    private static final int[] SHAFT_XS = {50, 87, 125};

    @Test public void recognizesClosedRailJoiningThreeOwnedShafts() {
        assertTrue(proves(image(3, true, false)));
    }

    @Test public void rejectsThinRulesDisconnectedShaftsAndContinuingBeams() {
        assertFalse(proves(image(0, true, false)));
        assertFalse(proves(image(3, false, false)));
        assertFalse(proves(image(3, true, true)));
    }

    private static boolean proves(byte[] gray) {
        return CompleteBeamGroupInk.provesClosedDownstemTriple(gray, WIDTH, HEIGHT, HEAD_XS, HEAD_YS, GAP);
    }

    private static byte[] image(int radius, boolean joinedMiddle, boolean continues) {
        var gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        int railEnd = continues ? 145 : SHAFT_XS[2];
        for (int x = SHAFT_XS[0]; x <= railEnd; x++)
            for (int dy = -radius; dy <= radius; dy++)
                gray[(railY(x) + dy) * WIDTH + x] = 0;
        for (int i = 0; i < SHAFT_XS.length; i++) {
            int x = SHAFT_XS[i];
            int bottom = i == 1 && !joinedMiddle ? railY(x) - 16 : railY(x);
            for (int y = Math.round(HEAD_YS[i]); y <= bottom; y++) gray[y * WIDTH + x] = 0;
        }
        return gray;
    }

    private static int railY(int x) {
        return 115 + Math.round((x - 50) * .12f);
    }
}
