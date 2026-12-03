// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.util.Arrays;
import org.junit.Test;

public class ClosedDownstemDoubleBeamTest {
    private static final int W = 270, H = 230;
    private static final float GAP = 20;
    private static final float[] X = {70, 110, 150, 190};
    private static final float[] Y = {81, 74, 78, 66};

    @Test
    public void recognizesTwoSlopedRailsAndTheirFourShaftsOnBothPlanes() {
        assertNotNull(prove(page(2, 255, -1), page(2, 194, -1)));
    }

    @Test
    public void aSingleRailInEitherPlaneCannotCreateASixteenthGroup() {
        assertNull(prove(page(2, 255, -1), page(1, 194, -1)));
    }

    @Test
    public void itDoesNotTruncateAThreeBeamGroup() {
        assertNull(prove(page(3, 255, -1), page(3, 194, -1)));
    }

    @Test
    public void anUnattachedInteriorHeadCannotJoinThePrintedRails() {
        assertNull(prove(page(2, 255, 2), page(2, 194, 2)));
    }

    private static PairedGraceBeamInk.ClosedDoubleBeam prove(byte[] decoded, byte[] source) {
        return PairedGraceBeamInk.closedDownstemQuartet(decoded, source, W, H, X, Y, GAP);
    }

    private static int railY(int x) {
        return Math.round(141 - .24f * (x - 59));
    }

    private static byte[] page(int rails, int paper, int missing) {
        byte[] gray = new byte[W * H];
        Arrays.fill(gray, (byte) paper);
        for (int x = 59; x <= 179; x++)
            for (int rail = 0; rail < rails; rail++)
                for (int offset = -5; offset <= 5; offset++)
                    gray[(railY(x) + rail * 16 + offset) * W + x] = 30;
        for (int i = 0; i < X.length; i++) {
            if (i == missing) continue;
            int stem = Math.round(X[i] - .54f * GAP);
            for (int y = (int) Y[i]; y <= railY(stem) + 4; y++)
                for (int x = stem - 1; x <= stem + 1; x++) gray[y * W + x] = 38;
        }
        return gray;
    }
}
