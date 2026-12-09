// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public final class BareBassQuarterTipTest {
    private static final int W = 230, H = 175, GAP = 19, X = 117, HEAD = 110;

    @Test
    public void thinTaperedUpstemIsBareAcrossTwoTones() {
        assertTrue(OmrScoreInterpreter.pairedFreeBassUpstem(
                page(255, false), page(224, false), W, H, X, HEAD, GAP));
    }

    @Test
    public void eitherPlaneCanVetoAFlaggedOrMissingUpstem() {
        var prepared = page(255, false);
        var raw = page(224, false);
        assertFalse(OmrScoreInterpreter.pairedFreeBassUpstem(
                prepared, page(224, true), W, H, X, HEAD, GAP));
        assertFalse(OmrScoreInterpreter.pairedFreeBassUpstem(
                page(255, true), raw, W, H, X, HEAD, GAP));
        Arrays.fill(raw, (byte) 224);
        assertFalse(OmrScoreInterpreter.pairedFreeBassUpstem(prepared, raw, W, H, X, HEAD, GAP));
    }

    private static byte[] page(int paper, boolean flag) {
        byte[] ink = new byte[W * H];
        Arrays.fill(ink, (byte) paper);
        int tip = HEAD - 55;
        ink[tip * W + X] = (byte) (paper - 40);
        for (int y = tip + 1; y <= HEAD; y++) {
            int at = y * W + X;
            ink[at] = (byte) (paper - 100);
            ink[at + 1] = (byte) (paper - 115);
        }
        if (flag) {
            for (int y = tip + 1; y <= tip + 13; y++) {
                int last = X + 6 + (y - tip) / 2;
                Arrays.fill(ink, y * W + X + 1, y * W + last + 1, (byte) (paper - 106));
            }
        }
        return ink;
    }
}
