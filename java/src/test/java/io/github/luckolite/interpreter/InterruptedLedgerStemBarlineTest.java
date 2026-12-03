// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public final class InterruptedLedgerStemBarlineTest {
    private static final int WIDTH = 220, HEIGHT = 210, COLUMN = 102;
    private static final int TOP = 90, GAP = 20;

    @Test
    public void briefPaperGapKeepsTheLedgerHeadAsOwner() {
        assertTrue(owns(true, 7));
    }

    @Test
    public void continuousRuleLongGapAndLabelOnlyHeadRemainEligible() {
        assertFalse(owns(true, 0));
        assertFalse(owns(true, 15));
        assertFalse(owns(false, 7));
    }

    private static boolean owns(boolean printedHead, int missingRows) {
        byte[] labels = new byte[WIDTH * HEIGHT], gray = new byte[labels.length];
        Arrays.fill(gray, (byte) 255);
        for (int row = 32; row <= TOP + 4 * GAP; row++)
            if (row < 59 || row >= 59 + missingRows)
                gray[row * WIDTH + COLUMN] = 0;
        for (int y = 35; y <= 45; y++)
            for (int x = COLUMN; x <= COLUMN + 22; x++) {
                labels[y * WIDTH + x] = OmrMeasurePostProcessor.NOTEHEAD;
                if (printedHead) gray[y * WIDTH + x] = 0;
            }
        return OmrMeasurePostProcessor.interruptedLedgerDownstem(
                labels, gray, WIDTH, HEIGHT, COLUMN, TOP, GAP);
    }
}