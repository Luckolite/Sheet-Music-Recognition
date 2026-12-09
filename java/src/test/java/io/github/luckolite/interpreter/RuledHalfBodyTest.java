// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.util.Arrays;
import org.junit.Test;

public final class RuledHalfBodyTest {
    private static final int W = 240, H = 160, GAP = 19, X = 117, RULE = 72;

    @Test
    public void bothRastersAnchorTheTiltedHollowOnTheRule() {
        var source = page(242, true, true);
        var prepared = page(255, true, true);
        var body = OmrScoreInterpreter.pairedRuledHalfBody(prepared, source, W, H, X - 3, RULE, GAP);
        assertNotNull(body);
        assertEquals(X, body[0], 2);
        assertEquals(RULE, body[1], 2);
    }

    @Test
    public void missingStaffRuleOrHollowInEitherPlaneRejectsPitchEvidence() {
        var source = page(242, true, true);
        var prepared = page(255, true, true);
        assertNull(OmrScoreInterpreter.pairedRuledHalfBody(prepared, page(242, false, true), W, H, X - 3, RULE, GAP));
        assertNull(OmrScoreInterpreter.pairedRuledHalfBody(page(255, true, false), source, W, H, X - 3, RULE, GAP));
    }

    private static byte[] page(int paper, boolean ruled, boolean hollow) {
        byte[] ink = new byte[W * H];
        Arrays.fill(ink, (byte) paper);
        if (hollow) {
            for (int dy = -19; dy <= 19; dy++) {
                for (int dx = -16; dx <= 16; dx++) {
                    float u = dx / (GAP * .72f);
                    float v = (dy + dx * .48f) / (GAP * .49f);
                    float radius = u * u + v * v;
                    if (radius >= .48f && radius <= 1.10f) ink[(RULE + dy) * W + X + dx] = 37;
                }
            }
        }
        if (ruled)
            for (int y = RULE; y <= RULE + 1; y++)
                Arrays.fill(ink, y * W + 7, y * W + W - 7, (byte) 62);
        return ink;
    }
}
