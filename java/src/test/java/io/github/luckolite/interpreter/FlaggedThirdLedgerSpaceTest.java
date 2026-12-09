// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public final class FlaggedThirdLedgerSpaceTest {
    private static final int W = 240, H = 230, GAP = 19, X = 116, Y = 171, BOTTOM = 104;
    private static final int SHAFT = X + 9, TIP = Y - 108;
    private static final int[] BOX = {X - 10, X + 10, Y - 10, Y + 10};
    private static final byte[] LABELS = new byte[W * H];

    @Test
    public void pairedFlagAndThirdLedgerSpaceEstablishTheLowEighth() {
        assertTrue(proves(page(253, 3, true), page(225, 3, true)));
    }

    @Test
    public void absentFlagMissingLedgerOrFourthLedgerVetoTheSpace() {
        var gray = page(253, 3, true);
        var raw = page(225, 3, true);
        assertFalse(proves(gray, page(225, 3, false)));
        assertFalse(proves(page(253, 2, true), raw));
        assertFalse(proves(gray, page(225, 4, true)));
    }

    private static boolean proves(byte[] gray, byte[] raw) {
        return OmrScoreInterpreter.provedFlaggedThirdLedgerInk(LABELS, gray, raw, W, H, BOX, X, Y, BOTTOM, GAP);
    }

    private static byte[] page(int paper, int ledgers, boolean flag) {
        byte[] ink = new byte[W * H];
        Arrays.fill(ink, (byte) paper);
        for (int row = TIP; row <= Y; row++) {
            ink[row * W + SHAFT] = 35;
            ink[row * W + SHAFT + 1] = 35;
        }
        for (int i = 1; i <= ledgers; i++) {
            int at = (BOTTOM + i * GAP) * W + X;
            Arrays.fill(ink, at - 15, at + 16, (byte) 38);
            Arrays.fill(ink, at - 15 + W, at + 16 + W, (byte) 38);
        }
        for (int dy = -10; dy <= 10; dy++)
            for (int dx = -11; dx <= 11; dx++)
                if (dx * dx / 116f + dy * dy / 92f <= 1) ink[(Y + dy) * W + X + dx] = 32;
        if (flag) {
            for (int i = 0; i < 35; i++) {
                int side = 1 + Math.round(13 * (float) Math.sin(i * Math.PI / 35));
                int at = (TIP + i) * W + SHAFT + side;
                Arrays.fill(ink, at - 1, at + 2, (byte) 45);
            }
        }
        return ink;
    }
}
