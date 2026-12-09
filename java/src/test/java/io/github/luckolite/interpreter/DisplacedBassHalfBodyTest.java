// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.util.Arrays;
import org.junit.Test;

public final class DisplacedBassHalfBodyTest {
    private static final int W = 240, H = 160, GAP = 19, X = 117, Y = 72, SHAFT = 126;

    @Test
    public void bothPlanesIdentifyTheHollowOnTheLeftOfTheCommonShaft() {
        var gray = page(255, true, true);
        var raw = page(239, true, true);
        var body = OmrScoreInterpreter.displacedHalfSpaceBody(gray, raw, W, H, SHAFT, Y, GAP);
        assertNotNull(body);
        assertEquals(X, body[0], 2);
        assertEquals(Y, body[1], 2);
    }

    @Test
    public void filledOrMissingCounterInOnePlaneCannotSupplyTheNote() {
        var gray = page(255, true, true);
        var raw = page(239, true, true);
        assertNull(OmrScoreInterpreter.displacedHalfSpaceBody(gray, page(239, true, false), W, H, SHAFT, Y, GAP));
        assertNull(OmrScoreInterpreter.displacedHalfSpaceBody(page(255, false, true), raw, W, H, SHAFT, Y, GAP));
    }

    private static byte[] page(int paper, boolean head, boolean hollow) {
        byte[] ink = new byte[W * H];
        Arrays.fill(ink, (byte) paper);
        for (int y = Y + 2; y < Y + 64; y++) ink[y * W + SHAFT] = 62;
        if (head) {
            for (int dy = -19; dy <= 19; dy++) {
                for (int dx = -16; dx <= 16; dx++) {
                    float u = dx / (GAP * .72f);
                    float v = (dy + dx * .48f) / (GAP * .49f);
                    float radius = u * u + v * v;
                    if ((!hollow || radius >= .49f) && radius <= 1.10f)
                        ink[(Y + dy) * W + X + dx] = 37;
                }
            }
        }
        return ink;
    }
}
